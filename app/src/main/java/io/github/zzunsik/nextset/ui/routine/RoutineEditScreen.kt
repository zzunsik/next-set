package io.github.zzunsik.nextset.ui.routine

import androidx.compose.ui.draw.clip
import androidx.compose.material3.HorizontalDivider
import io.github.zzunsik.nextset.ui.component.groupedRowShape

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import io.github.zzunsik.nextset.ui.component.NumberPadKey
import io.github.zzunsik.nextset.ui.component.NumberPadScaffold
import io.github.zzunsik.nextset.ui.component.NumberPadSession
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.RoutineExercise
import io.github.zzunsik.nextset.ui.component.ScreenTopBar
import io.github.zzunsik.nextset.ui.component.TextInputField
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** 루틴 편집 목록의 테스트 태그. */
const val ROUTINE_EDIT_LIST_TAG = "routineEditList"

/** 루틴 편집에서 펼친 행([itemId])의 목표 칸 테스트 태그. */
fun routineTargetFieldTag(itemId: Long, field: TargetField) = "routine-$itemId-target-${field.name}"

/**
 * 루틴 편집(docs/DESIGN.md "루틴 편집"). 이름 입력 칸, 종목 목록 행(순서 바꾸기 손잡이), "종목 추가", "루틴 지우기".
 * 저장 버튼이 없다. 고친 내용은 바로 저장된다(NF-09).
 *
 * 종목 행 끝의 펼치기 버튼을 누르면 행 아래에 세트 수(− 3 +), 목표 칸, 휴식 시간 칸이 열려 화면을 옮기지 않고 적는다.
 * 목표 칸은 자체 숫자판으로 적는다(LOG-07). 휴식 시간은 종목 설정과 같은 선택 대화상자로 고른다(#170).
 * "루틴에서 빼기"는 행을 눌러 여는 종목 설정에 있다.
 *
 * @param onAddExercise 종목 고르기를 고르기로 연다. 고른 종목은 [RoutineEditViewModel.addExercises]로 들어온다.
 * @param onOpenExercise 종목 행을 눌러 종목 설정을 연다.
 * @param onToggleExercise 행 끝의 펼치기 버튼. 행을 펼치거나 접는다.
 * @param onSetCountChange 펼친 행의 세트 수 "−"(−1)와 "+"(+1).
 * @param onFieldClick 펼친 행의 목표 칸을 눌렀다.
 * @param onRestChange 펼친 행에서 종목의 휴식 시간을 골랐다. null이면 "기본값 따름"이다.
 */
@Composable
fun RoutineEditScreen(
    state: RoutineEditUiState,
    onBack: () -> Unit,
    onNameChange: (String) -> Unit,
    onAddExercise: () -> Unit,
    onOpenExercise: (RoutineExercise) -> Unit,
    onReorder: (List<Long>) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onToggleExercise: (Long) -> Unit = {},
    onSetCountChange: (itemId: Long, delta: Int) -> Unit = { _, _ -> },
    onFieldClick: (itemId: Long, field: TargetField) -> Unit = { _, _ -> },
    onNumberPadKey: (NumberPadKey) -> Unit = {},
    onRestChange: (itemId: Long, seconds: Int?) -> Unit = { _, _ -> },
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    /** 휴식 시간 대화상자를 연 종목 행([RoutineExercise.id]). 닫혀 있으면 null. */
    var choosingRestFor by rememberSaveable { mutableStateOf<Long?>(null) }
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = colors.bg,
        topBar = {
            ScreenTopBar(
                title = stringResource(if (state.isNew) R.string.routine_new else R.string.routine_edit_title),
                onBack = onBack,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        if (state.loading || state.missing) return@Scaffold
        val order = rememberDragOrder(state.exercises)
        val listState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
            moveByKey(order, RoutineExercise::id, from, to)
        }
        val settingsLabel = stringResource(R.string.routine_exercise_settings_action)
        // 목표 칸을 누르면 이름 칸의 포커스를 거둬 시스템 키보드와 숫자판이 함께 뜨지 않게 한다.
        val focusManager = LocalFocusManager.current
        NumberPadScaffold(
            numberPad = state.numberPadSpec,
            onNumberPadKey = onNumberPadKey,
            modifier = Modifier.padding(innerPadding),
        ) { padPadding ->
            LazyColumn(
                state = listState,
                contentPadding = padPadding,
                modifier = Modifier.testTag(ROUTINE_EDIT_LIST_TAG),
            ) {
                item(key = "name") {
                    Column(
                        modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        SectionTitle(stringResource(R.string.routine_name))
                        TextInputField(
                            value = state.name,
                            onValueChange = onNameChange,
                            placeholder = stringResource(R.string.routine_name_hint),
                        )
                    }
                }
                item(key = "exercisesTitle") {
                    SectionTitle(
                        text = stringResource(R.string.routine_exercises),
                        modifier = Modifier.padding(start = spacing.lg, end = spacing.lg, top = spacing.xl, bottom = spacing.sm),
                    )
                }
                val exercises = order.value
                if (exercises.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            text = stringResource(R.string.routine_no_exercises),
                            style = NextSetTheme.typography.body,
                            color = colors.text2,
                            modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.md),
                        )
                    }
                }
                items(exercises, key = RoutineExercise::id) { item ->
                    val index = exercises.indexOf(item)
                    ReorderableItem(reorderState, key = item.id) { isDragging ->
                      Column(Modifier.padding(horizontal = spacing.lg).clip(groupedRowShape(index == 0, index == exercises.lastIndex))) {
                        val expanded = item.id == state.expandedId
                        ReorderableRow(
                            title = item.exercise.nameKo,
                            caption = item.summaryText(),
                            onClick = { onOpenExercise(item) },
                            onClickLabel = settingsLabel,
                            canMoveUp = index > 0,
                            canMoveDown = index < exercises.lastIndex,
                            onMove = { offset -> exercises.map { it.id }.moved(index, offset)?.let(onReorder) },
                            onDragStopped = { onReorder(order.value.map { it.id }) },
                            isDragging = isDragging,
                            containerColor = colors.surface,
                            draggingColor = colors.surface2,
                            trailing = {
                                ExpandButton(
                                    name = item.exercise.nameKo,
                                    expanded = expanded,
                                    onClick = { onToggleExercise(item.id) },
                                )
                            },
                        )
                        if (expanded) {
                            InlineTargets(
                                item = item,
                                numberPad = state.numberPad,
                                onSetCountChange = { onSetCountChange(item.id, it) },
                                onFieldClick = { field ->
                                    focusManager.clearFocus()
                                    onFieldClick(item.id, field)
                                },
                                defaultRestSeconds = state.defaultRestSeconds,
                                onRestClick = {
                                    focusManager.clearFocus()
                                    choosingRestFor = item.id
                                },
                            )
                        }
                        if (index < exercises.lastIndex) HorizontalDivider(color = colors.line)
                      }
                    }
                }
                item(key = "add") {
                    OutlinedButton(
                        onClick = onAddExercise,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.lg, vertical = spacing.sm)
                            .heightIn(min = NextSetTheme.sizes.buttonHeight),
                        shape = NextSetTheme.radius.full,
                        border = BorderStroke(1.dp, colors.text2),
                    ) {
                        Text(text = stringResource(R.string.routine_add_exercise), style = NextSetTheme.typography.label)
                    }
                }
                if (!state.isNew) {
                    item(key = "delete") {
                        TextButton(
                            onClick = { confirmingDelete = true },
                            modifier = Modifier
                                .padding(horizontal = spacing.sm, vertical = spacing.xl)
                                .heightIn(min = NextSetTheme.sizes.buttonHeight),
                            shape = NextSetTheme.radius.full,
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                        ) {
                            Text(text = stringResource(R.string.routine_delete), style = NextSetTheme.typography.label)
                        }
                    }
                }
            }
        }
    }
    val restItem = choosingRestFor?.let { id -> state.exercises.find { it.id == id } }
    if (restItem != null) {
        RestChoiceDialog(
            selected = restItem.exercise.restSeconds,
            defaultRestSeconds = state.defaultRestSeconds,
            onSelect = { onRestChange(restItem.id, it) },
            onDismiss = { choosingRestFor = null },
        )
    }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            text = { Text(text = stringResource(R.string.routine_delete_confirm), style = NextSetTheme.typography.body) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingDelete = false
                        onDelete()
                    },
                    modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) {
                    Text(text = stringResource(R.string.action_delete), style = NextSetTheme.typography.label)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmingDelete = false },
                    modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
                ) {
                    Text(text = stringResource(R.string.action_cancel), style = NextSetTheme.typography.label)
                }
            },
            containerColor = colors.surface,
            textContentColor = colors.text,
        )
    }
}

/** 구역 제목(`label`, `text2`). 화면 낭독기에는 제목으로 알린다. */
@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = NextSetTheme.typography.label,
        color = NextSetTheme.colors.text2,
        modifier = modifier
            .fillMaxWidth()
            .semantics { heading() },
    )
}

/** 행 끝의 펼치기 버튼. 펼치면 화살표가 위를 향한다. 누르는 영역은 48dp다(NF-10). */
@Composable
private fun ExpandButton(name: String, expanded: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(NextSetTheme.sizes.minTouchTarget)) {
        Icon(
            painter = painterResource(R.drawable.ic_expand_more),
            contentDescription = stringResource(
                if (expanded) R.string.routine_exercise_collapse else R.string.routine_exercise_expand,
                name,
            ),
            tint = NextSetTheme.colors.text2,
            modifier = Modifier
                .size(NextSetTheme.sizes.icon)
                .rotate(if (expanded) 180f else 0f),
        )
    }
}

/**
 * 펼친 행의 세트 수, 목표 칸, 휴식 시간 칸. 종목 설정과 같은 칸을 쓴다(RTN-03, RTN-04, REST-03). 목표는 비워 둬도 된다.
 * 휴식 시간 칸을 누르면 [onRestClick]으로 선택 대화상자를 연다(#170).
 */
@Composable
private fun InlineTargets(
    item: RoutineExercise,
    numberPad: NumberPadSession<TargetField>?,
    onSetCountChange: (Int) -> Unit,
    onFieldClick: (TargetField) -> Unit,
    defaultRestSeconds: Int,
    onRestClick: () -> Unit,
) {
    val spacing = NextSetTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NextSetTheme.colors.surface)
            .padding(start = spacing.lg, end = spacing.lg, bottom = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.routine_exercise_sets),
                style = NextSetTheme.typography.body,
                color = NextSetTheme.colors.text,
                modifier = Modifier.weight(1f),
            )
            SetCountStepper(item.setCount, onSetCountChange)
        }
        TargetFields(
            fields = item.exercise.recordType.targetFields(),
            target = item.target,
            numberPad = numberPad,
            onFieldClick = onFieldClick,
            inline = true,
            tag = { routineTargetFieldTag(item.id, it) },
        )
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            val restLabel = stringResource(R.string.routine_exercise_rest)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = NextSetTheme.sizes.minTouchTarget)
                    .clickable(onClickLabel = restLabel, onClick = onRestClick),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Text(
                    text = restLabel,
                    style = NextSetTheme.typography.body,
                    color = NextSetTheme.colors.text,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = restChoiceLabel(item.exercise.restSeconds, defaultRestSeconds),
                    style = NextSetTheme.typography.body,
                    color = NextSetTheme.colors.accentText,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = stringResource(R.string.routine_exercise_rest_note),
                style = NextSetTheme.typography.caption,
                color = NextSetTheme.colors.text2,
            )
        }
    }
}
