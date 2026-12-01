package io.github.zzunsik.nextset.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.zzunsik.nextset.domain.rule.MonthStats
import io.github.zzunsik.nextset.ui.component.RecordBadge
import io.github.zzunsik.nextset.ui.component.StatTile
import io.github.zzunsik.nextset.ui.component.StatTileKind
import io.github.zzunsik.nextset.ui.component.groupedRowShape
import java.time.LocalDate
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.component.PrimaryButton
import io.github.zzunsik.nextset.ui.settings.dateText
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.workoutDurationText

/** 기록 목록이 부르는 일. */
data class HistoryListActions(
    /** 상단 바의 뒤로 가기. 하단 내비게이션의 탭으로 열면 null이라 버튼이 없다. */
    val onBack: (() -> Unit)? = null,
    val onOpen: (workoutId: Long) -> Unit = {},
    /** "지난 운동 적기". 화면 밖에서 날짜 고르기 창을 띄운다. */
    val onAddPast: () -> Unit = {},
    val onAddPastChoice: (routineId: Long?) -> Unit = {},
    val onDismissAddPast: () -> Unit = {},
    val onGoHome: () -> Unit = {},
)

const val HISTORY_LIST_TAG = "historyList"

/**
 * 기록 목록(docs/DESIGN.md "기록 목록", HIST-01, HIST-09). 머리(제목 "기록", "지난 운동 적기"), 이번 달 타일과 최고 기록 타일,
 * 달 머리, 달마다 묶음 카드 하나에 담은 기록 행. 최근 날짜가 위다. 색 면은 위의 타일 둘뿐이다.
 */
@Composable
fun HistoryListScreen(state: HistoryUiState, actions: HistoryListActions, modifier: Modifier = Modifier) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding(),
    ) {
        HistoryTopBar(actions)
        when {
            state.loading -> Unit
            state.months.isEmpty() -> EmptyHistory(actions.onGoHome)
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().testTag(HISTORY_LIST_TAG),
                contentPadding = PaddingValues(bottom = spacing.lg),
            ) {
                state.monthStats?.let { stats ->
                    item(key = "month-stats") { MonthTiles(stats) }
                }
                state.months.forEach { month ->
                    item(key = "month-${month.month}") {
                        Text(
                            text = stringResource(R.string.history_month, month.month.year, month.month.monthValue),
                            style = NextSetTheme.typography.caption,
                            color = colors.text2,
                            modifier = Modifier
                                .padding(start = spacing.lg, end = spacing.lg, top = spacing.lg, bottom = spacing.sm)
                                .semantics { heading() },
                        )
                    }
                    month.rows.forEachIndexed { index, row ->
                        item(key = "row-${row.id}") {
                            Column(
                                modifier = Modifier
                                    .padding(horizontal = spacing.lg)
                                    .clip(groupedRowShape(first = index == 0, last = index == month.rows.lastIndex))
                                    .background(colors.surface),
                            ) {
                                if (index > 0) HorizontalDivider(color = colors.line)
                                HistoryRow(row, state, onClick = { actions.onOpen(row.id) })
                            }
                        }
                    }
                }
            }
        }
    }
    state.addPast?.let { AddPastChooser(it, state, actions) }
}

/**
 * 이번 달 타일(진행)과 최고 기록 타일(기록). 누르는 요소가 아니다. 이번 달에 세운 최고 기록이 없으면 기록 타일을 숨기고
 * 이번 달 타일이 한 줄을 다 쓴다. 글자 크기 배율이 1.3 이상이면 한 열로 내려간다(`StatTile`).
 */
@Composable
private fun MonthTiles(stats: MonthStats) {
    val spacing = NextSetTheme.spacing
    val thisMonth: @Composable (Modifier) -> Unit = { modifier ->
        StatTile(
            label = stringResource(R.string.history_this_month),
            value = stats.count.toString(),
            unit = stringResource(R.string.history_count_unit),
            modifier = modifier.semantics(mergeDescendants = true) {},
            kind = StatTileKind.Progress,
            minHeight = TILE_MIN_HEIGHT,
        ) {
            stats.averageMinutes?.let { minutes ->
                Spacer(Modifier.weight(1f))
                Text(text = monthDetailText(stats.volumeGrams, minutes), style = NextSetTheme.typography.caption)
            }
        }
    }
    val records: @Composable (Modifier) -> Unit = { modifier ->
        StatTile(
            label = stringResource(R.string.report_records_title),
            value = stats.recordCount.toString(),
            unit = stringResource(R.string.history_record_count_unit),
            modifier = modifier.semantics(mergeDescendants = true) {},
            kind = StatTileKind.Record,
            minHeight = TILE_MIN_HEIGHT,
        )
    }
    val modifier = Modifier.padding(start = spacing.lg, end = spacing.lg, top = spacing.sm)
    when {
        stats.recordCount == 0 -> thisMonth(modifier)
        LocalDensity.current.fontScale >= ONE_COLUMN_FONT_SCALE -> Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            thisMonth(Modifier)
            records(Modifier)
        }
        else -> Row(
            modifier = modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            thisMonth(Modifier.weight(1f).fillMaxHeight())
            records(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** "34,120kg · 평균 49분". 볼륨이 0이면 "평균 49분"이다. */
@Composable
private fun monthDetailText(volumeGrams: Long, averageMinutes: Long): String {
    val average = workoutDurationText(averageMinutes)
    return if (volumeGrams > 0) {
        stringResource(R.string.history_month_detail, volumeText(volumeGrams), average)
    } else {
        stringResource(R.string.history_month_detail_no_volume, average)
    }
}

@Composable
private fun HistoryTopBar(actions: HistoryListActions) {
    val spacing = NextSetTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = NextSetTheme.sizes.minTouchTarget)
            .padding(start = if (actions.onBack == null) spacing.lg else spacing.xs, end = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        actions.onBack?.let { onBack ->
            IconButton(onClick = onBack, modifier = Modifier.size(NextSetTheme.sizes.minTouchTarget)) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.navigate_back),
                    tint = NextSetTheme.colors.text,
                )
            }
        }
        Text(
            text = stringResource(R.string.history_title),
            style = NextSetTheme.typography.title,
            color = NextSetTheme.colors.text,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        TextButton(
            onClick = actions.onAddPast,
            modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
            shape = NextSetTheme.radius.full,
        ) {
            Text(text = stringResource(R.string.history_add_past), style = NextSetTheme.typography.label)
        }
    }
}

@Composable
private fun HistoryRow(row: HistoryRowUi, state: HistoryUiState, onClick: () -> Unit) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = NextSetTheme.sizes.listRowMinHeight)
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        DateCell(row.date, showYear = row.date.year != state.today.year)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = row.routineName ?: stringResource(R.string.workout_empty_title),
                style = NextSetTheme.typography.bodyStrong,
                color = colors.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = rowDetailText(row), style = NextSetTheme.typography.caption, color = colors.text2)
            if (row.hasRecord) RecordBadge(modifier = Modifier.offset(x = -spacing.sm))
        }
    }
}

/** 날짜 칸. 일 "26"(`heading`)과 요일 "목"(`caption`). 낭독기에는 날짜 전체("11월 26일 (목)")를 읽힌다. */
@Composable
internal fun DateCell(date: LocalDate, showYear: Boolean) {
    val colors = NextSetTheme.colors
    val description = dateText(date, showYear = showYear)
    val weekday = stringArrayResource(R.array.weekdays_short)[date.dayOfWeek.value - 1]
    Column(
        modifier = Modifier
            .widthIn(min = DATE_CELL_SIZE)
            .heightIn(min = DATE_CELL_SIZE)
            .clip(NextSetTheme.radius.row)
            .background(colors.surface2)
            .padding(horizontal = NextSetTheme.spacing.sm, vertical = NextSetTheme.spacing.xs)
            .clearAndSetSemantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = date.dayOfMonth.toString(), style = NextSetTheme.typography.heading, color = colors.text)
        Text(text = weekday, style = NextSetTheme.typography.caption, color = colors.text2)
    }
}

/** "48분 · 15세트 · 4,250kg". 볼륨이 없는 기록은 볼륨을 뺀다. */
@Composable
private fun rowDetailText(row: HistoryRowUi): String {
    val duration = workoutDurationText(row.stats.minutes)
    return if (row.stats.volumeGrams > 0) {
        stringResource(R.string.history_row_detail, duration, row.stats.setCount, volumeText(row.stats.volumeGrams))
    } else {
        stringResource(R.string.history_row_detail_no_volume, duration, row.stats.setCount)
    }
}

/** 빈 상태. 지금 상태를 한 문장으로 적고 다음에 할 일을 버튼 하나로 준다(docs/DESIGN.md "문구"). */
@Composable
private fun EmptyHistory(onGoHome: () -> Unit) {
    val spacing = NextSetTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = stringResource(R.string.history_empty), style = NextSetTheme.typography.body, color = NextSetTheme.colors.text)
        PrimaryButton(text = stringResource(R.string.history_go_home), onClick = onGoHome)
    }
}

/** 지난 운동 적기: 날짜를 고른 뒤 루틴이나 "빈 기록"을 고른다(HIST-06). */
@Composable
private fun AddPastChooser(dialog: AddPastDialog, state: HistoryUiState, actions: HistoryListActions) {
    val colors = NextSetTheme.colors
    AlertDialog(
        onDismissRequest = actions.onDismissAddPast,
        containerColor = colors.surface,
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(
                        R.string.history_add_past_question,
                        dateText(dialog.date, showYear = dialog.date.year != state.today.year),
                    ),
                    style = NextSetTheme.typography.body,
                    color = colors.text,
                    modifier = Modifier.padding(bottom = NextSetTheme.spacing.sm),
                )
                dialog.routines.forEach { routine ->
                    ChoiceButton(routine.name) { actions.onAddPastChoice(routine.id) }
                }
                ChoiceButton(stringResource(R.string.history_add_past_blank)) { actions.onAddPastChoice(null) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = actions.onDismissAddPast,
                modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
                shape = NextSetTheme.radius.full,
            ) {
                Text(text = stringResource(R.string.action_cancel), style = NextSetTheme.typography.label)
            }
        },
    )
}

@Composable
private fun ChoiceButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = NextSetTheme.sizes.buttonHeight),
        shape = NextSetTheme.radius.full,
    ) {
        Text(
            text = text,
            style = NextSetTheme.typography.body,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 기록 목록의 숫자 타일 최소 높이(docs/DESIGN.md `StatTile`: 요약과 기록 목록은 136dp). */
private val TILE_MIN_HEIGHT = 136.dp

/** 2열 타일이 한 열로 내려가는 글자 크기 배율(docs/DESIGN.md "블록으로 바꾸며 새로 정한 것"). */
private const val ONE_COLUMN_FONT_SCALE = 1.3f

/** 날짜 칸의 최소 크기. 글자가 커지면 늘어난다. */
private val DATE_CELL_SIZE = 52.dp
