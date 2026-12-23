package io.github.zzunsik.nextset.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.rule.ExerciseHistorySet
import io.github.zzunsik.nextset.ui.component.RecordBadge
import io.github.zzunsik.nextset.ui.component.ScreenTopBar
import io.github.zzunsik.nextset.ui.component.TrendChart
import io.github.zzunsik.nextset.ui.component.groupedRowShape
import io.github.zzunsik.nextset.ui.exercise.detailText
import io.github.zzunsik.nextset.ui.exercise.label
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.durationText
import java.time.LocalDate
import kotlin.math.abs

/** 종목별 기록 목록의 태그. 테스트가 스크롤에 쓴다. */
const val EXERCISE_HISTORY_LIST_TAG = "exercise-history-list"

/** 세트 줄이 두 줄을 넘지 않도록 한 줄에 보이는 세트 수의 상한. 넘으면 "· 외 n세트"로 줄인다. */
private const val MAX_SETS_SHOWN = 8

/**
 * 종목별 기록(docs/DESIGN.md "종목별 기록", HIST-10~HIST-13). 상단 바, 보조 줄, 최고 기록 면, 추이 그래프, 기록 목록.
 * 직접 추가한 종목이면 상단 바에 "수정"([onEdit])이 있다. 기록 행을 누르면 그 운동의 기록 상세([onOpenWorkout])로 간다.
 */
@Composable
fun ExerciseHistoryScreen(
    state: ExerciseHistoryUiState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenWorkout: (workoutId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    val exercise = state.exercise
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.bg,
        topBar = {
            ScreenTopBar(title = exercise?.nameKo.orEmpty(), onBack = onBack) {
                if (exercise != null && !exercise.isBuiltin) {
                    TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight)) {
                        Text(text = stringResource(R.string.exercise_history_edit), style = NextSetTheme.typography.label)
                    }
                }
            }
        },
    ) { innerPadding ->
        if (state.loading || exercise == null) return@Scaffold
        LazyColumn(
            modifier = Modifier.padding(innerPadding).fillMaxSize().testTag(EXERCISE_HISTORY_LIST_TAG),
        ) {
            item(key = "detail") {
                Text(
                    text = stringResource(R.string.exercise_history_detail, exercise.detailText(), stringResource(exercise.recordType.label)),
                    style = NextSetTheme.typography.caption,
                    color = colors.text2,
                    modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs),
                )
            }
            if (state.rows.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.exercise_history_empty),
                        style = NextSetTheme.typography.body,
                        color = colors.text2,
                        modifier = Modifier.padding(spacing.lg),
                    )
                }
                return@LazyColumn
            }
            state.record?.let { record ->
                item(key = "record") { RecordPanel(state.recordType, record, state.today) }
            }
            if (state.trend.isNotEmpty()) {
                item(key = "trend") {
                    ExerciseTrend(state, Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm))
                }
            }
            item(key = "rows-header") {
                Text(
                    text = stringResource(R.string.exercise_history_count, state.rows.size),
                    style = NextSetTheme.typography.heading,
                    color = colors.text,
                    modifier = Modifier
                        .padding(start = spacing.lg, end = spacing.lg, top = spacing.lg, bottom = spacing.sm)
                        .semantics { heading() },
                )
            }
            itemsIndexed(state.rows, key = { _, row -> "row-${row.workoutId}" }) { index, row ->
                Column(
                    Modifier
                        .padding(horizontal = spacing.lg)
                        .clip(groupedRowShape(index == 0, index == state.rows.lastIndex))
                        .background(colors.surface),
                ) {
                    ExerciseHistoryRow(row, state.today, onClick = { onOpenWorkout(row.workoutId) })
                    if (index < state.rows.lastIndex) HorizontalDivider(color = colors.line)
                }
            }
            item(key = "bottom") { Column(Modifier.padding(bottom = spacing.xl)) {} }
        }
    }
}

/** 최고 기록 면. `record` 바탕, 글자 `ink`, 모서리 `radius.hero`. 머리 "최고 기록"과 트로피, 값, "11월 20일 · 상체 A". */
@Composable
private fun RecordPanel(type: RecordType, record: ExerciseRecordUi, today: LocalDate) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    val style = NextSetTheme.typography.numeralHero
    Column(
        modifier = Modifier
            .padding(horizontal = spacing.lg, vertical = spacing.sm)
            .fillMaxWidth()
            .clip(NextSetTheme.radius.hero)
            .background(colors.record)
            .padding(spacing.lg)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Icon(painterResource(R.drawable.ic_trophy), contentDescription = null, tint = colors.ink, modifier = Modifier.size(16.dp))
            Text(text = stringResource(R.string.record_badge), style = NextSetTheme.typography.label, color = colors.ink)
        }
        Text(
            text = recordValueText(type, record.value, style),
            style = style,
            color = colors.ink,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = style.fontSize),
        )
        val date = monthDayText(record.date, showYear = record.date.year != today.year)
        val detail = record.routineName?.let { stringResource(R.string.exercise_history_record_detail, date, it) } ?: date
        Text(text = detail, style = NextSetTheme.typography.caption, color = colors.ink)
    }
}

@Composable
private fun ExerciseTrend(state: ExerciseHistoryUiState, modifier: Modifier) {
    val type = state.recordType
    val values = state.trend.map { it.value }
    val first = values.first()
    val last = values.last()
    val firstDate = state.trend.first().date
    val lastDate = state.trend.last().date
    val showYear = firstDate.year != state.today.year || lastDate.year != state.today.year
    val label = stringResource(
        when (type) {
            RecordType.WEIGHT_REPS -> R.string.exercise_trend_weight
            RecordType.REPS -> R.string.exercise_trend_reps
            RecordType.DURATION -> R.string.exercise_trend_duration
        },
    )
    val change = if (last == first) {
        stringResource(R.string.exercise_trend_same)
    } else {
        (if (last > first) "+" else "−") + trendValueText(type, abs(last - first))
    }
    TrendChart(
        values = values,
        label = label,
        change = change,
        maxText = trendValueText(type, values.max()),
        minText = trendValueText(type, values.min()),
        firstDate = monthDayText(firstDate, showYear),
        lastDate = monthDayText(lastDate, showYear),
        singleText = stringResource(R.string.exercise_trend_single),
        description = if (values.size == 1) {
            stringResource(R.string.exercise_trend_description_single, label, trendValueText(type, last))
        } else {
            stringResource(
                R.string.exercise_trend_description,
                values.size,
                label,
                trendValueText(type, first),
                trendValueText(type, last),
                trendValueText(type, values.max()),
            )
        },
        modifier = modifier,
    )
}

/** 그래프의 값. 무게는 "80kg", 횟수는 "15회", 시간은 "1:30". */
@Composable
private fun trendValueText(type: RecordType, value: Int): String = when (type) {
    RecordType.WEIGHT_REPS -> stringResource(R.string.report_volume_value, Weight(value).toKgText())
    RecordType.REPS -> stringResource(R.string.set_value_reps, value.toString())
    RecordType.DURATION -> durationText(value)
}

/** "11월 20일". [showYear]면 앞에 연도를 붙인다. */
@Composable
private fun monthDayText(date: LocalDate, showYear: Boolean): String = if (showYear) {
    stringResource(R.string.exercise_history_year_month_day, date.year, date.monthValue, date.dayOfMonth)
} else {
    stringResource(R.string.exercise_history_month_day, date.monthValue, date.dayOfMonth)
}

/** 기록 행. 날짜 칸, 루틴 이름, 세트 줄, 최고 기록 표시. 누르면 기록 상세로 간다. */
@Composable
private fun ExerciseHistoryRow(row: ExerciseHistoryRowUi, today: LocalDate, onClick: () -> Unit) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    val stacked = LocalDensity.current.fontScale >= 1.3f
    val body: @Composable (Modifier) -> Unit = { mod ->
        Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = row.routineName ?: stringResource(R.string.workout_empty_title),
                style = NextSetTheme.typography.bodyStrong,
                color = colors.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = setsText(row.sets), style = NextSetTheme.typography.caption, color = colors.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (row.hasRecord) RecordBadge(modifier = Modifier.offset(x = -spacing.sm))
        }
    }
    val rowModifier = Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .heightIn(min = NextSetTheme.sizes.listRowMinHeight)
        .padding(horizontal = spacing.lg, vertical = spacing.md)
    if (stacked) {
        Column(rowModifier, verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            DateCell(row.date, showYear = row.date.year != today.year)
            body(Modifier.fillMaxWidth())
        }
    } else {
        Row(rowModifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
            DateCell(row.date, showYear = row.date.year != today.year)
            body(Modifier.weight(1f))
        }
    }
}

/** "77.5×5 · 77.5×5 · 75×6". 세트가 많으면 앞의 것만 적고 "· 외 3세트"를 붙인다. */
@Composable
private fun setsText(sets: List<ExerciseHistorySet>): String {
    val shown = sets.take(MAX_SETS_SHOWN).map { compactSetText(it.recordType, it.value) }
    val joined = shown.joinToString(" · ")
    val rest = sets.size - shown.size
    return if (rest > 0) stringResource(R.string.exercise_history_sets_more, joined, rest) else joined
}

/** 좁은 자리의 세트 값. "77.5×5", "12회", "1:30". */
@Composable
private fun compactSetText(type: RecordType, value: SetValue): String = when (type) {
    RecordType.WEIGHT_REPS -> stringResource(R.string.exercise_history_set_weight_reps, value.weight?.toKgText().orEmpty(), value.reps?.toString().orEmpty())
    RecordType.REPS -> stringResource(R.string.set_value_reps, value.reps?.toString().orEmpty())
    RecordType.DURATION -> value.durationSeconds?.let(::durationText).orEmpty()
}
