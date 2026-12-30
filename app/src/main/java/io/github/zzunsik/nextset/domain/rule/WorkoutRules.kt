package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.RoutineDetail
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.model.WorkoutExercise
import io.github.zzunsik.nextset.domain.model.WorkoutSet

/** 다음 세트(LOG-06)의 자리(docs/architecture.md "진행 중인 운동의 저장"). */
data class NextSetRef(val exercise: WorkoutExercise, val set: WorkoutSet)

/**
 * 다음 세트(LOG-06, #171 F). "보통은 순서대로 다음으로 넘어가되, 남아 있는 세트가 있으면 그 세트로 넘어간다."
 *
 * - 기준 세트는 가장 나중에 완료한 세트다(완료 시각이 같으면 순서상 뒤의 세트). 세트를 완료하면 그 세트로 휴식이 시작되므로
 *   휴식을 시작한 세트([io.github.zzunsik.nextset.domain.rest.RestTimerState.setId])와 같다. 저장된 값으로 정하므로 휴식이
 *   끝난 뒤에도, 앱을 다시 열어도 알림과 화면이 같은 세트를 가리킨다.
 * - 기준 세트 뒤에서 순서대로(종목 순서 → 세트 순서) 완료하지 않은 첫 세트를 고른다. 뒤에 없으면 앞으로 돌아가 남겨 둔 세트를 고른다.
 * - 완료한 세트가 없으면(운동 시작 직후) 위에서부터 고른다. 남은 세트가 없으면 null이다.
 */
fun Workout.nextSet(): NextSetRef? {
    val ordered = exercises.sortedBy { it.position }.flatMap { exercise ->
        exercise.sets.sortedBy { it.position }.map { NextSetRef(exercise, it) }
    }
    val reference = ordered.indices
        .filter { ordered[it].set.isCompleted }
        .maxWithOrNull(compareBy<Int> { ordered[it].set.completedAt }.thenBy { it })
        ?: -1
    return ordered.drop(reference + 1).firstOrNull { !it.set.isCompleted }
        ?: ordered.take(reference + 1).firstOrNull { !it.set.isCompleted }
}

/**
 * 손대지 않은 운동인지(docs/DESIGN.md "한 번 눌러 시작"). 손대지 않은 진행 중인 운동은 운동 중 화면을 뒤로 가기로
 * 나갈 때 묻지 않고 버리고, 홈은 다른 운동을 시작할 때 묻지 않고 버린다.
 *
 * 손댄 것으로 보는 것은 아래 가운데 하나라도 있을 때다.
 * - 완료한 세트가 있다.
 * - 저장소가 고친 것을 적어 두었다([Workout.isEdited]): 세트 값을 미리 채운 값에서 바꿈, 세트를 완료함(뒤에 풀어도),
 *   세트나 종목을 더하고 빼고 순서를 바꿈, 운동 메모나 종목 메모를 적음.
 * - 운동 메모나 종목 메모가 있다.
 * - 운동 시간이 흐르기 시작했다([Workout.isStarted], #213). 운동 시작 버튼만 누르고 나가도 버리지 않는다.
 *
 * 끝난 운동은 손대지 않았다고 보지 않는다. 모두 저장된 값으로 정하므로 앱이 꺼졌다 켜져도 판단이 같다(LOG-13).
 */
fun Workout.isUntouched(): Boolean =
    isInProgress && !isStarted && hasNoInput()

/**
 * "지난 운동 적기"로 막 만든 뒤 아무것도 넣지 않은 기록이다(#236). 고친 것([Workout.isEdited], 날짜와 시간도 든다), 완료한 세트, 메모가
 * 하나라도 있으면 빈 기록이 아니다. 진행 중인 운동은 빈 기록으로 보지 않는다.
 */
fun Workout.isBlankRecord(): Boolean = !isInProgress && hasNoInput()

private fun Workout.hasNoInput(): Boolean =
    !isEdited && note == null && !hasCompletedSet() && exercises.all { it.note == null }

/** 완료한 세트가 하나라도 있다. 하나도 없는 기록은 고른 종목과 적다 만 세트를 정리하지 않고 그대로 보인다(#252). */
fun Workout.hasCompletedSet(): Boolean = exercises.any { exercise -> exercise.sets.any { it.isCompleted } }

/**
 * 세트 행에 제안하는 값. 미리 채우기(LOG-03, [prefillValue])가 비워 둔 칸은 바로 위 행([above])의 값으로 채운다
 * (docs/DESIGN.md `SetRow`: "새 행의 값은 바로 위 행의 값이다"). 직전 기록과 목표가 위 행보다 먼저다.
 */
fun suggestedValue(type: RecordType, previous: SetValue?, target: Target, above: SetValue?): SetValue {
    val base = prefillValue(type, previous, target)
    val fallback = above?.fitTo(type) ?: return base
    return SetValue(
        weight = base.weight ?: fallback.weight,
        reps = base.reps ?: fallback.reps,
        durationSeconds = base.durationSeconds ?: fallback.durationSeconds,
    ).fitTo(type)
}

/** 기록 방식이 쓰는 칸이 모두 채워졌는지. 빈 칸이 있으면 체크해도 완료하지 않는다(docs/DESIGN.md `SetRow` "값 없음"). */
fun SetValue.isFilled(type: RecordType): Boolean = when (type) {
    RecordType.WEIGHT_REPS -> weight != null && reps != null
    RecordType.REPS -> reps != null
    RecordType.DURATION -> durationSeconds != null
}

/**
 * 운동을 끝낼 때 루틴에 반영할 내용(LOG-10). 운동의 종목 순서와 세트 수를 루틴에 옮긴다.
 *
 * @property keep 루틴에 남는 루틴 종목과 새 세트 수.
 * @property targets 남는 루틴 종목의 지금 목표. 반영할 때 목표는 그대로 둔다.
 * @property add 루틴에 더할 종목(종목 식별자, 세트 수). 목표는 비워 둔다(RTN-04).
 * @property remove 루틴에서 뺄 루틴 종목.
 * @property order 반영한 뒤의 순서. 남는 루틴 종목은 [Slot.Existing], 더할 종목은 [Slot.New]([add]의 순번)다.
 */
data class RoutineUpdatePlan(
    val routineId: Long,
    val keep: Map<Long, Int>,
    val targets: Map<Long, Target>,
    val add: List<Pair<String, Int>>,
    val remove: List<Long>,
    val order: List<Slot>,
) {
    sealed interface Slot {
        data class Existing(val routineExerciseId: Long) : Slot

        data class New(val addIndex: Int) : Slot
    }
}

/**
 * 운동이 루틴과 달라졌는지 보고 반영할 내용을 만든다. 같으면 null이다(묻지 않는다).
 *
 * - 견주는 것은 종목 구성(어떤 종목이 어떤 순서로 있는가)과 종목마다의 세트 수다. 세트 수는 완료하지 않은 세트도 센다.
 *   완료하지 않은 세트는 끝낼 때 지워지지만 사용자가 더하고 지운 계획이 루틴과 견줄 대상이라서다(제안).
 * - 같은 종목이 여러 번 있으면 앞에서부터 짝을 짓는다.
 * - 빈 운동(루틴 없음)과 지워진 루틴은 이 함수까지 오지 않는다. 부르는 쪽이 [routine]을 구하지 못하면 묻지 않는다.
 */
fun planRoutineUpdate(workout: Workout, routine: RoutineDetail): RoutineUpdatePlan? {
    val routineItems = routine.exercises.sortedBy { it.position }
    val workoutItems = workout.exercises.sortedBy { it.position }
    val unmatched = routineItems.toMutableList()
    val keep = linkedMapOf<Long, Int>()
    val add = mutableListOf<Pair<String, Int>>()
    val order = mutableListOf<RoutineUpdatePlan.Slot>()
    workoutItems.forEach { item ->
        val match = unmatched.firstOrNull { it.exercise.id == item.exercise.id }
        if (match != null) {
            unmatched.remove(match)
            keep[match.id] = item.sets.size
            order += RoutineUpdatePlan.Slot.Existing(match.id)
        } else {
            order += RoutineUpdatePlan.Slot.New(add.size)
            add += item.exercise.id to item.sets.size
        }
    }
    val sameLayout = add.isEmpty() && unmatched.isEmpty() &&
        order.map { (it as RoutineUpdatePlan.Slot.Existing).routineExerciseId } == routineItems.map { it.id } &&
        routineItems.all { keep[it.id] == it.setCount }
    if (sameLayout) return null
    return RoutineUpdatePlan(
        routineId = routine.routine.id,
        keep = keep,
        targets = routineItems.filter { it.id in keep }.associate { it.id to it.target },
        add = add,
        remove = unmatched.map { it.id },
        order = order,
    )
}
