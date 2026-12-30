package io.github.zzunsik.nextset.ui.workout

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Settings
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.rest.WorkoutPause
import io.github.zzunsik.nextset.domain.rule.nextSet
import io.github.zzunsik.nextset.domain.rule.restSecondsFor
import io.github.zzunsik.nextset.domain.rule.suggestedValue
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.component.NumberPadSession
import io.github.zzunsik.nextset.ui.component.numberFieldKinds
import java.time.Instant

/** 숫자판이 편집하는 칸. 세트와 칸 종류로 알아본다. */
data class SetFieldId(val setId: Long, val kind: NumberFieldKind)

/** 세트 행 하나(docs/DESIGN.md `SetRow`). */
data class SetRowUi(
    val id: Long,
    /** 0부터 센다. 화면에는 1부터 적는다. */
    val position: Int,
    val value: SetValue,
    val completed: Boolean,
    /** 직전 기록의 같은 순번 세트. 미리 채우기(LOG-03)의 바탕이고 화면에는 따로 적지 않는다(#169). 없으면 null이다. */
    val previous: SetValue?,
    /** 미리 채운 값이 그대로 든 칸. 직접 고친 칸과 구분해 보여 준다(LOG-03). */
    val suggested: Set<NumberFieldKind>,
    /** 이번 운동에서 최고 기록을 넘은 세트(LOG-14). 요약(HIST-03)과 같은 규칙으로 저장된 기록에서 계산한다(#76). */
    val isRecord: Boolean,
    /** 다음 세트(LOG-06)인가. */
    val isNext: Boolean,
)

/** 종목 블록 하나(docs/DESIGN.md `ExerciseHeader`와 세트 행들). */
data class ExerciseBlockUi(
    val id: Long,
    val exerciseId: String,
    val name: String,
    val recordType: RecordType,
    val note: String?,
    val target: Target,
    val sets: List<SetRowUi>,
    /** 이 종목에 따로 정한 휴식 시간. null이면 설정의 기본값을 쓴다(REST-03). */
    val restSeconds: Int? = null,
) {
    val allDone: Boolean get() = sets.isNotEmpty() && sets.all { it.completed }

    /** 이 종목에 적용할 휴식 시간(REST-03). */
    fun restSecondsOr(defaultRestSeconds: Int): Int = restSecondsFor(restSeconds, defaultRestSeconds)
}

/** 실제 다음 세트. 펼친 세트의 기본 선택과 휴식 바가 쓰며 값은 세트 행에 든 값과 같다. */
data class NextSetUi(
    val workoutExerciseId: Long,
    val setId: Long,
    val exerciseName: String,
    val recordType: RecordType,
    /** 1부터 센다. */
    val setNumber: Int,
    val setCount: Int,
    val value: SetValue,
)

/** 화면에 띄운 대화상자. */
sealed interface WorkoutDialog {
    /** 끝내기의 순서에서 묻는 것이다. 답하는 사이 20분이 지나면 운동 시간 물음으로 바뀐다(#255). */
    val isFinishQuestion: Boolean
        get() = this is NoCompletedSets || this is IncompleteSets || this is RoutineChange || this is RoutineUpdateFailed

    /** 끝내기 1: 완료한 세트가 없다. "계속 운동", "버리기". */
    data object NoCompletedSets : WorkoutDialog

    /** 끝내기 2: 완료하지 않은 세트가 [count]개 있다. "계속 운동", "끝내기". */
    data class IncompleteSets(val count: Int) : WorkoutDialog

    /** 끝내기 3: 종목 구성이나 세트 수가 루틴과 다르다(LOG-10). "이번만", "루틴에 반영". */
    data object RoutineChange : WorkoutDialog

    /**
     * 끝내기 3에서 "루틴에 반영"했는데 반영이 실패했다(#80). 운동은 끝내지 않고 진행 중인 채 남는다.
     * "이번만 끝내기"(반영하지 않고 끝낸다), "다시 시도".
     */
    data object RoutineUpdateFailed : WorkoutDialog

    /** 마지막 세트를 완료하고 20분이 지났다(LOG-23, #255). "마지막 세트까지", "지금까지", "계속 운동". */
    data class FinishTime(val pause: WorkoutPause) : WorkoutDialog

    /** 운동 버리기 확인. */
    data object Discard : WorkoutDialog

    data class RemoveExercise(val workoutExerciseId: Long, val name: String) : WorkoutDialog

    data class ExerciseNote(val workoutExerciseId: Long, val name: String, val note: String) : WorkoutDialog

    data class WorkoutNote(val note: String) : WorkoutDialog

    /** 종목 순서 바꾸기. 종목 이름만 나열한다(docs/DESIGN.md "운동 중"). */
    data object Reorder : WorkoutDialog

    /**
     * 종목의 휴식 시간 고르기(REST-03, docs/DESIGN.md `ExerciseHeader`). [restSeconds]가 null이면 기본값을 따른다.
     * 값은 종목에 하나라 다른 루틴과 다음 운동에도 같다.
     */
    data class RestTime(val exerciseId: String, val name: String, val restSeconds: Int?) : WorkoutDialog
}

/** 세고 있는 세트 타이머. [endsAt]은 [SetTimer.now]와 같은 시계의 끝나는 시각이다. */
data class SetTimerUi(val setId: Long, val endsAt: Long, val totalMillis: Long)

data class WorkoutUiState(
    val loading: Boolean = true,
    /** 시작할 때의 루틴 이름. 빈 운동이면 null이다. */
    val routineName: String? = null,
    val startedAt: Instant = Instant.EPOCH,
    /** 운동 시간이 흐르기 시작했다. 거짓이면 시간은 0:00이고 "운동 시작" 버튼을 보인다(LOG-16, #213). */
    val started: Boolean = true,
    val note: String? = null,
    val exercises: List<ExerciseBlockUi> = emptyList(),
    val nextSet: NextSetUi? = null,
    val numberPad: NumberPadSession<SetFieldId>? = null,
    val dialog: WorkoutDialog? = null,
    /** 설정의 기본 휴식 시간(SET-01). 휴식 시간을 정하지 않은 종목이 쓴다. */
    val defaultRestSeconds: Int = Settings.DEFAULT_REST_SECONDS,
    /** 사용자가 펼친 세트. 기본 상태에서는 다음 세트를 따른다. 화면 안에서만 유지한다(LOG-17). */
    val expandedSetId: Long? = null,
    val followNextSet: Boolean = true,
    /** 이 운동에서 세고 있는 세트 타이머(LOG-18). 없으면 null이다. */
    val setTimer: SetTimerUi? = null,
) {
    /** 운동 시간을 셀 때의 지금. 시작 전이면 [startedAt]이라 시간이 0:00에 멈춰 있다(#213). */
    fun clockNow(now: Instant): Instant = if (started) now else startedAt

    /** 모든 세트를 끝냈다. 다음 세트 자리에 운동 끝내기를 내세운다. */
    val allDone: Boolean get() = exercises.isNotEmpty() && nextSet == null && exercises.any { it.sets.isNotEmpty() }

    val expandedSet: Pair<ExerciseBlockUi, SetRowUi>?
        get() = (numberPad?.focused?.id?.setId ?: if (followNextSet) nextSet?.setId else expandedSetId)?.let(::findSet)

    fun findSet(setId: Long): Pair<ExerciseBlockUi, SetRowUi>? {
        exercises.forEach { block -> block.sets.firstOrNull { it.id == setId }?.let { return block to it } }
        return null
    }
}

/** 칸 종류가 세트 값에서 가리키는 양(그램, 회, 초). */
fun SetValue.amountOf(kind: NumberFieldKind): Int? = when (kind) {
    NumberFieldKind.WEIGHT -> weight?.grams
    NumberFieldKind.REPS -> reps
    NumberFieldKind.DURATION -> durationSeconds
}

/**
 * 저장된 운동에서 화면 상태를 만든다. 숫자판 편집 값은 행과 펼친 세트, 다음 세트 정보가 함께 쓴다.
 *
 * @param previousSets 운동 기록 종목마다 직전 기록(LOG-03).
 */
fun buildWorkoutUiState(
    workout: Workout,
    previousSets: Map<Long, List<SetValue>>,
    numberPad: NumberPadSession<SetFieldId>?,
    records: Set<Long>,
    dialog: WorkoutDialog?,
): WorkoutUiState {
    val editing = numberPad?.fields?.associate { it.id to it.amount }.orEmpty()
    val editingSetId = numberPad?.focused?.id?.setId
    fun valueOf(setId: Long, stored: SetValue): SetValue {
        if (setId != editingSetId) return stored
        return editing.entries.fold(stored) { value, (id, amount) ->
            when (id.kind) {
                NumberFieldKind.WEIGHT -> value.copy(weight = amount?.let { Weight(it) })
                NumberFieldKind.REPS -> value.copy(reps = amount)
                NumberFieldKind.DURATION -> value.copy(durationSeconds = amount)
            }
        }
    }

    val next = workout.nextSet()
    val blocks = workout.exercises.sortedBy { it.position }.map { exercise ->
        val previous = previousSets[exercise.id].orEmpty()
        val sets = exercise.sets.sortedBy { it.position }
        val kinds = exercise.recordType.numberFieldKinds()
        ExerciseBlockUi(
            id = exercise.id,
            exerciseId = exercise.exercise.id,
            name = exercise.exercise.nameKo,
            recordType = exercise.recordType,
            note = exercise.note,
            target = exercise.target,
            restSeconds = exercise.exercise.restSeconds,
            sets = sets.mapIndexed { index, set ->
                val value = valueOf(set.id, set.value)
                val suggestion = suggestedValue(
                    type = exercise.recordType,
                    previous = previous.getOrNull(index),
                    target = exercise.target,
                    above = sets.getOrNull(index - 1)?.let { valueOf(it.id, it.value) },
                )
                SetRowUi(
                    id = set.id,
                    position = index,
                    value = value,
                    completed = set.isCompleted,
                    previous = previous.getOrNull(index),
                    suggested = kinds.filter { kind ->
                        value.amountOf(kind) != null && value.amountOf(kind) == suggestion.amountOf(kind)
                    }.toSet(),
                    isRecord = set.isCompleted && set.id in records,
                    isNext = set.id == next?.set?.id,
                )
            },
        )
    }
    val nextUi = next?.let { ref ->
        val block = blocks.first { it.id == ref.exercise.id }
        val row = block.sets.first { it.id == ref.set.id }
        NextSetUi(
            workoutExerciseId = block.id,
            setId = row.id,
            exerciseName = block.name,
            recordType = block.recordType,
            setNumber = row.position + 1,
            setCount = block.sets.size,
            value = row.value,
        )
    }
    // 편집하던 세트가 지워졌으면 숫자판을 닫는다.
    val pad = numberPad?.takeIf { session -> blocks.any { block -> block.sets.any { it.id == session.focused.id.setId } } }
    return WorkoutUiState(
        loading = false,
        routineName = workout.routineName,
        startedAt = workout.startedAt,
        started = workout.isStarted,
        note = workout.note,
        exercises = blocks,
        nextSet = nextUi,
        numberPad = pad,
        dialog = dialog,
    )
}
