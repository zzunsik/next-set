package io.github.zzunsik.nextset.ui.workout

import androidx.compose.foundation.BorderStroke
import io.github.zzunsik.nextset.domain.model.RecordType
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.rule.isFilled
import io.github.zzunsik.nextset.ui.component.*
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.flow.collectLatest

/** 접힌 행은 값과 체크만 둔다. 직전 기록과 편집은 펼친 세트가 맡는다. */
@Composable
internal fun CollapsedSetRow(block: ExerciseBlockUi, row: SetRowUi, actions: WorkoutActions, modifier: Modifier = Modifier) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    var menu by remember { mutableStateOf(false) }
    val delete = stringResource(R.string.set_delete)
    Box(modifier.padding(horizontal = spacing.lg, vertical = spacing.xs)) {
        Row(Modifier.fillMaxWidth().clip(NextSetTheme.radius.row).background(colors.surface)
            .combinedClickable(role = Role.Button, onClick = { actions.onSelectSet(row.id) }, onLongClick = { menu = true }, onLongClickLabel = delete)
            .semantics { customActions = listOf(CustomAccessibilityAction(delete) { actions.onDeleteSet(row.id); true }) }
            .testTag(setRowTag(row.id)).heightIn(min = NextSetTheme.sizes.setRowMinHeight)
            .padding(horizontal = spacing.md), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Text((row.position + 1).toString(), style = NextSetTheme.typography.bodyStrong, color = colors.text3)
            ValueSummary(block, row, Modifier.weight(1f))
            if (row.isRecord) RecordBadgeIcon()
            DoneCheckButton(row.completed, { actions.onCheck(row.id) },
                label = stringResource(R.string.set_done_label, block.name, row.position + 1), modifier = Modifier.testTag(checkTag(row.id)))
        }
        DropdownMenu(menu, { menu = false }) {
            WorkoutMenuItem(R.string.set_delete, true) { menu = false; actions.onDeleteSet(row.id) }
        }
    }
}

@Composable
private fun ValueSummary(block: ExerciseBlockUi, row: SetRowUi, modifier: Modifier) {
    val colors = NextSetTheme.colors
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        block.recordType.numberFieldKinds().forEachIndexed { index, kind ->
            val amount = row.value.amountOf(kind)
            val unit = unitFor(kind)
            if (amount == null) {
                val description = stringResource(R.string.number_field_description, fieldName(kind), stringResource(R.string.number_field_empty))
                Box(Modifier.width(64.dp).height(40.dp).border(1.5.dp, colors.text3, NextSetTheme.radius.row)
                    .semantics { contentDescription = description })
            } else {
                val foreground = if (row.completed || kind in row.suggested) colors.text2 else colors.text
                val text = buildAnnotatedString {
                    if (index > 0) withStyle(NextSetTheme.typography.caption.toSpanStyle()) { append("× ") }
                    withStyle(NextSetTheme.typography.numeralRow.toSpanStyle()) { append(NumberEntry.displayTextOf(kind, amount)) }
                    withStyle(NextSetTheme.typography.caption.toSpanStyle()) { append(unit) }
                }
                Text(text, color = foreground, maxLines = 1)
            }
        }
    }
}

/** 목록 안에서 한 세트만 펼친다. 진행 색은 실제 다음 세트에만 쓴다. */
@Composable
internal fun CurrentSetPanel(
    block: ExerciseBlockUi,
    row: SetRowUi,
    state: WorkoutUiState,
    actions: WorkoutActions,
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    val progress = row.isNext && !row.completed
    val foreground = if (progress) colors.onGo else colors.text
    val background = if (progress) colors.go else colors.surface
    val control = if (progress) colors.goMark else colors.surface2
    val controlInk = if (progress) colors.go else colors.text
    val number = row.position + 1
    val previous = row.previous?.let { shortSetText(block.recordType, it) }
    Column(modifier.padding(horizontal = spacing.lg, vertical = spacing.xs).fillMaxWidth()
        .clip(NextSetTheme.radius.card).background(background).padding(spacing.lg)
        .testTag(CURRENT_SET_TAG), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            val collapse = stringResource(R.string.workout_set_collapse, number)
            TextButton({ actions.onSelectSet(row.id) }, Modifier.heightIn(min = NextSetTheme.sizes.minTouchTarget)
                .semantics { contentDescription = collapse }, colors = ButtonDefaults.textButtonColors(contentColor = foreground), contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(R.string.workout_set_count, number), style = NextSetTheme.typography.heading)
            }
            if (row.isRecord) RecordBadgeIcon()
            if (previous != null) Text(stringResource(R.string.next_set_previous, previous), style = NextSetTheme.typography.caption,
                color = foreground, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
        block.recordType.numberFieldKinds().forEach { kind ->
            val selected = state.numberPad?.focused?.id == SetFieldId(row.id, kind)
            val text = if (selected) state.numberPad!!.entry.displayText else NumberEntry.displayTextOf(kind, row.value.amountOf(kind))
            val placeholder = stringResource(R.string.next_set_enter_value)
            val unit = unitFor(kind)
            val measurer = rememberTextMeasurer()
            val numberStyle = if (text.isEmpty()) NextSetTheme.typography.heading else NextSetTheme.typography.numeralHero.copy(fontSize = 28.sp)
            val required = measurer.measure(text.ifEmpty { placeholder }, numberStyle).size.width +
                (if (text.isNotEmpty()) measurer.measure(unit, NextSetTheme.typography.heading).size.width else 0)
            val number: @Composable (Modifier) -> Unit = { fieldModifier ->
                PanelNumber(block, row, state, kind, foreground, if (progress) colors.goMark else colors.accentText,
                    listState, fieldModifier) { actions.onFieldClick(row.id, kind) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val available = with(LocalDensity.current) { (maxWidth - 104.dp - spacing.sm * 2 - spacing.xs * 2 - 4.dp).toPx() }
                if (required > available) {
                    // 28sp에서도 숫자와 단위가 잘리면 값의 폭을 먼저 확보하고 증감을 다음 줄로 옮긴다.
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        number(Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StepButton(kind, -1, control, controlInk) { actions.onAdjust(row.id, kind, -1) }
                            StepButton(kind, 1, control, controlInk) { actions.onAdjust(row.id, kind, 1) }
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        StepButton(kind, -1, control, controlInk) { actions.onAdjust(row.id, kind, -1) }
                        number(Modifier.weight(1f))
                        StepButton(kind, 1, control, controlInk) { actions.onAdjust(row.id, kind, 1) }
                    }
                }
            }
        }
        if (block.recordType == RecordType.DURATION && !row.completed) {
            SetTimerControl(block, row, state.setTimer?.takeIf { it.setId == row.id }, actions, foreground, control, controlInk)
        }
        val actionDescription = stringResource(if (row.completed) R.string.workout_set_uncomplete_description else R.string.set_done_label, block.name, number)
        val actionModifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).testTag(checkTag(row.id))
            .semantics { contentDescription = actionDescription }
        if (row.completed) {
            TextButton({ actions.onCheck(row.id) }, actionModifier, colors = ButtonDefaults.textButtonColors(contentColor = colors.accentText)) {
                Text(stringResource(R.string.workout_set_uncomplete), style = NextSetTheme.typography.heading)
            }
        } else {
            Button({ actions.onCheck(row.id) }, actionModifier, enabled = row.value.isFilled(block.recordType), shape = NextSetTheme.radius.full,
                colors = ButtonDefaults.buttonColors(containerColor = if (progress) colors.goMark else colors.accent,
                    contentColor = if (progress) colors.text else colors.onAccent)) {
                Icon(painterResource(R.drawable.ic_check), null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(spacing.sm))
                Text(stringResource(R.string.workout_set_complete), style = NextSetTheme.typography.heading)
            }
        }
    }
}

/**
 * 시간 종목 세트의 타이머(LOG-18). 세지 않을 때는 시작 버튼이고 입력 칸이 비었으면 누를 수 없다.
 * 세는 동안에는 남은 시간과 멈춤 버튼을 둔다. 남은 시간은 [WorkoutActions.setTimerNow]로 끝나는 시각에서 빼서 구한다.
 */
@Composable
private fun SetTimerControl(
    block: ExerciseBlockUi,
    row: SetRowUi,
    timer: SetTimerUi?,
    actions: WorkoutActions,
    foreground: Color,
    control: Color,
    controlInk: Color,
) {
    val number = row.position + 1
    val spacing = NextSetTheme.spacing
    if (timer == null) {
        val description = stringResource(R.string.workout_set_timer_start_description, block.name, number)
        val enabled = (row.value.durationSeconds ?: 0) > 0
        OutlinedButton(
            onClick = { actions.onSetTimerStart(row.id) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(setTimerTag(row.id))
                .semantics { contentDescription = description },
            enabled = enabled,
            shape = NextSetTheme.radius.full,
            border = BorderStroke(1.5.dp, if (enabled) foreground else foreground.copy(alpha = DISABLED_BORDER_ALPHA)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = foreground),
        ) {
            Icon(painterResource(R.drawable.ic_rest_timer), null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(spacing.sm))
            Text(stringResource(R.string.workout_set_timer_start), style = NextSetTheme.typography.heading)
        }
    } else {
        var remaining by remember(timer) { mutableLongStateOf((timer.endsAt - actions.setTimerNow()).coerceAtLeast(0)) }
        LaunchedEffect(timer) {
            while (true) {
                remaining = (timer.endsAt - actions.setTimerNow()).coerceAtLeast(0)
                delay(SET_TIMER_TICK_MILLIS)
            }
        }
        val stop = stringResource(R.string.workout_set_timer_stop_description, block.name, number)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(stringResource(R.string.workout_set_timer_remaining), style = NextSetTheme.typography.caption, color = foreground)
                Text(remainingSecondsText(remaining), style = NextSetTheme.typography.numeralRow, color = foreground,
                    modifier = Modifier.testTag(SET_TIMER_REMAINING_TAG))
            }
            Button(
                onClick = actions.onSetTimerStop,
                modifier = Modifier.heightIn(min = 52.dp).testTag(setTimerTag(row.id)).semantics { contentDescription = stop },
                shape = NextSetTheme.radius.full,
                colors = ButtonDefaults.buttonColors(containerColor = control, contentColor = controlInk),
            ) {
                Text(stringResource(R.string.workout_set_timer_stop), style = NextSetTheme.typography.heading)
            }
        }
    }
}

internal fun setTimerTag(setId: Long) = "setTimer-$setId"

internal const val SET_TIMER_REMAINING_TAG = "setTimerRemaining"

/** 누를 수 없는 시작 버튼의 테두리. Material의 비활성 내용 불투명도와 같다. */
private const val DISABLED_BORDER_ALPHA = 0.38f

/** 남은 시간을 다시 그리는 간격. 초 단위로 보이므로 1초보다 짧게 둔다. */
private const val SET_TIMER_TICK_MILLIS = 200L

@Composable
private fun StepButton(kind: NumberFieldKind, direction: Int, background: Color, foreground: Color, onClick: () -> Unit) {
    val label = stringResource(if (direction < 0) R.string.workout_value_decrease else R.string.workout_value_increase, fieldName(kind))
    IconButton(onClick, Modifier.size(52.dp).background(background, CircleShape)) {
        Icon(painterResource(if (direction < 0) R.drawable.ic_remove else R.drawable.ic_add), label, tint = foreground)
    }
}

@Composable
private fun PanelNumber(
    block: ExerciseBlockUi,
    row: SetRowUi,
    state: WorkoutUiState,
    kind: NumberFieldKind,
    foreground: Color,
    focusColor: Color,
    listState: LazyListState,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val selected = state.numberPad?.focused?.id == SetFieldId(row.id, kind)
    val text = if (selected) state.numberPad!!.entry.displayText else NumberEntry.displayTextOf(kind, row.value.amountOf(kind))
    val label = stringResource(R.string.set_field_label, block.name, row.position + 1, fieldName(kind))
    val description = stringResource(R.string.number_field_description, label, text.ifEmpty { stringResource(R.string.number_field_empty) })
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(selected, listState) {
        if (selected) snapshotFlow { listState.layoutInfo.viewportEndOffset }.collectLatest { requester.bringIntoView() }
    }
    Row(modifier.bringIntoViewRequester(requester).clip(NextSetTheme.radius.row)
        .then(if (selected) Modifier.border(2.dp, focusColor, NextSetTheme.radius.row) else Modifier)
        .clickable(role = Role.Button, onClick = onClick).heightIn(min = 72.dp).padding(NextSetTheme.spacing.xs)
        .testTag(fieldTag(row.id, kind)).clearAndSetSemantics {
            contentDescription = description
            role = Role.Button
            this.selected = selected
            onClick { onClick(); true }
        }, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
        if (text.isEmpty()) {
            Text(stringResource(R.string.next_set_enter_value), style = NextSetTheme.typography.heading, color = foreground)
        } else {
            Text(text, style = NextSetTheme.typography.numeralHero, color = foreground, maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = NextSetTheme.typography.numeralHero.fontSize),
                modifier = Modifier.weight(1f, fill = false).alignByBaseline())
            Text(unitFor(kind), style = NextSetTheme.typography.heading, color = foreground, modifier = Modifier.alignByBaseline())
        }
    }
}

@Composable
private fun fieldName(kind: NumberFieldKind): String = stringResource(when (kind) {
    NumberFieldKind.WEIGHT -> R.string.number_field_weight
    NumberFieldKind.REPS -> R.string.number_field_reps
    NumberFieldKind.DURATION -> R.string.number_field_duration
})

@Composable
private fun unitFor(kind: NumberFieldKind): String = when (kind) {
    NumberFieldKind.WEIGHT -> stringResource(R.string.unit_kg)
    NumberFieldKind.REPS -> stringResource(R.string.unit_reps)
    NumberFieldKind.DURATION -> ""
}
