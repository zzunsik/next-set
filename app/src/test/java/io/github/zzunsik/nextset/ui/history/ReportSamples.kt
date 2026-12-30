package io.github.zzunsik.nextset.ui.history

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.model.WorkoutExercise
import io.github.zzunsik.nextset.domain.rule.recordSetIds
import io.github.zzunsik.nextset.ui.workout.WorkoutSamples
import io.github.zzunsik.nextset.ui.workout.WorkoutSamples.SampleSet
import io.github.zzunsik.nextset.ui.workout.WorkoutSamples.done

/**
 * 운동 요약과 기록 상세의 블록 구성(#121) 견본. 최고 기록이 하나, 없는 경우와 볼륨이 없는 빈 운동이다.
 * 최고 기록이 여럿인 경우는 [HistorySamples.report]다. 루틴, 종목 이름과 값은 지어낸 것이다.
 */
object ReportSamples {
    private fun named(id: Long, key: String, name: String, sets: List<SampleSet>, type: RecordType = RecordType.WEIGHT_REPS) =
        WorkoutSamples.block(id, name, sets, type).copy(exercise = WorkoutSamples.exercise(key, name, type))

    private fun bench(id: Long, vararg sets: SampleSet) = named(id, "bench", "벤치 프레스", sets.toList())

    private fun squat(id: Long, vararg sets: SampleSet) = named(id, "squat", "스쿼트", sets.toList())

    private fun finished(id: Long, daysAgo: Long, minutes: Long, routineId: Long?, vararg blocks: WorkoutExercise): Workout {
        val start = WorkoutSamples.startedAt.minusSeconds(daysAgo * 24 * 3600)
        return Workout(
            id, routineId, routineId?.let { "하체와 가슴" }, start, start.plusSeconds(minutes * 60), null,
            blocks.mapIndexed { i, b -> b.copy(position = i) },
        )
    }

    private fun state(workouts: List<Workout>, id: Long, editing: Boolean = false) = ReportUiState(
        loading = false,
        report = buildWorkoutReport(id, workouts, recordSetIds(workouts), includeIncomplete = editing),
        editing = editing,
    )

    /** 벤치 프레스만 최고 기록이다(무게가 같고 횟수가 늘었다). 같은 루틴의 앞선 기록이 넷이다. */
    fun oneRecord(): ReportUiState {
        val earlier = listOf(
            finished(11, 21, 55, 1, bench(1, done(60.0, 6)), squat(2, done(90.0, 5), done(90.0, 5))),
            finished(12, 14, 50, 1, bench(3, done(60.0, 7)), squat(4, done(95.0, 5), done(95.0, 5))),
            finished(13, 10, 58, 1, bench(5, done(62.5, 5)), squat(6, done(100.0, 5), done(100.0, 4))),
            finished(14, 7, 49, 1, bench(7, done(62.5, 6)), squat(8, done(100.0, 5), done(100.0, 5))),
        )
        val now = finished(
            15, 0, 52, 1,
            bench(9, done(62.5, 8), done(62.5, 7)),
            squat(10, done(100.0, 5), done(100.0, 5), done(97.5, 5)),
        )
        return state(earlier + now, 15)
    }

    /** 최고 기록이 없고 지난번보다 볼륨이 줄었다. */
    fun noRecord(): ReportUiState {
        val before = finished(21, 7, 50, 1, bench(11, done(60.0, 10), done(60.0, 10)))
        val now = finished(22, 0, 41, 1, bench(12, done(57.5, 10), done(57.5, 9)))
        return state(listOf(now, before), 22)
    }

    /** 볼륨이 0인 빈 운동(횟수만, 시간 종목). 볼륨 타일과 종목별 볼륨, 최근 다섯 번을 숨긴다. */
    fun noVolume(): ReportUiState {
        val now = finished(
            31, 0, 20, null,
            named(13, "pull-up", "풀업", listOf(SampleSet(SetValue(reps = 10), true), SampleSet(SetValue(reps = 8), true)), RecordType.REPS),
            named(14, "plank", "플랭크", listOf(SampleSet(SetValue(durationSeconds = 60), true)), RecordType.DURATION),
        )
        return state(listOf(now), 31)
    }

    /** 완료한 세트가 없는 기록(#252). 풀업은 고르기만 했고 벤치 프레스는 무게만 적었다. */
    fun unfinished(): ReportUiState {
        val now = finished(
            41, 0, 60, null,
            named(15, "pull-up", "풀업", listOf(SampleSet(SetValue.EMPTY, false)), RecordType.REPS),
            bench(16, SampleSet(SetValue(weight = WorkoutSamples.kg(60.0)), false)),
        )
        return state(listOf(now.copy(note = "세트는 나중에 적기")), 41)
    }

    /** 종목 없이 메모만 적은 기록(#252). */
    fun onlyNote(): ReportUiState =
        state(listOf(finished(51, 0, 60, null).copy(note = "세트는 나중에 적기")), 51)
}
