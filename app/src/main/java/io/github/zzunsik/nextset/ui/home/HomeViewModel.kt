package io.github.zzunsik.nextset.ui.home

import kotlinx.coroutines.flow.onEach
import io.github.zzunsik.nextset.domain.rule.ReleaseVersion
import io.github.zzunsik.nextset.domain.rule.WhatsNewDecision
import io.github.zzunsik.nextset.domain.rule.whatsNewDecision
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.zzunsik.nextset.domain.model.HomeRoutine
import io.github.zzunsik.nextset.domain.model.Routine
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.model.WorkoutInProgressException
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.FinishOutcome
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.domain.rest.WorkoutFinisher
import io.github.zzunsik.nextset.domain.rest.WorkoutPause
import io.github.zzunsik.nextset.domain.rest.pause
import io.github.zzunsik.nextset.domain.rule.isUntouched
import io.github.zzunsik.nextset.domain.rule.HomeStats
import io.github.zzunsik.nextset.domain.rule.homeStats
import io.github.zzunsik.nextset.domain.rule.availableUpdate
import io.github.zzunsik.nextset.ui.routine.LeaveGuard
import io.github.zzunsik.nextset.ui.routine.RoutineListCommands
import io.github.zzunsik.nextset.ui.routine.SerialWriter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    /** 마지막 세트를 완료한 시각(#255). 20분이 지나면 이어서 하기 면에 지난 시간을 보인다. */
    val idleSince: Instant? = null,
)

/** 루틴 하나. 홈의 카드와 행, 루틴 화면의 행이 함께 쓴다. */
data class HomeRoutineUi(
    val routine: Routine,
    /** 루틴의 종목 이름. 루틴 순서대로. */
    val exerciseNames: List<String>,
    /** 이 루틴으로 마지막으로 운동한 날. 한 적이 없으면 null이다. */
    val lastDoneOn: LocalDate?,
    val setCount: Int = 0,
    val lastMinutes: Long? = null,
)

internal fun HomeRoutine.toUi(zone: ZoneId) =
    HomeRoutineUi(routine, exerciseNames, lastStartedAt?.atZone(zone)?.toLocalDate(), setCount, lastMinutes)

/** 운동을 시작하려다 진행 중인 운동 때문에 멈춘 시작. */
sealed interface PendingStart {
    data class FromRoutine(val routineId: Long) : PendingStart

    data object Empty : PendingStart
}

sealed interface HomeDialog {
    /** 묻고 있는 운동. 운동에 관한 물음이 아니면 null이다. */
    val askedWorkoutId: Long? get() = null

    /** 저장된 [workout]에 더는 맞지 않는 물음인가. 물음이 떠 있는 동안 알림에서 운동을 열어 끝내거나 이어 갈 수 있다(#255). */
    fun isStaleFor(workout: Workout?): Boolean = false

    /** "진행 중인 운동이 있어요."(docs/DESIGN.md "진행 중인 운동이 있을 때 다른 루틴을 시작하려 하면"). */
    data class InProgress(val workout: InProgressWorkoutUi, val pending: PendingStart) : HomeDialog {
        override val askedWorkoutId get() = workout.workoutId
        override fun isStaleFor(workout: Workout?) = workout?.isInProgress != true
    }

    /** "끝내고 새로 시작"을 골랐는데 마지막 세트 뒤 20분이 지났다. 끝낼 운동의 시간을 묻는다(#255). */
    data class FinishTime(val pause: WorkoutPause, val startedAt: Instant, val pending: PendingStart) : HomeDialog {
        override val askedWorkoutId get() = pause.workoutId
        override fun isStaleFor(workout: Workout?) = workout?.pause() != pause
    }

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
 *   화면을 나갈 때 이미 버려지지만, 앱 전환 뒤 프로세스가 끝나는 것처럼 화면을 나가지 않은 채 남을 수 있다.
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
    newRoutineName: String,
    private val clock: () -> Instant = Instant::now,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val installedVersionName: String? = null,
    private val isFreshInstall: Boolean = false,
    /** 끝내기를 잊은 운동 알리기(#255). 없으면 지난 시간을 보이지 않고 운동 시간을 묻지 않는다. */
    private val forgotten: ForgottenWorkoutReminder? = null,
) : ViewModel() {
    private val started = Channel<Long>(Channel.BUFFERED)
    private val writes = SerialWriter(viewModelScope)
    private val commands = RoutineListCommands(routineRepository, settingsRepository, newRoutineName, writes)

    /** 운동 시작과 새 루틴을 한 번만 받는다. 홈이 다시 보이거나([onShown]) 묻기만 하고 떠나지 않으면 푼다. */
    private val leaving = LeaveGuard()
    private val dialog = MutableStateFlow<HomeDialog?>(null)
    private val shownAt = MutableStateFlow(clock())

    private val finisher = WorkoutFinisher(workoutRepository, routineRepository, clock)

    init {
        // 물음의 운동이 끝났거나 없어졌거나 멈춤이 바뀌면 물음을 닫는다(#255). 닫기만 하고 새 운동을 시작하지 않는다.
        viewModelScope.launch {
            dialog.collectLatest { prompt ->
                val workoutId = prompt?.askedWorkoutId ?: return@collectLatest
                workoutRepository.observeWorkout(workoutId).first(prompt::isStaleFor)
                dialog.compareAndSet(prompt, null)
            }
        }
    }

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
        val inProgress = home.inProgress?.toInProgressUi()
        val routines = home.routines.map { it.toUi(zone) }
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

    private fun Workout.toInProgressUi(): InProgressWorkoutUi {
        val sets = exercises.flatMap { it.sets }
        return InProgressWorkoutUi(
            workoutId = id,
            routineName = routineName,
            totalSets = sets.size,
            completedSets = sets.count { it.isCompleted },
            startedAt = if (isStarted) startedAt else null,
            untouched = isUntouched(),
            idleSince = forgotten?.idleSince(this),
        )
    }

    fun onResume(workoutId: Long) {
        started.trySend(workoutId)
    }

    /** 홈이 화면에 들어왔다(처음, 또는 다른 화면에서 돌아와서). 떠나는 동작을 다시 받는다. */
    fun onShown() {
        leaving.reset()
        shownAt.value = clock()
    }

    /** 홈이 뒤로 가기 스택의 맨 위일 때 눌렸다. 전환 중에 돌아왔으면 [onShown]이 불리지 않아 여기서 다시 받는다(#232). */
    fun onTappedOnTop() = leaving.resetIfSettled()

    /** [openWorkout]의 운동을 화면이 처리했다. */
    fun onWorkoutOpened() = leaving.settle()

    /** 떠나지 않고 묻는다. 물음이 떠 있는 동안 다른 버튼은 가려진다. */
    private fun ask(prompt: HomeDialog) {
        leaving.reset()
        dialog.value = prompt
    }

    /**
     * 루틴 하나로 시작한다. [discardUntouched]는 손대지 않은 진행 중인 운동을 버린다. 아직 저장하지 않은 고른 종목과 열린 화면은 화면 이동이
     * 알므로 누를 때마다 받는다(#251). 이 화면 상태는 액티비티가 다시 만들어져도 남아, 들고 있으면 옛 스택을 보게 된다.
     */
    fun onStartRoutine(routineId: Long, discardUntouched: suspend (workoutId: Long) -> Unit = ::discardByStored) =
        startOrAsk(PendingStart.FromRoutine(routineId), discardUntouched)

    fun onStartEmpty(discardUntouched: suspend (workoutId: Long) -> Unit = ::discardByStored) =
        startOrAsk(PendingStart.Empty, discardUntouched)

    /** 저장된 운동만 보고 버린다. 화면 이동을 다루지 않을 때(테스트) 쓴다. */
    private suspend fun discardByStored(workoutId: Long) {
        workoutRepository.discardWorkoutIfUntouched(workoutId)
    }

    /** 손댄 진행 중인 운동이 있으면 묻고, 손대지 않은 운동이면 버리고 시작하고, 없으면 바로 시작한다. */
    private fun startOrAsk(pending: PendingStart, discardUntouched: suspend (workoutId: Long) -> Unit) {
        if (!leaving.begin()) return
        val inProgress = uiState.value.inProgress
        when {
            inProgress == null -> start(pending)
            inProgress.untouched -> viewModelScope.launch {
                // 화면 상태가 늦게 따라온 사이에 손댔을 수 있다. 확인한 뒤 버리면 그사이에 또 손댈 수 있어, 먼저 버려 보고 남았으면 묻는다(#251).
                // 막 닫힌 운동 중 화면도 같은 운동을 버리는 중일 수 있다(#236). 이미 없으면 아무것도 하지 않는다.
                discardUntouched(inProgress.workoutId)
                val kept = workoutRepository.observeWorkout(inProgress.workoutId).first()?.takeIf { it.isInProgress }
                if (kept != null) ask(HomeDialog.InProgress(kept.toInProgressUi().copy(untouched = false), pending)) else start(pending)
            }
            else -> ask(HomeDialog.InProgress(inProgress, pending))
        }
    }

    /** 물음의 "이어서 하기". */
    fun onPromptResume() {
        val prompt = dialog.value as? HomeDialog.InProgress ?: return
        dialog.value = null
        leaving.begin()
        started.trySend(prompt.workout.workoutId)
    }

    /**
     * 물음의 "끝내고 새로 시작". 진행 중인 운동을 완료한 세트만으로 저장하고(완료한 세트가 없으면 기록이 지워진다)
     * 새 운동을 시작한다. 운동 요약과 루틴 반영 물음(LOG-10)은 건너뛰고 루틴은 고치지 않는다.
     * 마지막 세트 뒤 20분이 지났으면 끝내기 전에 운동 시간을 묻는다(#255).
     */
    fun onPromptFinishAndStart() {
        val prompt = dialog.value as? HomeDialog.InProgress ?: return
        dialog.value = null
        leaving.begin()
        viewModelScope.launch {
            val workout = workoutRepository.observeWorkout(prompt.workout.workoutId).first()
            val pause = workout?.takeIf { forgotten?.shouldAsk(it) == true }?.pause()
            if (pause != null) {
                ask(HomeDialog.FinishTime(pause, workout.startedAt, prompt.pending))
                return@launch
            }
            finishAndStart(prompt.workout.workoutId, end = null, prompt.pending)
        }
    }

    /** 진행 중인 운동을 끝내고 새 운동을 시작한다. 그 사이 다른 곳에서 끝났거나 없어졌으면 다시 끝내지 않고 새 운동도 시작하지 않는다(#255). */
    private suspend fun finishAndStart(workoutId: Long, end: Instant?, pending: PendingStart) {
        val outcome = finisher.finish(workoutId, applyToRoutine = false, end)
        if ((outcome as? FinishOutcome.Done)?.result != null) start(pending) else leaving.reset()
    }

    /** 홈의 이어서 하기 면에 지난 시간이 보인다. 휴대폰 알림으로 또 알리지 않는다(#255). */
    fun onIdleShown(pause: WorkoutPause) {
        forgotten?.onIdleShown(pause)
    }

    /** 운동 시간을 골랐다(#255). [end]로 끝내고 새 운동을 시작한다. */
    fun onFinishTimeChosen(end: Instant) {
        val prompt = dialog.value as? HomeDialog.FinishTime ?: return
        dialog.value = null
        leaving.begin()
        viewModelScope.launch { finishAndStart(prompt.pause.workoutId, end, prompt.pending) }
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
        commands.pin(routineId)
    }

    /** 카드의 "자동 순서로"(HOME-03). */
    fun onUnpin() {
        commands.unpin()
    }

    fun onDeleteRequest(routineId: Long) {
        val routine = uiState.value.routines.firstOrNull { it.routine.id == routineId } ?: return
        dialog.value = HomeDialog.DeleteRoutine(routineId, routine.routine.name)
    }

    /** 루틴을 지운다. 지난 운동 기록은 남고, 직접 고른 루틴이었으면 고른 것이 풀린다(저장소가 한다). */
    fun onDeleteConfirm() {
        val prompt = dialog.value as? HomeDialog.DeleteRoutine ?: return
        dialog.value = null
        commands.delete(prompt.routineId)
    }

    /** "새 루틴"과 "루틴 만들기". [onCreated]는 만든 루틴의 편집을 열고, 열었는지를 돌려준다. 열지 못하면 만든 루틴을 버린다(#223). 받지 않은 누르기면 false를 돌려준다. */
    fun createRoutine(onCreated: (Long) -> Boolean): Boolean {
        if (!leaving.begin()) return false
        commands.create { id -> onCreated(id).also { leaving.settle() } }
        return true
    }

    /** 만든 루틴이 남아 있는지. 버린 루틴이면 [uiState]에서도 빠진 뒤에 false를 돌려준다(#244). */
    suspend fun hasRoutine(routineId: Long): Boolean {
        if (commands.exists(routineId)) return true
        uiState.first { state -> state.routines.none { it.routine.id == routineId } }
        return false
    }

    /**
     * 그 사이에 다른 곳에서 운동이 시작됐으면 새로 시작하지 않고 그 운동을 이어서 한다.
     * 저장하는 사이 이 화면 상태가 사라졌으면(앱이 닫힘) 열 화면이 없으므로 방금 만든 운동을 버린다. 이미 있던 운동에는 고른 종목이
     * 저장되는 중일 수 있어 건드리지 않는다(#251). 저장한 뒤 취소되면 식별자를 잃어
     * 버릴 수 없으므로 여기는 취소하지 않는다(#236, 새 루틴의 [RoutineListCommands.create]와 같다).
     */
    private fun start(pending: PendingStart) {
        viewModelScope.launch {
            val screenState = currentCoroutineContext()
            withContext(NonCancellable) {
                var created = true
                val id = try {
                    when (pending) {
                        is PendingStart.FromRoutine -> workoutRepository.startFromRoutine(pending.routineId, clock())
                        PendingStart.Empty -> workoutRepository.startEmpty(clock())
                    }
                } catch (e: WorkoutInProgressException) {
                    created = false
                    e.workoutId
                }
                when {
                    screenState.isActive -> started.send(id)
                    created -> workoutRepository.discardWorkoutIfUntouched(id)
                }
            }
        }
    }
}
