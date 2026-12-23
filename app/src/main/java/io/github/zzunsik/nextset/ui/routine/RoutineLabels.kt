package io.github.zzunsik.nextset.ui.routine

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.RoutineExercise
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.ui.component.NumberEntry
import io.github.zzunsik.nextset.ui.component.NumberFieldKind

/**
 * 루틴 편집의 종목 행 보조 줄(docs/DESIGN.md `ExerciseRow`의 루틴 편집 상태). "3세트 · 60kg × 10회".
 * 목표가 비어 있으면 "3세트"만 적는다. 종목에 휴식 시간을 직접 정했으면 "· 휴식 1:30"을 붙인다.
 * 설정의 기본값을 따르면 적지 않는다(#170).
 */
@Composable
fun RoutineExercise.summaryText(): String {
    val sets = stringResource(R.string.routine_set_count, setCount)
    val target = target.summaryText(exercise.recordType)
    val withTarget = if (target == null) sets else stringResource(R.string.routine_row_detail, sets, target)
    val rest = exercise.restSeconds ?: return withTarget
    val restText = stringResource(R.string.rest_time_button, NumberEntry.displayTextOf(NumberFieldKind.DURATION, rest))
    return stringResource(R.string.routine_row_detail, withTarget, restText)
}

/** 목표를 "60kg × 10회", "10회", "1:00"처럼 적는다. 적을 값이 없으면 null. 횟수는 한 값이다([Target.reps], #153). */
@Composable
fun Target.summaryText(recordType: RecordType): String? {
    val weight = weight?.let { stringResource(R.string.routine_target_weight, it.toKgText()) }
    val reps = reps?.let { stringResource(R.string.routine_target_reps, it) }
    return when (recordType) {
        RecordType.WEIGHT_REPS -> when {
            weight != null && reps != null -> stringResource(R.string.routine_target_weight_reps, weight, reps)
            else -> weight ?: reps
        }
        RecordType.REPS -> reps
        RecordType.DURATION -> durationSeconds?.let { NumberEntry.displayTextOf(NumberFieldKind.DURATION, it) }
    }
}
