package io.github.zzunsik.nextset.ui.history

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.rule.ExerciseVolume
import io.github.zzunsik.nextset.domain.rule.PreviousRecordValue
import io.github.zzunsik.nextset.domain.rule.WorkoutStats
import io.github.zzunsik.nextset.domain.rule.exerciseVolumes
import io.github.zzunsik.nextset.domain.rule.hasCompletedSet
import io.github.zzunsik.nextset.domain.rule.previousBest
import io.github.zzunsik.nextset.domain.rule.previousOfSameRoutine
import io.github.zzunsik.nextset.domain.rule.previousRecordValue
import io.github.zzunsik.nextset.domain.rule.recentRoutineVolumes
import io.github.zzunsik.nextset.domain.rule.stats
import java.time.Instant

/** 세트 행 하나(docs/DESIGN.md `SetRow` 읽기 전용, 기록 수정). */
data class ReportSetUi(
    val id: Long,
    /** 0부터 센다. 화면에는 1부터 적는다. */
    val position: Int,
    val value: SetValue,
    /** 기록 수정에서만 완료하지 않은 세트(값이 빈 세트)가 보인다. */
    val completed: Boolean,
    /** 최고 기록을 세운 세트(HIST-03). */
    val isRecord: Boolean,
)

/** 종목 블록 하나. 세트는 적을 당시의 기록 방식([recordType])대로 보인다(docs/DESIGN.md "기록 상세·수정"). */
data class ReportExerciseUi(
    val id: Long,
    /** 종목 식별자. 종목 이름을 누르면 종목별 기록을 연다(HIST-12). */
    val exerciseId: String,
    val name: String,
    val recordType: RecordType,
    val note: String?,
    val sets: List<ReportSetUi>,
)

/**
 * 최고 기록 면의 기록 하나(HIST-07). 종목 블록마다 그 운동에서 세운 가장 좋은 기록이다.
 *
 * @property previous 이 운동보다 먼저 시작한 운동에서의 그 종목 최고 기록 가운데 적을 값("이전 62.5kg", "이전 5회").
 */
data class ReportRecordUi(
    val setId: Long,
    val exerciseName: String,
    val recordType: RecordType,
    val value: SetValue,
    val previous: PreviousRecordValue? = null,
)

/**
 * 운동 요약과 기록 상세가 함께 쓰는 내용(HIST-02, HIST-03). 두 화면은 같은 구성이다(#27).
 *
 * @property volumeDeltaGrams 같은 루틴의 바로 앞 기록과 견준 볼륨 차이. 견줄 기록이 없거나 둘 다 볼륨이 없으면 null이다.
 * @property recentVolumesGrams 같은 루틴의 이 운동까지 최근 다섯 건의 볼륨. 오래된 것부터다. 비어 있으면 타일을 숨긴다(HIST-08).
 * @property exerciseVolumes 종목별 볼륨. 볼륨이 0인 종목은 없다(HIST-08).
 */
data class WorkoutReportUi(
    val workoutId: Long,
    val routineName: String?,
    val startedAt: Instant,
    val finishedAt: Instant,
    val stats: WorkoutStats,
    val volumeDeltaGrams: Long?,
    val records: List<ReportRecordUi>,
    val exercises: List<ReportExerciseUi>,
    val note: String?,
    val recentVolumesGrams: List<Long> = emptyList(),
    val exerciseVolumes: List<ExerciseVolume> = emptyList(),
)

/**
 * [workouts](끝난 운동 전부)에서 [workoutId]의 요약을 만든다. 없으면 null이다.
 *
 * @param records 최고 기록을 세운 세트([io.github.zzunsik.nextset.domain.rule.recordSetIds]).
 * @param includeIncomplete 참이면 완료하지 않은 세트와 그런 세트만 있는 종목도 넣는다(기록 수정).
 *   거짓이면 완료한 세트만 보인다. 다만 완료한 세트가 하나도 없는 기록은 고른 종목을 모두, 세트는 값을 적은 것만 보인다(#252).
 *   숫자는 어느 쪽이든 완료한 세트만 센다.
 */
fun buildWorkoutReport(
    workoutId: Long,
    workouts: List<Workout>,
    records: Set<Long>,
    includeIncomplete: Boolean,
): WorkoutReportUi? {
    val workout = workouts.firstOrNull { it.id == workoutId } ?: return null
    val finishedAt = workout.finishedAt ?: return null
    val stats = workout.stats()
    val previous = workout.previousOfSameRoutine(workouts)?.stats()
    val unfinished = !workout.hasCompletedSet()
    val exercises = workout.exercises.sortedBy { it.position }.mapNotNull { exercise ->
        val sets = exercise.sets.sortedBy { it.position }
            .filter { includeIncomplete || it.isCompleted || (unfinished && it.value != SetValue.EMPTY) }
        if (sets.isEmpty() && !includeIncomplete && !unfinished) return@mapNotNull null
        ReportExerciseUi(
            id = exercise.id,
            exerciseId = exercise.exercise.id,
            name = exercise.exercise.nameKo,
            recordType = exercise.recordType,
            note = exercise.note,
            sets = sets.mapIndexed { index, set ->
                ReportSetUi(
                    id = set.id,
                    position = index,
                    value = set.value,
                    completed = set.isCompleted,
                    isRecord = set.isCompleted && set.id in records,
                )
            },
        )
    }
    return WorkoutReportUi(
        workoutId = workout.id,
        routineName = workout.routineName,
        startedAt = workout.startedAt,
        finishedAt = finishedAt,
        stats = stats,
        volumeDeltaGrams = previous
            ?.takeIf { it.volumeGrams > 0 || stats.volumeGrams > 0 }
            ?.let { stats.volumeGrams - it.volumeGrams },
        // 블록 안에서 표시는 앞의 최고를 넘을 때마다 붙으므로 마지막 표시가 그 운동의 가장 좋은 기록이다.
        records = workout.exercises.sortedBy { it.position }.mapNotNull { exercise ->
            val set = exercise.sets.sortedBy { it.position }.lastOrNull { it.isCompleted && it.id in records }
                ?: return@mapNotNull null
            val previous = workout.previousBest(exercise.exercise.id, exercise.recordType, workouts)
            ReportRecordUi(
                setId = set.id,
                exerciseName = exercise.exercise.nameKo,
                recordType = exercise.recordType,
                value = set.value,
                previous = previous?.let { previousRecordValue(exercise.recordType, set.value, it) },
            )
        },
        exercises = exercises,
        note = workout.note,
        recentVolumesGrams = workout.recentRoutineVolumes(workouts),
        exerciseVolumes = workout.exerciseVolumes(),
    )
}
