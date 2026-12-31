package io.github.zzunsik.nextset.ui.workout

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.zzunsik.nextset.domain.model.FinishResult
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Settings
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.ExerciseRepository
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.FinishBlocker
import io.github.zzunsik.nextset.domain.rest.FinishOutcome
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.domain.rest.WorkoutPause
import io.github.zzunsik.nextset.domain.rest.pause
import io.github.zzunsik.nextset.domain.rest.WorkoutFinisher
import io.github.zzunsik.nextset.domain.rest.finishBlocker
import io.github.zzunsik.nextset.domain.rule.isFilled
import io.github.zzunsik.nextset.domain.rule.isUntouched
import io.github.zzunsik.nextset.domain.rule.recordSetIdsAgainst
import io.github.zzunsik.nextset.domain.rule.suggestedValue
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.component.NumberEntry
import io.github.zzunsik.nextset.ui.component.NumberPadEvent
import io.github.zzunsik.nextset.ui.component.NumberPadField
import io.github.zzunsik.nextset.ui.component.NumberPadKey
import io.github.zzunsik.nextset.ui.component.NumberPadSession
import io.github.zzunsik.nextset.ui.component.numberFieldKinds
import io.github.zzunsik.nextset.ui.navigation.CloseRequest
import io.github.zzunsik.nextset.ui.routine.SerialWriter
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import io.github.zzunsik.nextset.domain.rule.setTimerElapsedSeconds
import io.github.zzunsik.nextset.domain.rule.SetTimerAlert
import io.github.zzunsik.nextset.domain.rest.RestTimer
import io.github.zzunsik.nextset.domain.rest.SetTimer

/** 운동 중 화면이 한 번만 처리하는 일. */
sealed interface WorkoutEvent {
    /** 최고 기록을 넘는 세트를 완료했다(LOG-14). 판정은 저장소가 했다. 완료한 그 자리에서만 보낸다. */
    data class NewRecord(val exerciseName: String) : WorkoutEvent

    /**
     * 세트를 완료했다. 휴식 타이머(#26)가 이 신호로 시작한다(REST-01).
     * [restSeconds]는 종목의 휴식 시간이고 null이면 설정의 기본값을 쓴다(REST-03).
     */
    data class SetCompleted(val setId: Long, val workoutExerciseId: Long, val restSeconds: Int?) : WorkoutEvent

    /** 완료를 풀었다. 그 세트로 시작한 휴식 타이머가 멈춘다(docs/DESIGN.md `SetRow`). */
    data class SetUncompleted(val setId: Long) : WorkoutEvent

    /** 세트를 지웠다. "되돌리기"가 있는 알림 줄을 보인다. */
    data object SetDeleted : WorkoutEvent

    /** 화면을 떠난다. */
    data class Exit(val destination: WorkoutExit) : WorkoutEvent
}

sealed interface WorkoutExit {
    /** 버렸거나 운동이 없어졌다. 홈으로 간다. */
    data object Home : WorkoutExit

    /** 끝냈다. 운동 요약으로 간다. */
    data class Finished(val workoutId: Long) : WorkoutExit
}

/**
 * 운동 중 화면의 상태(LOG-01~LOG-14). 화면은 데이터베이스에서 흘러온 운동을 그린다.
 * 입력 한 번이 쓰기 한 번이고(NF-09) 쓰기는 누른 순서대로 한다([writes]).
 *
 * 화면이 들고 있는 것은 열린 숫자판과 대화상자뿐이다. 값과 완료 여부는 모두 저장돼 있고 최고 기록 표시는 저장된 기록에서 계산해서
 * 화면을 없앴다 다시 만들어도, 프로세스가 죽었다 살아나도 그대로다(LOG-13).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutViewModel(
    private val workoutRepository: WorkoutRepository,
    private val routineRepository: RoutineRepository,
    private val workoutId: Long,
    private val clock: () -> Instant = Instant::now,
    /** 기본 휴식 시간을 읽는다. 없으면 기본값(2분)을 쓴다. */
    private val settingsRepository: SettingsRepository? = null,
    /** 종목의 휴식 시간을 고친다(REST-03). 없으면 고르기만 하고 저장하지 않는다. */
    private val exerciseRepository: ExerciseRepository? = null,
    /** 시간 종목의 세트 타이머(LOG-18). 없으면 시작 버튼을 눌러도 아무 일도 없다. */
    private val setTimer: SetTimer? = null,
    /** 휴식 타이머. 세트 타이머를 시작하면 끝낸다(LOG-18, #205). 휴식을 시작하는 것은 [WorkoutEvent.SetCompleted]를 받는 쪽이다. */
    private val restTimer: RestTimer? = null,
    /** 화면이 나가기([onLeave]) 없이 닫혀도 저장을 마치는 곳(#236). 없으면(화면 이동을 다루지 않는 테스트) 저장은 이 화면과 함께 끝난다. */
    records: UntouchedRecords? = null,
    /** 끝내기를 잊은 운동 알리기(#255). 없으면 운동 시간을 묻지 않는다. */
    private val forgotten: ForgottenWorkoutReminder? = null,
) : ViewModel() {
    private val writes = records?.writes ?: SerialWriter(viewModelScope)
    private val finisher = WorkoutFinisher(workoutRepository, routineRepository, clock) { Log.w(TAG, "루틴에 반영하지 못했다", it) }
    private val previousCache = mutableMapOf<Pair<String, RecordType>, List<SetValue>>()
    private val local = MutableStateFlow(LocalState())
    private val eventChannel = Channel<WorkoutEvent>(Channel.BUFFERED)
    private var lastDeleted: DeletedSet? = null
    private var exited = false

    val events: Flow<WorkoutEvent> = eventChannel.receiveAsFlow()

    private val defaultRest: Flow<Int> = settingsRepository?.observeSettings()?.map { it.defaultRestSeconds }
        ?.onStart { emit(Settings.DEFAULT_REST_SECONDS) }
        ?: flowOf(Settings.DEFAULT_REST_SECONDS)

    /**
     * 저장된 운동, 그 종목들의 직전 기록, 최고 기록을 세운 세트. 운동이 없어지면 null이다.
     * 최고 기록 표시는 요약(HIST-03)과 같은 규칙으로 기록에서 계산한다. 따로 들고 있지 않아 다시 만들어도 남는다(#76).
     */
    private val stored: StateFlow<Stored?> = combine(
        workoutRepository.observeWorkout(workoutId),
        workoutRepository.observeFinishedWorkouts(),
    ) { workout, finished -> workout to finished }
        .mapLatest { (workout, finished) -> workout?.let { Stored(it, previousOf(it), it.recordSetIdsAgainst(finished)) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val runningTimer: Flow<SetTimerUi?> = (setTimer?.state ?: flowOf(null)).map { timer ->
        timer?.takeIf { it.workoutId == workoutId && !it.finished }?.let { SetTimerUi(it.setId, it.endsAt, it.totalMillis) }
    }

    val uiState: StateFlow<WorkoutUiState> = combine(stored, local, defaultRest, runningTimer) { stored, local, defaultRest, timer ->
        if (stored == null) {
            WorkoutUiState(loading = true, dialog = local.dialog, defaultRestSeconds = defaultRest)
        } else {
            buildWorkoutUiState(stored.workout, stored.previous, local.numberPad, stored.records, local.dialog)
                .copy(defaultRestSeconds = defaultRest, expandedSetId = local.expandedSetId, followNextSet = local.followNextSet, setTimer = timer)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WorkoutUiState())

    init {
        // 세트 타이머가 0이 되어 완료한 세트가 최고 기록이면 화면에서 완료할 때처럼 알린다(LOG-14).
        setTimer?.let { timer ->
            viewModelScope.launch {
                timer.finished.collect { done ->
                    if (done.workoutId == workoutId && done.isNewRecord) eventChannel.send(WorkoutEvent.NewRecord(done.exerciseName))
                }
            }
        }
        // 운동이 지워졌거나(다른 곳에서 버림) 이미 끝났으면 홈으로 간다.
        viewModelScope.launch {
            var incomplete: Set<Long>? = null
            workoutRepository.observeWorkout(workoutId).collect { workout ->
                if (workout == null || !workout.isInProgress) exit(WorkoutExit.Home)
                val sets = workout?.exercises?.flatMap { it.sets }.orEmpty()
                // 화면 밖(알림의 '세트 완료', 세트 타이머)에서 완료하면 화면에서 완료할 때처럼 펼친 세트가 다음 세트로 간다(LOG-22).
                // 숫자판을 열어 고치는 중이면 그대로 둔다.
                val completedNow = incomplete?.let { before -> sets.any { it.isCompleted && it.id in before } } == true
                if (completedNow) local.update { if (it.numberPad == null) it.copy(expandedSetId = null, followNextSet = true) else it }
                incomplete = sets.filterNot { it.isCompleted }.map { it.id }.toSet()
                // 묻는 사이 알림에서 세트를 완료했으면 더는 잊은 운동이 아니다(#255).
                val asked = (local.value.dialog as? WorkoutDialog.FinishTime)?.pause
                if (asked != null && asked != workout?.pause()) dismissDialog()
            }
        }
    }

    private suspend fun previousOf(workout: Workout): Map<Long, List<SetValue>> =
        workout.exercises.associate { exercise ->
            val key = exercise.exercise.id to exercise.recordType
            exercise.id to previousCache.getOrPut(key) {
                workoutRepository.getPreviousSets(exercise.exercise.id, exercise.recordType, workout.startedAt)
            }
        }

    private fun write(block: suspend () -> Unit) = writes.enqueue(block)

    private fun exit(destination: WorkoutExit) {
        if (exited) return
        exited = true
        eventChannel.trySend(WorkoutEvent.Exit(destination))
    }

    // ---- 세트 칸과 숫자판 ----

    /** 한 세트만 펼친다. 펼친 세트의 머리를 다시 누르면 접는다(LOG-17). */
    fun onSelectSet(setId: Long) {
        if (uiState.value.findSet(setId) == null) return
        local.update { state ->
            val current = state.numberPad?.focused?.id?.setId ?: if (state.followNextSet) uiState.value.nextSet?.setId else state.expandedSetId
            state.copy(expandedSetId = if (current == setId) null else setId, followNextSet = false, numberPad = null)
        }
    }

    /** 숫자판과 같은 범위를 지킨다. 빠르게 누른 증감도 쓰기 순서마다 최신 저장 값에 적용한다. */
    fun onAdjust(setId: Long, kind: NumberFieldKind, direction: Int) {
        require(direction == -1 || direction == 1)
        val (block, _) = uiState.value.findSet(setId) ?: return
        if (kind !in block.recordType.numberFieldKinds()) return
        val step = when (kind) {
            NumberFieldKind.WEIGHT -> Weight.STEP_2_5KG.grams
            NumberFieldKind.REPS -> 1
            NumberFieldKind.DURATION -> 5
        } * direction
        if (local.value.numberPad?.focused?.id?.setId == setId) {
            onFieldClick(setId, kind)
            onNumberPadKey(NumberPadKey.Step(step))
            return
        }
        write {
            val workout = workoutRepository.observeWorkout(workoutId).first() ?: return@write
            val exercise = workout.exercises.firstOrNull { item -> item.sets.any { it.id == setId } } ?: return@write
            val set = exercise.sets.first { it.id == setId }
            val amount = NumberEntry.of(kind, set.value.amountOf(kind)).press(NumberPadKey.Step(step)).amount
            val value = when (kind) {
                NumberFieldKind.WEIGHT -> set.value.copy(weight = amount?.let(::Weight))
                NumberFieldKind.REPS -> set.value.copy(reps = amount)
                NumberFieldKind.DURATION -> set.value.copy(durationSeconds = amount)
            }
            workoutRepository.updateSet(setId, value)
        }
    }

    /** 칸을 눌렀다. 같은 행이 열려 있으면 그 칸으로 옮기고, 아니면 그 행의 숫자판을 연다. */
    fun onFieldClick(setId: Long, kind: NumberFieldKind) {
        val (block, row) = uiState.value.findSet(setId) ?: return
        local.update { state ->
            val open = state.numberPad
            val kinds = block.recordType.numberFieldKinds()
            val index = kinds.indexOf(kind)
            val session = if (open != null && open.focused.id.setId == setId) {
                open.focus(index)
            } else {
                NumberPadSession.open(fieldsOf(row.id, row.value, block.recordType), index)
            }
            state.copy(numberPad = session)
        }
    }

    fun onNumberPadKey(key: NumberPadKey) {
        val session = local.value.numberPad ?: return
        val result = session.press(key)
        local.update { it.copy(numberPad = result.session) }
        result.events.forEach { event ->
            when (event) {
                is NumberPadEvent.ValueChanged -> {
                    val fields = result.session?.fields ?: session.fields
                    val setId = event.id.setId
                    val value = valueOf(fields)
                    write { workoutRepository.updateSet(setId, value) }
                }
                // "완료"는 세트를 완료하고 숫자판을 닫는다(docs/DESIGN.md `NumberPad`).
                NumberPadEvent.Finished -> completeSet(session.focused.id.setId, session.fields)
                is NumberPadEvent.FocusMoved, NumberPadEvent.Closed -> Unit
            }
        }
    }

    // ---- 운동 시작(#213) ----

    /** 운동 시작 버튼. 누른 때부터 운동 시간이 흐른다. 이미 흐르고 있으면 저장소가 아무것도 하지 않는다. */
    fun onStartClock() {
        val now = clock()
        write { workoutRepository.startClock(workoutId, now) }
    }

    // ---- 세트 타이머(LOG-18) ----

    /**
     * 시간 종목의 세트를 입력 칸의 시간부터 거꾸로 센다. 칸이 비었거나 이미 완료한 세트면 시작하지 않는다.
     * 휴식 중이면 휴식을 끝낸다. 알림의 '타이머 시작'과 같다(#205). 두면 두 타이머의 카운트다운 소리가 겹친다.
     */
    fun onSetTimerStart(setId: Long) {
        val timer = setTimer ?: return
        val (block, row) = uiState.value.findSet(setId) ?: return
        if (block.recordType != RecordType.DURATION || row.completed) return
        val seconds = row.value.durationSeconds?.takeIf { it > 0 } ?: return
        // 숫자판에서 고친 값은 이미 쓰기 순서에 들어가 있다. 타이머가 도는 동안 숫자판은 닫는다.
        local.update { it.copy(numberPad = it.numberPad?.takeIf { pad -> pad.focused.id.setId != setId }) }
        // 세트를 시작했으니 운동 시간도 흐른다. 바로 뒤로 가도 버리지 않게 나가기([onLeave])보다 먼저 쓰기 순서에 넣는다(#213).
        onStartClock()
        // 알림 시점은 시작하는 순간의 설정 값이다(SET-04).
        viewModelScope.launch {
            val alert = settingsRepository?.observeSettings()?.first()?.setTimerAlertSeconds ?: SetTimerAlert.DEFAULT_SECONDS
            // 세트 타이머를 먼저 시작한다. 휴식을 먼저 끝내면 서비스가 둘 다 없다고 보고 멈출 수 있다(docs/rest-timer.md).
            timer.start(workoutId, setId, seconds, alert)
            restTimer?.cancel()
        }
    }

    /** 도중에 멈추면 지난 시간을 입력 칸에 넣는다. 완료는 사용자가 정한다(#114). */
    fun onSetTimerStop() {
        val timer = setTimer ?: return
        val stopped = timer.stop()?.takeIf { it.workoutId == workoutId } ?: return
        val elapsed = setTimerElapsedSeconds(stopped.totalSeconds, stopped.remainingMillis(timer.now()))
        write {
            val workout = workoutRepository.observeWorkout(workoutId).first() ?: return@write
            val set = workout.exercises.flatMap { it.sets }.firstOrNull { it.id == stopped.setId } ?: return@write
            workoutRepository.updateSet(stopped.setId, set.value.copy(durationSeconds = elapsed))
        }
    }

    // ---- 완료 체크 ----

    /** 체크 버튼. 안 한 세트는 완료하고(LOG-04), 완료한 세트는 완료를 푼다(제안). */
    fun onCheck(setId: Long) {
        val (_, row) = uiState.value.findSet(setId) ?: return
        // 세는 중에 직접 완료하거나 완료를 풀면 타이머는 버린다.
        setTimer?.stopForSet(setId)
        if (row.completed) {
            write { workoutRepository.uncompleteSet(setId) }
            eventChannel.trySend(WorkoutEvent.SetUncompleted(setId))
        } else {
            val pad = local.value.numberPad?.takeIf { it.focused.id.setId == setId }
            completeSet(setId, pad?.fields)
        }
    }

    /**
     * 세트를 완료한다. 값을 고치지 않았으면 미리 채운 값이 그대로 기록이 된다(LOG-04).
     * 빈 칸이 있으면 완료하지 않고 첫 빈 칸의 숫자판을 연다(docs/DESIGN.md `SetRow` "값 없음").
     */
    private fun completeSet(setId: Long, editing: List<NumberPadField<SetFieldId>>?) {
        val (block, row) = uiState.value.findSet(setId) ?: return
        val value = editing?.let(::valueOf) ?: row.value
        if (!value.isFilled(block.recordType)) {
            val fields = editing ?: fieldsOf(setId, value, block.recordType)
            val empty = fields.indexOfFirst { it.amount == null }
            local.update { it.copy(numberPad = NumberPadSession.open(fields, empty)) }
            return
        }
        local.update { state -> state.copy(numberPad = state.numberPad?.takeIf { it.focused.id.setId != setId }, expandedSetId = null, followNextSet = true) }
        val restSeconds = storedExercise(block.id)?.exercise?.restSeconds
        write {
            val completion = workoutRepository.completeSet(setId, clock())
            if (completion.isNewRecord) {
                eventChannel.send(WorkoutEvent.NewRecord(block.name))
            }
            eventChannel.send(WorkoutEvent.SetCompleted(setId, block.id, restSeconds))
        }
    }

    // ---- 세트 더하고 지우기(LOG-09) ----

    /**
     * 세트를 더한다. 값은 직전 기록, 목표 순으로 미리 채우고(LOG-03) 그래도 빈 칸은 바로 위 행의 값으로 채운다
     * (docs/DESIGN.md `SetRow`).
     */
    fun onAddSet(workoutExerciseId: Long) {
        val block = uiState.value.exercises.firstOrNull { it.id == workoutExerciseId } ?: return
        val above = block.sets.lastOrNull()?.value
        val previous = stored.value?.previous?.get(workoutExerciseId)?.getOrNull(block.sets.size)
        val suggestion = suggestedValue(block.recordType, previous, block.target, above)
        write {
            val id = workoutRepository.addSet(workoutExerciseId)
            val created = workoutRepository.observeWorkout(workoutId).first()
                ?.exercises?.firstOrNull { it.id == workoutExerciseId }?.sets?.firstOrNull { it.id == id }
            if (created != null && created.value != suggestion) workoutRepository.updateSet(id, suggestion)
        }
    }

    /** 세트를 지운다. "되돌리기"로 같은 자리에 되살릴 수 있다. */
    fun onDeleteSet(setId: Long) {
        val (block, row) = uiState.value.findSet(setId) ?: return
        val stored = storedExercise(block.id)?.sets?.firstOrNull { it.id == setId } ?: return
        lastDeleted = DeletedSet(block.id, row.position, stored.value, stored.completedAt)
        setTimer?.stopForSet(setId)
        if (uiState.value.expandedSet?.second?.id == setId) local.update { it.copy(expandedSetId = null, followNextSet = true, numberPad = null) }
        write { workoutRepository.deleteSet(setId) }
        eventChannel.trySend(WorkoutEvent.SetDeleted)
    }

    fun onDeleteLastSet(workoutExerciseId: Long) {
        val last = uiState.value.exercises.firstOrNull { it.id == workoutExerciseId }?.sets?.lastOrNull() ?: return
        onDeleteSet(last.id)
    }

    fun onUndoDelete() {
        val deleted = lastDeleted ?: return
        lastDeleted = null
        write {
            workoutRepository.restoreSet(deleted.workoutExerciseId, deleted.position, deleted.value, deleted.completedAt)
        }
    }

    // ---- 종목(LOG-10) ----

    /** 종목 고르기에서 고른 종목을 고른 순서대로 끝에 더한다. 세트 하나를 미리 채워 만든다. */
    fun onExercisesPicked(exerciseIds: List<String>) {
        write { exerciseIds.forEach { workoutRepository.addExercise(workoutId, it) } }
    }

    fun onRemoveExerciseRequest(workoutExerciseId: Long) {
        val block = uiState.value.exercises.firstOrNull { it.id == workoutExerciseId } ?: return
        showDialog(WorkoutDialog.RemoveExercise(block.id, block.name))
    }

    fun onRemoveExerciseConfirm(workoutExerciseId: Long) {
        dismissDialog()
        if (uiState.value.expandedSet?.first?.id == workoutExerciseId) local.update { it.copy(expandedSetId = null, followNextSet = true, numberPad = null) }
        write { workoutRepository.removeExercise(workoutExerciseId) }
    }

    /** 종목을 [delta]칸 옮긴다(-1 위로, +1 아래로). */
    fun onMoveExercise(workoutExerciseId: Long, delta: Int) {
        val ids = uiState.value.exercises.map { it.id }.toMutableList()
        val from = ids.indexOf(workoutExerciseId)
        val to = from + delta
        if (from < 0 || to !in ids.indices) return
        ids.add(to, ids.removeAt(from))
        write { workoutRepository.reorderExercises(workoutId, ids) }
    }

    /**
     * 종목 순서 바꾸기 대화상자에서 끌어 놓은 순서([orderedIds])를 저장한다. 바로 저장한다(NF-09).
     * 순서가 그대로이거나 지금 종목과 다른 목록(그 사이에 종목을 더하거나 뺐다)이면 쓰지 않는다.
     */
    fun onReorderExercises(orderedIds: List<Long>) {
        val ids = uiState.value.exercises.map { it.id }
        if (orderedIds == ids || orderedIds.size != ids.size || orderedIds.toSet() != ids.toSet()) return
        write { workoutRepository.reorderExercises(workoutId, orderedIds) }
    }

    // ---- 메모(LOG-11) ----

    fun onExerciseNoteRequest(workoutExerciseId: Long) {
        val block = uiState.value.exercises.firstOrNull { it.id == workoutExerciseId } ?: return
        showDialog(WorkoutDialog.ExerciseNote(block.id, block.name, block.note.orEmpty()))
    }

    /** 메모는 글자를 칠 때마다 저장한다(NF-09). */
    fun onExerciseNoteChange(workoutExerciseId: Long, note: String) {
        local.update { state ->
            val dialog = state.dialog
            if (dialog is WorkoutDialog.ExerciseNote && dialog.workoutExerciseId == workoutExerciseId) {
                state.copy(dialog = dialog.copy(note = note))
            } else {
                state
            }
        }
        write { workoutRepository.updateExerciseNote(workoutExerciseId, note) }
    }

    fun onWorkoutNoteRequest() = showDialog(WorkoutDialog.WorkoutNote(uiState.value.note.orEmpty()))

    fun onWorkoutNoteChange(note: String) {
        local.update { state ->
            if (state.dialog is WorkoutDialog.WorkoutNote) state.copy(dialog = WorkoutDialog.WorkoutNote(note)) else state
        }
        write { workoutRepository.updateWorkoutNote(workoutId, note) }
    }

    fun onReorderRequest() = showDialog(WorkoutDialog.Reorder)

    // ---- 휴식 시간(REST-03) ----

    /** 종목 머리의 "휴식 2:00". 이 종목의 휴식 시간을 고르는 대화상자를 연다. */
    fun onRestTimeRequest(workoutExerciseId: Long) {
        val block = uiState.value.exercises.firstOrNull { it.id == workoutExerciseId } ?: return
        showDialog(WorkoutDialog.RestTime(block.exerciseId, block.name, block.restSeconds))
    }

    /** 고르면 바로 저장하고 닫는다. null이면 기본값을 따른다. 지금 도는 휴식은 그대로다. */
    fun onRestTimeChange(exerciseId: String, seconds: Int?) {
        dismissDialog()
        val repository = exerciseRepository ?: return
        write { repository.setRestSeconds(exerciseId, seconds) }
    }

    /** 대화상자를 답하지 않고 닫는다. 끝내기 물음이었으면 끝내지 않고, 골라 둔 운동 시간도 버린다(#255). */
    fun dismissDialog() {
        chosenEnd = null
        closeDialog()
    }

    /** 답을 받아 닫는다. */
    private fun closeDialog() = local.update { it.copy(dialog = null) }

    private fun showDialog(dialog: WorkoutDialog) = local.update { it.copy(dialog = dialog, numberPad = null) }

    // ---- 끝내기와 버리기 ----

    /**
     * 끝내기. docs/DESIGN.md "끝내기의 순서"대로 맞는 조건만 차례로 묻는다.
     * 1. 완료한 세트가 없다 → 버릴지 묻는다(제안: 빈 기록을 남기지 않는다).
     * 2. 완료하지 않은 세트가 있다 → 기록에 남지 않는다고 알린다.
     * 3. 종목 구성이나 세트 수가 루틴과 다르다 → 루틴에 반영할지 묻는다(LOG-10).
     *
     * 물음의 판단과 끝내는 일은 알림의 '운동 끝내기'(#171)와 같은 [WorkoutFinisher]가 한다.
     *
     * 마지막 세트를 완료하고 20분이 지났으면 그 앞에 운동 시간을 묻는다(#255, [onFinishTimeChosen]).
     */
    fun onFinishRequest() {
        if (answering || exited) return
        val workout = stored.value?.workout ?: return
        chosenEnd = null
        if (!askFinishTime(workout)) askBlocker(workout)
    }

    // ---- 끝내기를 잊은 운동(#255) ----

    /** 고른 끝낸 시각. 이어지는 물음에 답하는 동안 바뀌지 않는다. 물음을 취소하면 버린다. */
    private var chosenEnd: Instant? = null

    /** 이 화면에서 이미 물은 멈춤. 닫기만 했으면 화면에 다시 들어올 때까지 저절로 묻지 않는다. */
    private var askedPause: WorkoutPause? = null
    private var shown = false

    /** 화면에 막 들어왔다. 저장된 운동으로 물을지 정할 때까지 남는다. 운동을 아직 읽지 못했으면 읽은 뒤에 정한다. */
    private var entering = false

    /** 끝내기 물음의 답을 받아 끝나거나 다음 물음이 뜰 때까지다. 그사이 [onTick]이 묻지 않는다. */
    private var answering = false

    /** 화면이 보인다. 앱을 내렸다가 돌아온 때도 부른다. 화면을 돌리면 [onScreenHidden] 없이 다시 부르며, 들어온 것이 아니다. */
    fun onScreenShown() {
        if (!shown) entering = true
        shown = true
        forgotten?.onWorkoutShown(workoutId)
        // 앞의 끝내기 물음이 남아 있으면 그것이 먼저 보이지 않게 바로 본다.
        onTick()
    }

    /** 끝내기를 잊은 운동의 알림을 눌러 이 화면을 열었다. 화면이 이미 떠 있었어도 들어온 것으로 본다. */
    fun onOpenedFromReminder() {
        entering = true
        askedPause = null
        onTick()
    }

    /** 화면이 가려졌다. 다시 들어오면 다시 묻는다. */
    fun onScreenHidden() {
        shown = false
        askedPause = null
        forgotten?.onWorkoutHidden(workoutId)
    }

    /**
     * 화면이 보이는 동안 1초마다 부른다. 20분이 지났으면 운동 시간을 묻는다. 시간을 고르지 않은 채 남아 있던 끝내기 물음은
     * 운동 시간 물음으로 바꾼다. 메모처럼 끝내기와 관계없는 대화상자나 숫자판이 열려 있으면 닫힌 뒤에 묻는다.
     * 화면에 막 들어왔으면([entering]) 그것을 닫고 바로 묻는다. 치던 숫자와 메모는 칠 때마다 저장해 두었다(NF-09).
     */
    fun onTick() {
        if (!shown || exited || answering) return
        val dialog = local.value.dialog
        val workout = stored.value?.workout ?: return
        val entered = entering
        entering = false
        // 화면이 가려진 사이에 띄운 물음이 이제 보인다.
        if (dialog is WorkoutDialog.FinishTime) return markAsked(dialog.pause)
        // 고른 시각으로 이어지는 물음에 답하는 중이다.
        if (chosenEnd != null) return
        val busy = dialog != null || local.value.numberPad != null
        val canAsk = dialog?.isFinishQuestion == true || ((entered || !busy) && workout.pause() != askedPause)
        if (canAsk) askFinishTime(workout)
    }

    private fun askFinishTime(workout: Workout): Boolean {
        if (forgotten?.shouldAsk(workout) != true) return false
        val pause = workout.pause() ?: return false
        showDialog(WorkoutDialog.FinishTime(pause))
        markAsked(pause)
        return true
    }

    /** 물음이 화면에 보일 때만 물은 것으로 남긴다. 가려져 있으면 다시 보일 때 [onTick]이 남긴다. */
    private fun markAsked(pause: WorkoutPause) {
        if (!shown || askedPause == pause) return
        askedPause = pause
        forgotten?.onAsked(pause)
    }

    /** 운동 시간을 골랐다. [end]는 화면에 보인 시간의 끝이다. 남은 물음을 이어 간다. */
    fun onFinishTimeChosen(end: Instant) {
        if (answering) return
        val workout = stored.value?.workout ?: return
        closeDialog()
        chosenEnd = end
        askBlocker(workout)
    }

    /** "계속 운동". 다음 세트를 완료하고 다시 20분이 지날 때까지 묻지 않는다. */
    fun onKeepGoing() {
        (local.value.dialog as? WorkoutDialog.FinishTime)?.let { forgotten?.onContinue(it.pause) }
        dismissDialog()
    }

    private fun askBlocker(workout: Workout) {
        when (val blocker = workout.finishBlocker()) {
            FinishBlocker.NoCompletedSets -> showDialog(WorkoutDialog.NoCompletedSets)
            is FinishBlocker.IncompleteSets -> showDialog(WorkoutDialog.IncompleteSets(blocker.count))
            null -> askRoutineChange()
        }
    }

    /**
     * 알림에서 운동 중 화면을 열었을 때(#171, 루틴과 달라진 운동의 "모든 세트 완료"). 운동을 읽은 뒤 [onFinishRequest]와 같이 묻는다.
     * 운동이 없거나 끝났으면 묻지 않는다. 운동 시간을 골라 이어지는 물음에 답하는 중이었으면 그 물음을 그대로 둔다(#255).
     */
    fun requestFinishWhenLoaded() {
        viewModelScope.launch {
            val loaded = stored.first { it != null }?.workout ?: return@launch
            val midway = chosenEnd != null && local.value.dialog?.isFinishQuestion == true
            if (loaded.isInProgress && !midway) onFinishRequest()
        }
    }

    /** 2번 물음에서 "끝내기". */
    fun onIncompleteConfirm() = askRoutineChange()

    private fun askRoutineChange() = answer { end ->
        if (finisher.routinePlan(workoutId) != null) showDialog(WorkoutDialog.RoutineChange) else finish(applyToRoutine = false, end)
    }

    /** 3번 물음의 답. [apply]가 참이면 "루틴에 반영"이다. */
    fun onRoutineChangeAnswer(apply: Boolean) = answer { end -> finish(applyToRoutine = apply, end) }

    /**
     * 끝내기 물음의 답을 받아 [next]로 이어 간다. 화면에서 끝나는 길은 모두 여기를 지난다.
     * 물음을 띄워 둔 사이 20분이 지났는데 시간을 고르지 않았으면 이어 가지 않고 운동 시간부터 묻는다(#255).
     */
    private fun answer(next: suspend (end: Instant?) -> Unit) {
        if (answering || exited) return
        answering = true
        closeDialog()
        val end = chosenEnd
        write {
            var handled = false
            try {
                // 앞선 쓰기(세트 완료 등)를 마친 저장된 운동으로 본다.
                val workout = workoutRepository.observeWorkout(workoutId).first()
                if (end != null || workout == null || !askFinishTime(workout)) next(end)
                handled = true
            } finally {
                answering = false
                // 끝내지 못하고 멈췄다. 고른 시각을 버려 다시 물을 수 있게 한다.
                if (!handled) chosenEnd = null
            }
        }
    }

    /**
     * 운동을 끝낸다. [applyToRoutine]이면 먼저 루틴에 반영한다(LOG-10).
     * 반영이 실패하면 끝내지 않고 "루틴에 반영하지 못했어요." 대화상자를 띄운다(#80). 반영은 한 트랜잭션이라(#72) 루틴은
     * 반영 전 그대로이고 운동도 진행 중인 채 저장돼 있어 기록을 잃지 않는다. "다시 시도"나 "이번만 끝내기"를 고른다.
     */
    private suspend fun finish(applyToRoutine: Boolean, end: Instant?) {
        // 끝낸 운동을 보고 "운동이 끝났다"로 홈에 먼저 가지 않게 막는다. 끝내지 못하면 푼다.
        exited = true
        val outcome = try {
            finisher.finish(workoutId, applyToRoutine, end)
        } catch (e: Exception) {
            exited = false
            throw e
        }
        if (outcome !is FinishOutcome.Done) {
            exited = false
            showDialog(WorkoutDialog.RoutineUpdateFailed)
            return
        }
        eventChannel.send(
            WorkoutEvent.Exit(
                if (outcome.result == FinishResult.FINISHED) WorkoutExit.Finished(workoutId) else WorkoutExit.Home,
            ),
        )
    }

    /**
     * 뒤로 가기(시스템 뒤로 가기와 상단 바의 뒤로 가기). 앞서 부른 쓰기를 마친 뒤 화면을 닫아 달라고 한다([closeRequest]).
     * 손대지 않은 운동([isUntouched])이면 묻지 않고 버린다(docs/DESIGN.md "한 번 눌러 시작"). 손댄 운동은 그대로 남아
     * 홈에서 이어서 한다(HOME-06, LOG-13).
     *
     * 앞선 쓰기를 기다리는 사이 이 화면 위에 다른 화면(종목 고르기)을 열었으면([onOpened]) 나가지 않는다.
     * 그러지 않으면 열린 화면 밑의 운동을 지워 고른 종목이 갈 곳을 잃는다(#236). 버리기 시작한 뒤에는 [isClosing]이 다른 화면을 열지
     * 못하게 한다.
     */
    fun onLeave() {
        val openedBefore = opened
        val screen = closeRequest.begin()
        write {
            if (opened != openedBefore) return@write
            // 지운 뒤 "운동이 없어졌다"로 홈에 한 번 더 가지 않게 먼저 막는다.
            val before = exited
            val closingBefore = isClosing
            exited = true
            isClosing = true
            var discarded = false
            try {
                discarded = workoutRepository.discardWorkoutIfUntouched(workoutId)
            } finally {
                // 버리지 않았으면 화면이 남아도 버튼이 먹게 되돌린다(#246).
                if (!discarded) {
                    exited = before
                    isClosing = closingBefore
                }
            }
            closeRequest.request(Unit, screen)
        }
    }

    /** 나가기([onLeave])를 마쳐 이 화면을 닫아 달라는 요청. 지금 그려진 화면이 받아 닫는다(#246). */
    val closeRequest = CloseRequest<Unit>()

    /** 손대지 않은 운동을 버리기 시작해 이 화면이 곧 닫힌다. 이때는 다른 화면을 열지 않는다. 루틴 편집과 같다(#244). */
    var isClosing = false
        private set

    /** 이 화면에서 다른 화면을 연 횟수. 나가기를 부른 뒤에 늘었으면 나가지 않은 것이다. 루틴 편집과 같다(#244). */
    private var opened = 0

    /** 이 화면에서 다른 화면을 위에 열었다. 앞서 부른 [onLeave]가 아직 기다리고 있으면 취소한다. 그 화면이 바로 닫혀도 나가지 않는다(#238). */
    fun onOpened() {
        opened++
        closeRequest.clear()
    }

    fun onDiscardRequest() = showDialog(WorkoutDialog.Discard)

    /** 운동을 버린다. 기록을 남기지 않는다. 확인을 받은 뒤에 부른다. */
    fun onDiscardConfirm() {
        dismissDialog()
        write {
            exited = true
            workoutRepository.discardWorkout(workoutId)
            eventChannel.send(WorkoutEvent.Exit(WorkoutExit.Home))
        }
    }

    // ---- 도움 ----

    private fun storedExercise(workoutExerciseId: Long) =
        stored.value?.workout?.exercises?.firstOrNull { it.id == workoutExerciseId }

    private fun fieldsOf(setId: Long, value: SetValue, type: RecordType): List<NumberPadField<SetFieldId>> =
        type.numberFieldKinds().map { kind -> NumberPadField(SetFieldId(setId, kind), kind, value.amountOf(kind)) }

    private fun valueOf(fields: List<NumberPadField<SetFieldId>>): SetValue =
        fields.fold(SetValue.EMPTY) { value, field ->
            when (field.kind) {
                NumberFieldKind.WEIGHT -> value.copy(weight = field.amount?.let { Weight(it) })
                NumberFieldKind.REPS -> value.copy(reps = field.amount)
                NumberFieldKind.DURATION -> value.copy(durationSeconds = field.amount)
            }
        }

    private data class Stored(val workout: Workout, val previous: Map<Long, List<SetValue>>, val records: Set<Long>)

    private data class LocalState(
        val numberPad: NumberPadSession<SetFieldId>? = null,
        val dialog: WorkoutDialog? = null,
        val expandedSetId: Long? = null,
        val followNextSet: Boolean = true,
    )

    private companion object {
        const val TAG = "WorkoutViewModel"
    }

    private data class DeletedSet(
        val workoutExerciseId: Long,
        val position: Int,
        val value: SetValue,
        val completedAt: Instant?,
    )
}
