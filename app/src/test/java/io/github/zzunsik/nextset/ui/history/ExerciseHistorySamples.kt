package io.github.zzunsik.nextset.ui.history

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.rule.ExerciseHistorySet
import io.github.zzunsik.nextset.ui.exercise.TestExercises
import java.time.LocalDate

/** 종목별 기록 화면의 지어낸 상태. */
internal object ExerciseHistorySamples {
    val today: LocalDate = LocalDate.of(2026, 11, 26)

    private fun wr(kg: Double, reps: Int) = ExerciseHistorySet(RecordType.WEIGHT_REPS, SetValue(Weight((kg * 1000).toInt()), reps), isRecord = false)

    val bench = ExerciseHistoryUiState(
        loading = false,
        exercise = TestExercises.benchPress,
        recordType = RecordType.WEIGHT_REPS,
        record = ExerciseRecordUi(SetValue(Weight(80_000), 5), LocalDate.of(2026, 11, 20), "상체 A"),
        trend = listOf(70.0, 72.5, 72.5, 75.0, 77.5, 75.0, 80.0, 77.5).mapIndexed { i, kg ->
            TrendPointUi(LocalDate.of(2026, 10, 1).plusDays(i * 7L), (kg * 1000).toInt())
        },
        rows = listOf(
            ExerciseHistoryRowUi(3, LocalDate.of(2026, 11, 24), "상체 A", listOf(wr(77.5, 5), wr(77.5, 5), wr(75.0, 6)), hasRecord = false),
            ExerciseHistoryRowUi(2, LocalDate.of(2026, 11, 20), "상체 A", listOf(wr(80.0, 5).copy(isRecord = true), wr(75.0, 5), wr(75.0, 5)), hasRecord = true),
            ExerciseHistoryRowUi(1, LocalDate.of(2026, 11, 17), null, listOf(wr(75.0, 6), wr(75.0, 6), wr(75.0, 5), wr(70.0, 8), wr(70.0, 8), wr(70.0, 8), wr(65.0, 10), wr(65.0, 10), wr(60.0, 12), wr(60.0, 12)), hasRecord = false),
        ),
        today = today,
    )

    val customSingle = ExerciseHistoryUiState(
        loading = false,
        exercise = TestExercises.customSledPush,
        recordType = RecordType.DURATION,
        record = ExerciseRecordUi(SetValue(durationSeconds = 45), LocalDate.of(2026, 11, 24), null),
        trend = listOf(TrendPointUi(LocalDate.of(2026, 11, 24), 45)),
        rows = listOf(
            ExerciseHistoryRowUi(5, LocalDate.of(2026, 11, 24), null, listOf(ExerciseHistorySet(RecordType.DURATION, SetValue(durationSeconds = 45), false)), hasRecord = false),
        ),
        today = today,
    )

    val empty = ExerciseHistoryUiState(loading = false, exercise = TestExercises.plank, recordType = RecordType.DURATION, today = today)
}
