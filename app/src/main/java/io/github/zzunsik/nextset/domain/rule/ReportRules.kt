package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.model.Workout

/**
 * 최고 기록 면의 "이전" 값에 적을 것(docs/DESIGN.md "운동 요약"). 무게와 횟수 종목은 무게가 같고 횟수가 늘었으면 횟수를,
 * 아니면 무게를 적는다("이전 5회", "이전 62.5kg").
 */
sealed interface PreviousRecordValue {
    data class Kg(val weight: Weight) : PreviousRecordValue
    data class Reps(val reps: Int) : PreviousRecordValue
    data class Duration(val seconds: Int) : PreviousRecordValue
}

/**
 * 이 운동보다 먼저 시작한 끝난 운동에서 같은 종목, 같은 기록 방식의 가장 좋은 값(HIST-04).
 * 최고 기록 표시([recordSetIds])와 같은 "먼저"를 쓴다. 시작 시각이 같은 운동은 넣지 않는다. 없으면 null이다.
 */
fun Workout.previousBest(exerciseId: String, type: RecordType, workouts: List<Workout>): SetValue? = bestOf(
    type,
    workouts
        .filter { it.id != id && it.finishedAt != null && it.startedAt < startedAt }
        .flatMap { workout ->
            workout.exercises
                .filter { it.exercise.id == exerciseId && it.recordType == type }
                .flatMap { exercise -> exercise.sets.filter { it.isCompleted }.map { it.value } }
        },
)

/** [current]가 넘은 이전 최고 기록 [previous]에서 화면에 적을 값. 적을 값이 없으면 null이다. */
fun previousRecordValue(type: RecordType, current: SetValue, previous: SetValue): PreviousRecordValue? = when (type) {
    RecordType.WEIGHT_REPS ->
        if (previous.weight == current.weight) {
            previous.reps?.let(PreviousRecordValue::Reps)
        } else {
            previous.weight?.let(PreviousRecordValue::Kg)
        }
    RecordType.REPS -> previous.reps?.let(PreviousRecordValue::Reps)
    RecordType.DURATION -> previous.durationSeconds?.let(PreviousRecordValue::Duration)
}

/**
 * 같은 루틴으로 끝낸 운동 가운데 이 운동까지의 최근 [limit]건의 볼륨(HIST-08). 오래된 것부터이고 마지막이 이 운동이다.
 * 이 운동보다 뒤에 시작한 운동은 넣지 않는다. 빈 운동(루틴 없음)이거나 같은 루틴의 앞선 기록이 없으면 빈 목록이다.
 */
fun Workout.recentRoutineVolumes(workouts: List<Workout>, limit: Int = RECENT_VOLUME_COUNT): List<Long> {
    val routine = routineId ?: return emptyList()
    val earlier = workouts
        .filter { it.id != id && it.routineId == routine && it.finishedAt != null && it.startedAt < startedAt }
        .sortedWith(compareBy<Workout> { it.startedAt }.thenBy { it.id })
    if (earlier.isEmpty()) return emptyList()
    return earlier.takeLast(limit - 1).map { it.stats().volumeGrams } + stats().volumeGrams
}

/** 종목 블록 하나의 볼륨(HIST-08). */
data class ExerciseVolume(val workoutExerciseId: Long, val name: String, val volumeGrams: Long)

/**
 * 종목 블록마다 무게와 횟수로 적은 완료 세트의 무게 × 횟수 합. 종목 순서대로이고 볼륨이 0인 종목은 뺀다.
 * 합은 [stats]의 볼륨과 같다.
 */
fun Workout.exerciseVolumes(): List<ExerciseVolume> = exercises.sortedBy { it.position }.mapNotNull { exercise ->
    if (exercise.recordType != RecordType.WEIGHT_REPS) return@mapNotNull null
    val grams = exercise.sets.filter { it.isCompleted }.sumOf { it.value.volumeGrams() }
    if (grams <= 0) null else ExerciseVolume(exercise.id, exercise.exercise.nameKo, grams)
}

/** 운동 요약의 "최근 5번 볼륨"이 보이는 건수. */
const val RECENT_VOLUME_COUNT = 5
