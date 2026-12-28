package io.github.zzunsik.nextset.ui.routine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.rule.restChoicesFor
import io.github.zzunsik.nextset.ui.component.NumberEntry
import io.github.zzunsik.nextset.ui.component.NumberInputField
import io.github.zzunsik.nextset.ui.component.NumberPadKey
import io.github.zzunsik.nextset.ui.component.NumberPadScaffold
import io.github.zzunsik.nextset.ui.component.NumberPadSession
import io.github.zzunsik.nextset.ui.component.ScreenTopBar
import io.github.zzunsik.nextset.ui.component.padSpec
import io.github.zzunsik.nextset.ui.settings.OptionDialog
import io.github.zzunsik.nextset.ui.settings.restDurationText
import io.github.zzunsik.nextset.ui.theme.NextSetTheme

/** 목표 칸의 테스트 태그. */
fun targetFieldTag(field: TargetField) = "target-${field.name}"

/**
 * 종목 설정(docs/DESIGN.md "루틴 편집"의 종목 설정). 세트 수(− 3 +), 목표, 휴식 시간, "루틴에서 빼기"(RTN-03, RTN-04, REST-03).
 *
 * 목표 칸은 기록 방식에 따라 바뀐다. 무게와 횟수는 목표 무게와 목표 횟수, 횟수만은 목표 횟수, 시간은 목표 시간이다.
 * 목표 횟수는 칸 하나다(#153).
 * 목표 칸은 자체 숫자판으로 적는다(LOG-07). 숫자판의 "완료"는 숫자판만 닫는다.
 */
@Composable
fun RoutineExerciseScreen(
    state: RoutineExerciseUiState,
    onBack: () -> Unit,
    onSetCountChange: (Int) -> Unit,
    onFieldClick: (TargetField) -> Unit,
    onNumberPadKey: (NumberPadKey) -> Unit,
    onRestChange: (Int?) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    val exercise = state.exercise
    var choosingRest by rememberSaveable { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxSize().background(colors.bg)) {
        ScreenTopBar(title = exercise?.nameKo.orEmpty(), onBack = onBack)
        if (state.loading || exercise == null) return@Column
        NumberPadScaffold(
            numberPad = state.numberPad.padSpec,
            onNumberPadKey = onNumberPadKey,
            modifier = Modifier.weight(1f),
        ) { padPadding ->
            Column(
                modifier = Modifier
                    .padding(padPadding)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = spacing.lg, vertical = spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.xl),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    SectionTitle(stringResource(R.string.routine_exercise_sets))
                    SetCountStepper(state.setCount, onSetCountChange)
                }
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    SectionTitle(stringResource(R.string.routine_exercise_target))
                    Text(
                        text = stringResource(R.string.routine_exercise_target_note),
                        style = NextSetTheme.typography.caption,
                        color = colors.text2,
                    )
                    TargetFields(state.fields, state.target, state.numberPad, onFieldClick)
                }
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    SectionTitle(stringResource(R.string.routine_exercise_rest))
                    Text(
                        text = restChoiceLabel(exercise.restSeconds, state.defaultRestSeconds),
                        style = NextSetTheme.typography.body,
                        color = colors.accentText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = NextSetTheme.sizes.minTouchTarget)
                            .clickable(onClickLabel = stringResource(R.string.routine_exercise_rest), onClick = { choosingRest = true })
                            .padding(vertical = spacing.sm),
                    )
                }
                TextButton(
                    onClick = onRemove,
                    modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
                    shape = NextSetTheme.radius.full,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) {
                    Text(text = stringResource(R.string.routine_exercise_remove), style = NextSetTheme.typography.label)
                }
            }
        }
    }
    if (choosingRest && exercise != null) {
        RestChoiceDialog(
            selected = exercise.restSeconds,
            defaultRestSeconds = state.defaultRestSeconds,
            onSelect = onRestChange,
            onDismiss = { choosingRest = false },
        )
    }
}

/** 종목 휴식 시간 값. 정하지 않았으면 "기본값 따름(2분)", 정했으면 "1분 30초"(REST-03). */
@Composable
internal fun restChoiceLabel(seconds: Int?, defaultRestSeconds: Int): String =
    if (seconds == null) {
        stringResource(R.string.routine_exercise_rest_default, restDurationText(defaultRestSeconds))
    } else {
        restDurationText(seconds)
    }

/**
 * 종목 휴식 시간을 고르는 대화상자. "기본값 따름"과 [restChoicesFor]의 값 가운데 고르고, 고르면 바로 닫는다(REST-03).
 * 종목 설정과 루틴 편집의 펼친 행(#170)이 함께 쓴다.
 */
@Composable
internal fun RestChoiceDialog(selected: Int?, defaultRestSeconds: Int, onSelect: (Int?) -> Unit, onDismiss: () -> Unit) {
    OptionDialog(
        title = stringResource(R.string.routine_exercise_rest),
        note = stringResource(R.string.routine_exercise_rest_note),
        options = listOf<Int?>(null) + restChoicesFor(selected),
        selected = selected,
        label = { seconds -> restChoiceLabel(seconds, defaultRestSeconds) },
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}

/** 세트 수 "− 3 +". 1에서는 "−"가 비활성이다(RTN-04). 종목 설정과 루틴 편집의 펼친 행이 함께 쓴다. */
@Composable
internal fun SetCountStepper(setCount: Int, onSetCountChange: (Int) -> Unit) {
    val spacing = NextSetTheme.spacing
    val count = stringResource(R.string.routine_set_count, setCount)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
        StepButton(
            text = "−",
            description = stringResource(R.string.routine_exercise_sets_decrease),
            enabled = setCount > MIN_SET_COUNT,
            onClick = { onSetCountChange(-1) },
        )
        Text(
            text = "$setCount",
            style = NextSetTheme.typography.title,
            color = NextSetTheme.colors.text,
            textAlign = TextAlign.Center,
            // "3"이 숫자판의 "3" 키와 같게 읽히지 않도록 "3세트"로 알린다.
            modifier = Modifier
                .widthIn(min = NextSetTheme.sizes.minTouchTarget)
                .clearAndSetSemantics {
                    contentDescription = count
                    liveRegion = LiveRegionMode.Polite
                },
        )
        StepButton(
            text = "+",
            description = stringResource(R.string.routine_exercise_sets_increase),
            enabled = setCount < MAX_SET_COUNT,
            onClick = { onSetCountChange(1) },
        )
    }
}

@Composable
private fun StepButton(text: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(NextSetTheme.sizes.minTouchTarget)
            .semantics { contentDescription = description },
        shape = NextSetTheme.radius.full,
        border = BorderStroke(1.dp, if (enabled) NextSetTheme.colors.text2 else NextSetTheme.colors.line),
        contentPadding = ButtonDefaults.TextButtonContentPadding,
    ) {
        Text(text = text, style = NextSetTheme.typography.title)
    }
}

/**
 * 기록 방식에 맞춘 목표 칸(RTN-03). 값은 숫자판으로 적고, 고른 칸은 숫자판이 고친 글자를 그대로 보인다.
 * 종목 설정은 칸을 세로로 쌓고, 루틴 편집의 펼친 행은 자리가 되는 만큼 가로로 놓는다([inline]).
 *
 * @param tag 칸의 테스트 태그. 루틴 편집은 행마다 다르게 준다.
 */
@Composable
internal fun TargetFields(
    fields: List<TargetField>,
    target: Target,
    numberPad: NumberPadSession<TargetField>?,
    onFieldClick: (TargetField) -> Unit,
    inline: Boolean = false,
    tag: (TargetField) -> String = ::targetFieldTag,
) {
    val spacing = NextSetTheme.spacing
    // 펼친 행은 `surface` 카드 안이라 칸 바탕을 한 단계 띄운다.
    val fieldColor = if (inline) NextSetTheme.colors.surface2 else NextSetTheme.colors.surface
    val content: @Composable () -> Unit = {
        if (TargetField.WEIGHT in fields) {
            TargetRow(stringResource(R.string.routine_target_weight_label)) {
                TargetInput(target, numberPad, TargetField.WEIGHT, stringResource(R.string.routine_target_weight_label), 72.dp, onFieldClick, tag, fieldColor)
                UnitText(stringResource(R.string.unit_kg))
            }
        }
        if (TargetField.REPS in fields) {
            TargetRow(stringResource(R.string.routine_target_reps_label)) {
                TargetInput(target, numberPad, TargetField.REPS, stringResource(R.string.routine_target_reps_label), 64.dp, onFieldClick, tag, fieldColor)
                UnitText(stringResource(R.string.unit_reps))
            }
        }
        if (TargetField.DURATION in fields) {
            TargetRow(stringResource(R.string.routine_target_duration_label)) {
                TargetInput(target, numberPad, TargetField.DURATION, stringResource(R.string.routine_target_duration_label), 88.dp, onFieldClick, tag, fieldColor)
            }
        }
    }
    if (inline) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) { content() }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) { content() }
    }
}

@Composable
private fun TargetRow(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(NextSetTheme.spacing.xs)) {
        Text(text = label, style = NextSetTheme.typography.body, color = NextSetTheme.colors.text)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NextSetTheme.spacing.sm),
        ) { content() }
    }
}

@Composable
private fun TargetInput(
    target: Target,
    pad: NumberPadSession<TargetField>?,
    field: TargetField,
    label: String,
    width: Dp,
    onFieldClick: (TargetField) -> Unit,
    tag: (TargetField) -> String,
    containerColor: Color,
) {
    val selected = pad?.focused?.id == field
    NumberInputField(
        value = if (selected) pad.entry.displayText else NumberEntry.displayTextOf(field.kind, target.amountOf(field)),
        label = label,
        selected = selected,
        onClick = { onFieldClick(field) },
        containerColor = containerColor,
        modifier = Modifier
            .testTag(tag(field))
            // 세트 행의 칸 폭을 최소로 두고, 글자가 커지면 넓어진다. 이 화면은 옆에 자리가 남는다.
            .widthIn(min = width)
            .width(IntrinsicSize.Max),
    )
}

/** 칸 옆의 단위 표시(`caption`, `text2`). */
@Composable
private fun UnitText(text: String) {
    Text(text = text, style = NextSetTheme.typography.caption, color = NextSetTheme.colors.text2)
}

