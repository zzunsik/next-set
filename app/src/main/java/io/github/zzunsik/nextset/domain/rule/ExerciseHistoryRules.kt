package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Workout
import java.time.Instant

/** 종목별 기록 화면이 그리는 점의 수(docs/DESIGN.md "추이 그래프"). */
const val EXERCISE_TREND_LIMIT = 20

/** 종목별 기록의 세트 하나. 적을 당시의 기록 방식([recordType])으로 읽는다. */
data class ExerciseHistorySet(val recordType: RecordType, val value: SetValue, val isRecord: Boolean)

/** 종목별 기록 목록의 한 줄. 운동 하나에서 그 종목의 완료한 세트다. 같은 종목이 두 번 있으면 이어 적는다. */
data class ExerciseHistoryEntry(
    val workoutId: Long,
    val startedAt: Instant,
    val routineName: String?,
    val sets: List<ExerciseHistorySet>,
) {
    /** 이 운동에서 최고 기록을 세웠다(HIST-03과 같은 표시). */
    val hasRecord: Boolean get() = sets.any { it.isRecord }
}

/** 그래프의 점 하나, 또는 최고 기록(HIST-10, HIST-11). [value]는 그 운동에서 그 종목의 가장 좋은 세트다. */
data class ExerciseBest(val workoutId: Long, val startedAt: Instant, val routineName: String?, val value: SetValue)

/**
 * 종목 하나의 기록(HIST-10~HIST-13).
 *
 * @property record 지금 기록 방식으로 적은 세트 가운데 최고 기록(HIST-04). 값이 같으면 먼저 세운 쪽이다.
 * @property trend 지금 기록 방식으로 적은 운동마다 가장 좋은 세트. 오래된 것부터 최근 [EXERCISE_TREND_LIMIT]건이다.
 * @property entries 그 종목을 한 끝난 운동. 최근 것부터다. 기록 방식이 달라도 넣는다.
 */
data class ExerciseHistory(
    val recordType: RecordType,
    val record: ExerciseBest?,
    val trend: List<ExerciseBest>,
    val entries: List<ExerciseHistoryEntry>,
)

/**
 * [workouts](끝난 운동 전부, 진행 중인 운동은 빼고 본다)에서 [exerciseId]의 기록을 모은다.
 * [recordType]은 종목의 지금 기록 방식이다. 그래프와 최고 기록은 이 방식으로 적은 세트만 본다(HIST-04).
 */
fun exerciseHistory(
    exerciseId: String,
    recordType: RecordType,
    workouts: List<Workout>,
    trendLimit: Int = EXERCISE_TREND_LIMIT,
): ExerciseHistory {
    val finished = workouts.filterNot { it.isInProgress }
    val recordIds = recordSetIds(finished)
    val entries = finished
        .sortedWith(compareByDescending<Workout> { it.startedAt }.thenByDescending { it.id })
        .mapNotNull { workout ->
            val sets = workout.exercises
                .filter { it.exercise.id == exerciseId }
                .sortedBy { it.position }
                .flatMap { block ->
                    block.sets.filter { it.isCompleted }.sortedBy { it.position }
                        .map { ExerciseHistorySet(block.recordType, it.value, it.id in recordIds) }
                }
            if (sets.isEmpty()) null else ExerciseHistoryEntry(workout.id, workout.startedAt, workout.routineName, sets)
        }
    val bests = entries.reversed().mapNotNull { entry ->
        bestOf(recordType, entry.sets.filter { it.recordType == recordType }.map { it.value })
            ?.takeIf { trendValue(recordType, it) != null }
            ?.let { ExerciseBest(entry.workoutId, entry.startedAt, entry.routineName, it) }
    }
    val record = bests.fold(null as ExerciseBest?) { best, next ->
        if (best == null || isBetter(recordType, next.value, best.value)) next else best
    }
    return ExerciseHistory(recordType, record, bests.takeLast(trendLimit), entries)
}

/** 그래프에 그릴 값(HIST-11). 무게와 횟수는 무게(그램), 횟수만은 횟수, 시간은 초다. 값이 없으면 null이다. */
fun trendValue(type: RecordType, value: SetValue): Int? = when (type) {
    RecordType.WEIGHT_REPS -> value.weight?.grams
    RecordType.REPS -> value.reps
    RecordType.DURATION -> value.durationSeconds
}
