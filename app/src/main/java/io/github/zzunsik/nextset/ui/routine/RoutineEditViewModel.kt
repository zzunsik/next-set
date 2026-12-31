package io.github.zzunsik.nextset.ui.routine

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.zzunsik.nextset.domain.model.RoutineDetail
import io.github.zzunsik.nextset.domain.model.RoutineExercise
import io.github.zzunsik.nextset.domain.model.Settings
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.repository.ExerciseRepository
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.ui.component.NumberPadEvent
import io.github.zzunsik.nextset.ui.component.NumberPadField
import io.github.zzunsik.nextset.ui.component.NumberPadKey
import io.github.zzunsik.nextset.ui.component.NumberPadSession
import io.github.zzunsik.nextset.ui.component.NumberPadSpec
import io.github.zzunsik.nextset.ui.navigation.CloseRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 루틴 편집 화면이 그리는 상태. */
data class RoutineEditUiState(
    val isNew: Boolean = false,
    /** 이름 칸의 글자. 비어 있으면 저장소에는 "새 루틴"으로 저장돼 있다. */
    val name: String = "",
    /** 루틴 안의 순서대로. */
    val exercises: List<RoutineExercise> = emptyList(),
    /** 저장소에서 아직 루틴을 받지 못해 그릴 것이 없다. 막 만든 빈 새 루틴은 받기 전에도 false다. */
    val loading: Boolean = true,
    /** 루틴이 없다(다른 곳에서 지웠다). */
    val missing: Boolean = false,
    /** 펼친 종목 행([RoutineExercise.id]). 펼친 행에서 세트 수와 목표를 바로 적는다. 접혀 있으면 null. */
    val expandedId: Long? = null,
    /** 펼친 행의 열린 숫자판. 닫혀 있으면 null. */
    val numberPad: NumberPadSession<TargetField>? = null,
    /** 펼친 행 다음에 이어 적을, 함께 더한 종목이 있다. 그러면 마지막 칸의 "다음" 키가 "완료"로 바뀌지 않는다. */
    val hasNextToFill: Boolean = false,
    /** 설정의 휴식 시간 기본값(SET-01). 펼친 행의 휴식 시간 칸이 "기본값 따름(2분)"으로 보인다. */
    val defaultRestSeconds: Int = Settings.DEFAULT_REST_SECONDS,
) {
    /** 숫자판의 키 구성. 함께 더한 다음 종목이 있으면 마지막 칸에서도 "다음"이다. */
    val numberPadSpec: NumberPadSpec?
        get() = numberPad?.let { NumberPadSpec(it.focused.kind, it.isLastField && !hasNextToFill) }
}

/**
 * 루틴 편집(RTN-01~RTN-04). 저장 버튼 없이 고칠 때마다 저장한다(NF-09). 쓰기는 부른 순서대로 한다([SerialWriter]).
 *
 * 종목 행을 펼치면 세트 수와 목표를 그 자리에서 적는다. 종목을 더하면 새로 더한 첫 종목을 펼치고,
 * 그 종목의 마지막 칸에서 숫자판의 "다음"을 누르면 함께 더한 다음 종목을 펼쳐 이어 적는다.
 * 목표는 비워 둔 채 더한다. 지난 기록으로 미리 채우지 않는다(#154 결정).
 * 펼친 행에서 종목의 휴식 시간도 고른다(#170). 휴식 시간은 종목마다 하나라 종목 설정과 같은 값을 고친다(REST-03).
 *
 * @param isNew "새 루틴"으로 막 만든 루틴이다. 이름도 종목도 없이 나가면 버린다([leave]).
 * @param newRoutineName 이름을 비웠을 때 저장할 이름("새 루틴"). 문자열 리소스에서 받는다(NF-03).
 * @param exerciseRepository 휴식 시간을 저장할 곳. 없으면(휴식 시간을 다루지 않는 테스트) 고른 휴식 시간을 버린다.
 * @param settingsRepository 휴식 시간 기본값을 읽을 곳. 없으면 [Settings.DEFAULT_REST_SECONDS]를 보인다.
 * @param edits 화면이 `leave` 없이 닫혀도 저장을 마치고 빈 새 루틴을 버리는 곳(#233). 없으면(화면 이동을 다루지 않는 테스트) 저장은 이 화면과 함께 끝난다.
 */
class RoutineEditViewModel(
    private val repository: RoutineRepository,
    private val routineId: Long,
    val isNew: Boolean,
    private val newRoutineName: String,
    private val exerciseRepository: ExerciseRepository? = null,
    settingsRepository: SettingsRepository? = null,
    private val edits: NewRoutineEdits? = null,
) : ViewModel() {
    private val writes = edits?.writes ?: SerialWriter(viewModelScope)
    private val detail: Flow<RoutineDetail?> = repository.observeRoutine(routineId)
    private val defaultRest: Flow<Int> =
        settingsRepository?.observeSettings()?.map { it.defaultRestSeconds }?.onStart { emit(Settings.DEFAULT_REST_SECONDS) }
            ?: flowOf(Settings.DEFAULT_REST_SECONDS)

    /**
     * 이름 칸의 글자. 저장소에서 처음 읽기 전에는 null이다. 처음 한 번만 저장소에서 채우고 그 뒤로는 친 글자를 따른다.
     * 입력 칸은 이 값을 [uiState]를 거치지 않고 바로 읽는다([nameText]). StateFlow를 한 번 거쳐 늦게 돌아온 값을 칸에 다시 넣으면
     * 빠르게 친 글자가 사라진다(에뮬레이터에서 확인).
     */
    private val name = MutableStateFlow<String?>(null)

    /** 화면에서 고친 세트 수와 목표. 저장소의 Flow가 따라오기 전에도 친 값이 보이게 덮어 쓴다. 종목 설정을 열면 그 종목 것을 버린다. */
    private data class Draft(val setCount: Int, val target: Target)

    private val drafts = MutableStateFlow<Map<Long, Draft>>(emptyMap())
    private val expandedId = MutableStateFlow<Long?>(null)
    private val numberPad = MutableStateFlow<NumberPadSession<TargetField>?>(null)

    /** 마지막으로 함께 더한 종목들(더한 순서). 앞 종목의 마지막 칸에서 "다음"을 누르면 다음 종목을 펼친다. */
    private val fillQueue = MutableStateFlow<List<Long>>(emptyList())

    /** 이름 칸에 보일 글자. Compose 상태라 친 즉시 칸에 반영된다. */
    var nameText: String by mutableStateOf("")
        private set

    /**
     * 막 만들어 아직 비어 있는 새 루틴이다. 무엇을 그릴지 알고 있으므로 저장소에서 읽기 전에도 빈 이름 칸과 빈 목록을 그린다(#244).
     * 이름이나 종목을 넣은 새 루틴이 복원된 때는 읽은 뒤에 그린다.
     */
    private val startsBlank = isNew && edits?.isUntouched(routineId) == true

    /**
     * 빈 새 루틴을 버리기 시작해 이 화면이 곧 닫힌다([leave]). 이때 다른 화면을 위에 열면 이 화면은 닫히지 않고 루틴만 없어지므로,
     * 화면을 잇는 곳은 이 값이 true면 다른 화면을 열지 않는다.
     */
    var isClosing = false
        private set

    /** 나가기([leave])나 지우기([delete])를 마쳐 이 화면을 닫아 달라는 요청. 지금 그려진 화면이 받아 닫는다(#246). */
    val closeRequest = CloseRequest<Unit>()

    /** 이 화면에서 다른 화면을 연 횟수. [leave]를 부른 뒤에 늘었으면 나가지 않은 것이다. */
    private var opened = 0

    init {
        viewModelScope.launch {
            val stored = detail.first()?.routine?.name.orEmpty()
            // 새 루틴은 "새 루틴"으로 저장돼 있어도 칸을 비워 둔다. 안내 글 "루틴 이름"이 보인다.
            if (name.value == null) {
                val initial = if (isNew && stored == newRoutineName) "" else stored
                nameText = initial
                name.value = initial
            }
        }
    }

    val uiState: StateFlow<RoutineEditUiState> = combine(
        combine(detail, name, defaultRest, ::Triple),
        drafts,
        expandedId,
        numberPad,
        fillQueue,
    ) { (detail, name, defaultRest), drafts, expanded, pad, queue ->
        val exercises = detail?.exercises.orEmpty().map { item ->
            drafts[item.id]?.let { item.copy(setCount = it.setCount, target = it.target) } ?: item
        }
        RoutineEditUiState(
            isNew = isNew,
            name = name.orEmpty(),
            exercises = exercises,
            loading = name == null && !startsBlank,
            // 버린 새 루틴은 화면이 닫히는 동안에만 빈 본문을 그대로 그린다. 제목만 남기지 않는다(#244).
            // 닫히지 않는 화면에 그리면 저장되지 않을 이름과 종목을 받게 된다.
            missing = name != null && detail == null && !isClosing && edits?.isDiscarded(routineId) != true,
            expandedId = expanded,
            numberPad = pad,
            hasNextToFill = nextToFill(expanded, queue, exercises) != null,
            defaultRestSeconds = defaultRest,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RoutineEditUiState(isNew = isNew, loading = !startsBlank))

    /** 이름을 바꾼다(RTN-01). 비우면 "새 루틴"으로 저장한다. 루틴 이름은 비어 있을 수 없다. */
    fun onNameChange(value: String) {
        nameText = value
        name.value = value
        edits?.onNameChange(routineId, value)
        writes.enqueue { repository.renameRoutine(routineId, value.trim().ifEmpty { newRoutineName }) }
    }

    /**
     * 종목 고르기에서 고른 종목을 고른 순서대로 끝에 더한다(RTN-02). 세트 수는 [DEFAULT_SET_COUNT], 목표는 비운다.
     * 더한 뒤 새로 더한 첫 종목을 펼친다.
     */
    fun addExercises(exerciseIds: List<String>) {
        if (exerciseIds.isEmpty()) return
        edits?.onExercisesAdded(routineId)
        writes.enqueue {
            val added = exerciseIds.map { repository.addRoutineExercise(routineId, it, DEFAULT_SET_COUNT) }
            numberPad.value = null
            fillQueue.value = added
            expandedId.value = added.first()
        }
    }

    /** 종목 행을 펼치거나 접는다. 다른 행을 펼치면 앞 행은 접힌다. 열린 숫자판은 닫는다. */
    fun onToggleExercise(itemId: Long) {
        numberPad.value = null
        expandedId.value = if (expandedId.value == itemId) null else itemId
    }

    /** 펼친 행의 세트 수를 [delta]만큼 바꾼다. 1 아래나 [MAX_SET_COUNT] 위로는 가지 않는다(RTN-04). */
    fun onSetCountChange(itemId: Long, delta: Int) {
        val item = itemOf(itemId) ?: return
        val next = (item.setCount + delta).coerceIn(MIN_SET_COUNT, MAX_SET_COUNT)
        if (next != item.setCount) save(itemId, Draft(next, item.target))
    }

    /** 펼친 행의 목표 칸을 눌렀다. 숫자판을 열거나, 열려 있으면 그 칸으로 옮긴다. */
    fun onFieldClick(itemId: Long, field: TargetField) {
        val item = itemOf(itemId) ?: return
        if (expandedId.value != itemId) return
        val fields = item.exercise.recordType.targetFields()
        val index = fields.indexOf(field).takeIf { it >= 0 } ?: return
        val open = numberPad.value
        numberPad.value = if (open != null && open.fields.map { it.id } == fields) open.focus(index) else openPad(item, index)
    }

    /**
     * 숫자판 키. 값이 바뀌면 저장한다. "숫자판 닫기"는 숫자판만 닫는다. 마지막 칸의 "다음"은 함께 더한 다음 종목이 있으면
     * 그 종목을 펼쳐 첫 칸부터 이어 적고, 없으면 숫자판만 닫는다("완료", docs/DESIGN.md `NumberPad`).
     */
    fun onNumberPadKey(key: NumberPadKey) {
        val session = numberPad.value ?: return
        val itemId = expandedId.value ?: return
        val item = itemOf(itemId) ?: return
        val result = session.press(key)
        var target = item.target
        result.events.forEach { event ->
            if (event is NumberPadEvent.ValueChanged) target = target.with(event.id, event.amount)
        }
        if (target != item.target) save(itemId, Draft(item.setCount, target))
        val next = if (NumberPadEvent.Finished in result.events) {
            nextToFill(itemId, fillQueue.value, uiState.value.exercises)
        } else {
            null
        }
        if (next != null) {
            expandedId.value = next.id
            numberPad.value = openPad(next, 0)
        } else {
            numberPad.value = result.session
        }
    }

    /**
     * 펼친 행에서 종목의 휴식 시간을 골랐다(REST-03, #170). 고르면 바로 저장한다(NF-09). null이면 설정의 기본값을 따른다.
     * 값은 종목에 하나라 다른 루틴과 운동 중에도 같다. 저장소의 Flow가 종목을 다시 읽어 행에 보인다.
     */
    fun onRestChange(itemId: Long, seconds: Int?) {
        val exerciseRepository = exerciseRepository ?: return
        val exerciseId = itemOf(itemId)?.exercise?.id ?: return
        writes.enqueue { exerciseRepository.setRestSeconds(exerciseId, seconds) }
    }

    /** 종목 설정 화면을 연다. 숫자판을 닫고, 그 화면이 고친 값을 보이도록 이 화면이 들고 있던 값을 버린다. */
    fun onOpenExercise(itemId: Long) {
        numberPad.value = null
        drafts.value -= itemId
    }

    /** 종목 순서를 [orderedIds]로 바꾼다(RTN-02). */
    fun reorder(orderedIds: List<Long>) {
        if (orderedIds == uiState.value.exercises.map { it.id }) return
        writes.enqueue { repository.reorderRoutineExercises(routineId, orderedIds) }
    }

    /** 종목 설정에서 뺀 종목을 같은 자리에 다시 넣는다("되돌리기"). */
    fun restore(removed: RemovedRoutineExercise) {
        writes.enqueue {
            val newId = repository.addRoutineExercise(routineId, removed.exerciseId, removed.setCount, removed.target)
            val ids = detail.first()?.exercises.orEmpty().map { it.id }.filter { it != newId }
            val ordered = ids.toMutableList().apply { add(removed.position.coerceIn(0, size), newId) }
            repository.reorderRoutineExercises(routineId, ordered)
        }
    }

    /** 루틴을 지운다(RTN-01). 지난 운동 기록은 남는다. 끝나면 화면을 닫아 달라고 한다([closeRequest]). */
    fun delete() {
        val screen = closeRequest.begin()
        writes.enqueue {
            repository.deleteRoutine(routineId)
            closeRequest.request(Unit, screen)
        }
    }

    /**
     * 화면을 나간다. 앞서 부른 쓰기를 마친 뒤 화면을 닫아 달라고 한다([closeRequest]).
     * 새 루틴인데 이름도 종목도 없으면 버린다(docs/DESIGN.md "루틴 편집").
     *
     * 이 화면이 처음 읽은 상태가 아니라 저장소에 있는 지금 상태로 판단한다([RoutineRepository.discardIfBlank]). 같은 루틴의 편집 화면이
     * 둘 열렸을 때(#103) 아래에 남은 예전 화면은 이름 칸이 빈 채로 남아 있어, 위 화면에서 이름을 붙인 루틴을 지울 수 있었다.
     * 직접 "새 루틴"이라고 적은 이름은 화면이 복원되면 이름 칸이 비므로 [NewRoutineEdits.isNamed]도 본다.
     *
     * 앞서 부른 쓰기를 기다리는 사이 이 화면에서 종목 고르기 같은 다른 화면을 열었으면([onOpened]) 나가지 않은 것이므로 버리지도 닫지도
     * 않는다. 버리기 시작한 뒤에는 [isClosing]이 다른 화면을 열지 못하게 한다.
     * 버리지 않았으면 화면이 남아도 버튼이 먹도록 [isClosing]을 바로 되돌린다(#246).
     */
    fun leave() {
        val openedBefore = opened
        val screen = closeRequest.begin()
        writes.enqueue {
            if (opened != openedBefore) return@enqueue
            if (isNew && name.value.isNullOrBlank() && edits?.isNamed(routineId) != true) {
                // 두 번 나가면 두 번째에는 버릴 루틴이 이미 없다. 닫히는 중인 화면은 그대로 둔다.
                val before = isClosing
                // 이미 없는 루틴의 화면은 본문을 되살리지 않는다.
                if (!uiState.value.missing) isClosing = true
                var discarded = false
                try {
                    discarded = repository.discardIfBlank(routineId, newRoutineName)
                } finally {
                    if (!discarded) isClosing = before
                }
            }
            closeRequest.request(Unit, screen)
        }
    }

    /** 이 화면에서 다른 화면을 위에 열었다. 앞서 부른 [leave]가 아직 기다리고 있으면 취소한다. */
    fun onOpened() {
        opened++
        closeRequest.clear()
    }

    private fun itemOf(itemId: Long): RoutineExercise? = uiState.value.exercises.find { it.id == itemId }

    private fun openPad(item: RoutineExercise, index: Int): NumberPadSession<TargetField> {
        val fields = item.exercise.recordType.targetFields()
        return NumberPadSession.open(fields.map { NumberPadField(it, it.kind, item.target.amountOf(it)) }, index)
    }

    private fun save(itemId: Long, draft: Draft) {
        drafts.value += itemId to draft
        writes.enqueue { repository.updateRoutineExercise(itemId, draft.setCount, draft.target) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /** [expanded] 다음에 이어 적을, 함께 더한 종목. [queue]에 없는 행을 펼쳤거나 마지막이면 null. */
        fun nextToFill(expanded: Long?, queue: List<Long>, exercises: List<RoutineExercise>): RoutineExercise? {
            val index = queue.indexOf(expanded ?: return null).takeIf { it >= 0 } ?: return null
            return queue.drop(index + 1).firstNotNullOfOrNull { id -> exercises.find { it.id == id } }
        }
    }
}
