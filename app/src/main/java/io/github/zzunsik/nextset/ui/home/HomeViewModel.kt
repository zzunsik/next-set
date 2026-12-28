package io.github.zzunsik.nextset.ui.home

import kotlinx.coroutines.flow.onEach
import io.github.zzunsik.nextset.domain.rule.ReleaseVersion
import io.github.zzunsik.nextset.domain.rule.WhatsNewDecision
import io.github.zzunsik.nextset.domain.rule.whatsNewDecision
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.zzunsik.nextset.domain.model.Routine
import io.github.zzunsik.nextset.domain.model.WorkoutInProgressException
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rule.isUntouched
import io.github.zzunsik.nextset.domain.rule.HomeStats
import io.github.zzunsik.nextset.domain.rule.homeStats
import io.github.zzunsik.nextset.domain.rule.availableUpdate
import io.github.zzunsik.nextset.ui.routine.SerialWriter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 진행 중인 운동의 이어서 하기 카드(HOME-06, LOG-13). */
data class InProgressWorkoutUi(
    val workoutId: Long,
    val routineName: String?,
    val totalSets: Int,
    val completedSets: Int,
    /** 시작 시각. 운동을 열기만 하고 아직 시작하지 않았으면 null이다(#213). */
    val startedAt: Instant?,
    /** 손대지 않은 운동이다(docs/DESIGN.md "한 번 눌러 시작"). 다른 운동을 시작할 때 묻지 않고 버린다. */
    val untouched: Boolean = false,
)

/** 홈의 루틴 하나. 카드와 행이 함께 쓴다. */
data class HomeRoutineUi(
    val routine: Routine,
    /** 루틴의 종목 이름. 루틴 순서대로. */
    val exerciseNames: List<String>,
    /** 이 루틴으로 마지막으로 운동한 날. 한 적이 없으면 null이다. */
    val lastDoneOn: LocalDate?,
    val setCount: Int = 0,
    val lastMinutes: Long? = null,
)

/** 운동을 시작하려다 진행 중인 운동 때문에 멈춘 시작. */
sealed interface PendingStart {
    data class FromRoutine(val routineId: Long) : PendingStart

    data object Empty : PendingStart
}

sealed interface HomeDialog {
    /** "진행 중인 운동이 있어요."(docs/DESIGN.md "진행 중인 운동이 있을 때 다른 루틴을 시작하려 하면"). */
    data class InProgress(val workout: InProgressWorkoutUi, val pending: PendingStart) : HomeDialog

    /** 루틴 지우기 확인. */
    data class DeleteRoutine(val routineId: Long, val name: String) : HomeDialog
}

data class HomeUiState(
    val loading: Boolean = true,
    val inProgress: InProgressWorkoutUi? = null,
    /** 맨 위 카드의 루틴(HOME-01~03). 직접 고른 루틴이 있으면 그것, 없으면 다음 차례다. 루틴이 없으면 null이다. */
    val top: HomeRoutineUi? = null,
    /** 맨 위 루틴을 사용자가 직접 골랐다(HOME-03). */
    val topPinned: Boolean = false,
    /** "내 루틴"에 보일 모든 루틴. 목록 순서대로(RTN-05). 맨 위 카드의 루틴도 들어 있다(HOME-04, #211). */
    val routines: List<HomeRoutineUi> = emptyList(),
    val dialog: HomeDialog? = null,
    val stats: HomeStats? = null,
    /** 알릴 새 버전의 versionName(UPD-05). 없으면 null이다. */
    val update: String? = null,
    /** 새 기능 카드를 보일 버전(WN-01). 없으면 null이다. */
    val whatsNew: String? = null,
)

/**
 * 홈의 화면 상태(docs/DESIGN.md "홈"). 운동 중 화면(#24)이 쓰던 임시 홈 입구의 화면 상태를 넓힌 것이다.
 *
 * - 맨 위 카드, 루틴 행, "빈 운동"은 한 번 눌러 운동 중 화면을 연다. 시간은 거기서 시작한 때부터 흐른다(#213, HOME-01, HOME-04, HOME-05).
 * - 진행 중인 운동이 있으면 맨 위가 이어서 하기 카드다(HOME-06). 이때 루틴 행이나 "빈 운동 시작"을 누르면
 *   바로 시작하지 않고 묻는다(HOME-01의 예외). 묻는 것은 손댄 운동일 때뿐이고, 손대지 않은 운동은 묻지 않고 버린 뒤
 *   시작한다(docs/DESIGN.md "진행 중인 운동이 있을 때 다른 루틴을 시작하려 하면"). 손대지 않은 운동은 보통 운동 중
 *   화면을 나갈 때 이미 버려지지만, 뒤로 가기가 아닌 길(앱 전환 뒤 프로세스 종료 등)로 남을 수 있다.
 *
 * @param newRoutineName "새 루틴"으로 만든 루틴의 이름. 문자열 리소스에서 받는다(NF-03).
 * @param installedVersionName 설치된 앱의 versionName. 있으면 설정 저장소의 마지막 확인 결과로 새 버전 안내를 만든다(UPD-05).
 *   새 기능 카드(WN-01)도 이 값으로 정한다.
 * @param isFreshInstall 처음 설치한 뒤 업데이트한 적이 없다. 그러면 새 기능 카드 없이 지금 버전을 본 것으로 남긴다(WN-02).
 */
class HomeViewModel(
    private val workoutRepository: WorkoutRepository,
    private val routineRepository: RoutineRepository,
    private val settingsRepository: SettingsRepository,
    private val newRoutineName: String,
    private val clock: () -> Instant = Instant::now,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val installedVersionName: String? = null,
    private val isFreshInstall: Boolean = false,
) : ViewModel() {
    private val started = Channel<Long>(Channel.BUFFERED)
    private val writes = SerialWriter(viewModelScope)
    private val dialog = MutableStateFlow<HomeDialog?>(null)
    private val shownAt = MutableStateFlow(clock())

    /** 시작했거나 이어서 할 운동. 화면은 이 운동의 운동 중 화면으로 간다. */
    val openWorkout: Flow<Long> = started.receiveAsFlow()

    /**
     * 진행 중인 운동, 루틴, 맨 위 루틴을 저장소가 한 번에 읽은 값([io.github.zzunsik.nextset.domain.model.HomeSnapshot])
     * 하나로 만든다. 흐름을 따로 합치면 운동을 끝낸 직후 맨 위 루틴은 이미 다음 차례인데 진행 중인 운동은 남아 있어
     * 이어서 하기 카드와 다음 차례가 어긋난 중간 상태가 나왔다(#97).
     *
     * 홈이 뒤로 가기 스택에 남아 있는 동안(이 화면 상태가 살아 있는 동안) 화면에 없어도 계속 읽는다([SharingStarted.Eagerly]).
     * 운동 중 화면과 운동 요약이 위에 있으면 홈이 그려지지 않아 구독이 없다. 구독이 없어진 뒤 멈추게 두면(`WhileSubscribed`)
     * 그동안 끝낸 운동을 따라가지 못하고, 돌아왔을 때 화면이 지금 값(떠날 때의 이어서 하기 카드)으로 첫 프레임을 그린 뒤에야
     * 다시 읽은 값으로 바뀌었다(#101).
     */
    private val update: Flow<String?> = installedVersionName?.let { installed ->
        settingsRepository.observeSettings()
            .map { availableUpdate(installed, it.latestReleaseVersion, it.skippedReleaseVersion)?.name }
            .distinctUntilChanged()
    } ?: flowOf(null)

    /** 새 기능 카드를 보일 버전(WN-01~WN-03). 처음 설치면 카드 없이 지금 버전을 남긴다. */
    private val whatsNew: Flow<String?> = installedVersionName?.let { installed ->
        settingsRepository.observeSettings()
            .map { whatsNewDecision(installed, it.whatsNewSeenVersion, isFreshInstall) }
            .distinctUntilChanged()
            .onEach { if (it is WhatsNewDecision.RecordInstalled) settingsRepository.markWhatsNewSeen(it.versionName) }
            .map { (it as? WhatsNewDecision.Show)?.versionName }
            .distinctUntilChanged()
    } ?: flowOf(null)

    val uiState: StateFlow<HomeUiState> = combine(routineRepository.observeHome(), dialog, shownAt, update, whatsNew) { home, dialog, _, update, whatsNew ->
        val inProgress = home.inProgress?.let {
            val sets = it.exercises.flatMap { exercise -> exercise.sets }
            InProgressWorkoutUi(
                workoutId = it.id,
                routineName = it.routineName,
                totalSets = sets.size,
                completedSets = sets.count { set -> set.isCompleted },
                startedAt = if (it.isStarted) it.startedAt else null,
                untouched = it.isUntouched(),
            )
        }
        val routines = home.routines.map {
            HomeRoutineUi(it.routine, it.exerciseNames, it.lastStartedAt?.atZone(zone)?.toLocalDate(), it.setCount, it.lastMinutes)
        }
        val topId = home.top?.id
        val topRoutine = routines.firstOrNull { it.routine.id == topId }
        HomeUiState(
            loading = false,
            inProgress = inProgress,
            top = topRoutine,
            topPinned = topId != null && topId == home.pinnedRoutineId,
            routines = routines,
            dialog = dialog,
            stats = homeStats(home.finishedWorkouts, clock(), zone),
            update = update,
            whatsNew = whatsNew,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState())

    fun onResume(workoutId: Long) {
        started.trySend(workoutId)
    }

    /**
     * 홈을 떠나는 동작(운동 시작, 새 루틴)을 이미 받았다. 홈이 다시 보일 때([onShown])까지 같은 동작을 더 받지 않는다(#103).
     * 버튼을 빠르게 두 번 누르면 두 번째 누르기가 첫 번째의 저장이 끝나기 전에, 또는 화면 전환 중에 아직 보이는 홈에서 온다.
     * 그때 루틴이나 운동을 하나 더 만들거나, 막 시작한 운동을 "손대지 않은 운동"으로 보고 버리면 안 된다.
     * 시간으로 거르지 않고 홈이 다시 보이는 때로 푼다. 묻기만 하고 떠나지 않으면 바로 푼다.
     */
    private var leaving = false

    /** 홈이 화면에 들어왔다(처음, 또는 다른 화면에서 돌아와서). 떠나는 동작을 다시 받는다. */
    fun onShown() {
        leaving = false
        shownAt.value = clock()
    }

    /** 떠나는 동작을 하나만 받는다. 이미 받았으면 false다. */
    private fun beginLeaving(): Boolean {
        if (leaving) return false
        leaving = true
        return true
    }

    /** 떠나지 않고 묻는다. 물음이 떠 있는 동안 다른 버튼은 가려진다. */
    private fun ask(prompt: HomeDialog.InProgress) {
        leaving = false
        dialog.value = prompt
    }

    fun onStartRoutine(routineId: Long) = startOrAsk(PendingStart.FromRoutine(routineId))

    fun onStartEmpty() = startOrAsk(PendingStart.Empty)

    /** 손댄 진행 중인 운동이 있으면 묻고, 손대지 않은 운동이면 버리고 시작하고, 없으면 바로 시작한다. */
    private fun startOrAsk(pending: PendingStart) {
        if (!beginLeaving()) return
        val inProgress = uiState.value.inProgress
        when {
            inProgress == null -> start(pending)
            inProgress.untouched -> viewModelScope.launch {
                // 화면 상태가 늦게 따라온 사이에 손댔을 수 있어 저장된 운동으로 다시 본다.
                val stored = workoutRepository.observeWorkout(inProgress.workoutId).first()
                if (stored != null && stored.isInProgress && !stored.isUntouched()) {
                    ask(HomeDialog.InProgress(inProgress.copy(untouched = false), pending))
                    return@launch
                }
                if (stored?.isUntouched() == true) workoutRepository.discardWorkout(stored.id)
                start(pending)
            }
            else -> ask(HomeDialog.InProgress(inProgress, pending))
        }
    }

    /** 물음의 "이어서 하기". */
    fun onPromptResume() {
        val prompt = dialog.value as? HomeDialog.InProgress ?: return
        dialog.value = null
        leaving = true
        started.trySend(prompt.workout.workoutId)
    }

    /**
     * 물음의 "끝내고 새로 시작". 진행 중인 운동을 완료한 세트만으로 저장하고(완료한 세트가 없으면 기록이 지워진다)
     * 새 운동을 시작한다. 운동 요약과 루틴 반영 물음(LOG-10)은 건너뛰고 루틴은 고치지 않는다.
     */
    fun onPromptFinishAndStart() {
        val prompt = dialog.value as? HomeDialog.InProgress ?: return
        dialog.value = null
        leaving = true
        viewModelScope.launch {
            workoutRepository.finishWorkout(prompt.workout.workoutId, clock())
            start(prompt.pending)
        }
    }

    fun dismissDialog() = dialog.update { null }

    /** "이 버전 건너뛰기"(UPD-05). 그 버전은 다시 알리지 않는다. */
    fun skipUpdate(versionName: String) {
        viewModelScope.launch { settingsRepository.skipReleaseVersion(versionName) }
    }

    /** 새 기능 카드의 닫기(WN-02). 설치된 버전까지 본 것으로 남겨 그 버전의 카드를 다시 보이지 않는다. */
    fun dismissWhatsNew() {
        val seen = installedVersionName?.let(ReleaseVersion::parse)?.copy(rc = null)?.name ?: return
        writes.enqueue { settingsRepository.markWhatsNewSeen(seen) }
    }

    /** 루틴 행 메뉴의 "맨 위에 올리기"(HOME-03). */
    fun onPin(routineId: Long) {
        writes.enqueue { settingsRepository.setPinnedRoutine(routineId) }
    }

    /** 카드의 "자동 순서로"(HOME-03). */
    fun onUnpin() {
        writes.enqueue { settingsRepository.setPinnedRoutine(null) }
    }

    fun onDeleteRequest(routineId: Long) {
        val routine = uiState.value.routines.firstOrNull { it.routine.id == routineId } ?: return
        dialog.value = HomeDialog.DeleteRoutine(routineId, routine.routine.name)
    }

    /** 루틴을 지운다. 지난 운동 기록은 남고, 직접 고른 루틴이었으면 고른 것이 풀린다(저장소가 한다). */
    fun onDeleteConfirm() {
        val prompt = dialog.value as? HomeDialog.DeleteRoutine ?: return
        dialog.value = null
        writes.enqueue { routineRepository.deleteRoutine(prompt.routineId) }
    }

    /**
     * "새 루틴"과 "루틴 만들기". 목록 끝에 "새 루틴"이라는 이름으로 바로 저장하고(NF-09) 만든 루틴의 식별자를
     * [onCreated]로 넘긴다. 이름도 종목도 없이 루틴 편집을 나가면 루틴 편집이 이 루틴을 버린다.
     */
    fun createRoutine(onCreated: (Long) -> Unit) {
        if (!beginLeaving()) return
        writes.enqueue { onCreated(routineRepository.addRoutine(newRoutineName)) }
    }

    /**
     * 루틴이 저장소에 남아 있는지. 새 루틴을 만들고 돌아왔을 때 그 행으로 움직일지 정한다(#211).
     * [uiState]는 쓰기보다 늦게 따라와, 이름도 종목도 없어 방금 버린 루틴이 아직 들어 있을 수 있으므로 저장소를 읽는다.
     */
    suspend fun hasRoutine(routineId: Long): Boolean = routineRepository.observeRoutine(routineId).first() != null

    /** 순서 편집(RTN-05). 다음 차례 계산(HOME-02)이 이 순서를 쓴다. */
    fun reorder(orderedIds: List<Long>) {
        if (orderedIds == uiState.value.routines.map { it.routine.id }) return
        writes.enqueue { routineRepository.reorderRoutines(orderedIds) }
    }

    /** 그 사이에 다른 곳에서 운동이 시작됐으면 새로 시작하지 않고 그 운동을 이어서 한다. */
    private fun start(pending: PendingStart) {
        viewModelScope.launch {
            val id = try {
                when (pending) {
                    is PendingStart.FromRoutine -> workoutRepository.startFromRoutine(pending.routineId, clock())
                    PendingStart.Empty -> workoutRepository.startEmpty(clock())
                }
            } catch (e: WorkoutInProgressException) {
                e.workoutId
            }
            started.send(id)
        }
    }
}
