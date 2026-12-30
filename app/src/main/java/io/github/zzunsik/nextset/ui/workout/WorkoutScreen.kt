package io.github.zzunsik.nextset.ui.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.component.*
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import java.time.Instant
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** 운동 중 화면이 부르는 일. 테스트와 미리보기는 필요한 것만 채운다. */
data class WorkoutActions(
    val onBack: () -> Unit = {},
    val onFinish: () -> Unit = {},
    val onStartClock: () -> Unit = {},
    val onWorkoutNote: () -> Unit = {},
    val onReorder: () -> Unit = {},
    val onDiscard: () -> Unit = {},
    val onAddExercise: () -> Unit = {},
    val onFieldClick: (setId: Long, kind: NumberFieldKind) -> Unit = { _, _ -> },
    val onNumberPadKey: (NumberPadKey) -> Unit = {},
    val onSelectSet: (Long) -> Unit = {},
    val onAdjust: (Long, NumberFieldKind, Int) -> Unit = { _, _, _ -> },
    val onCheck: (setId: Long) -> Unit = {},
    val onAddSet: (workoutExerciseId: Long) -> Unit = {},
    val onDeleteSet: (setId: Long) -> Unit = {},
    val onDismissDialog: () -> Unit = {},
    val onDiscardConfirm: () -> Unit = {},
    val onIncompleteConfirm: () -> Unit = {},
    val onRoutineChangeAnswer: (apply: Boolean) -> Unit = {},
    /** 고른 운동 시간의 끝(#255). */
    val onFinishTimeChosen: (end: Instant) -> Unit = {},
    val onKeepGoing: () -> Unit = {},
    val onRemoveExerciseConfirm: (workoutExerciseId: Long) -> Unit = {},
    val onExerciseNoteChange: (workoutExerciseId: Long, note: String) -> Unit = { _, _ -> },
    val onWorkoutNoteChange: (note: String) -> Unit = {},
    val onDeleteLastSet: (workoutExerciseId: Long) -> Unit = {},
    val onExerciseNote: (workoutExerciseId: Long) -> Unit = {},
    val onMoveExercise: (workoutExerciseId: Long, delta: Int) -> Unit = { _, _ -> },
    val onReorderExercises: (orderedIds: List<Long>) -> Unit = {},
    val onRemoveExercise: (workoutExerciseId: Long) -> Unit = {},
    val onRestTime: (workoutExerciseId: Long) -> Unit = {},
    val onRestTimeChange: (exerciseId: String, seconds: Int?) -> Unit = { _, _ -> },
    val onSetTimerStart: (setId: Long) -> Unit = {},
    val onSetTimerStop: () -> Unit = {},
    /** 세트 타이머의 남은 시간을 셀 때 쓰는 시계. [SetTimerUi.endsAt]과 같은 시계다. */
    val setTimerNow: () -> Long = { 0L },
)



const val WORKOUT_LIST_TAG = "workoutList"
const val CURRENT_SET_TAG = "currentSet"
/** 진행 표시가 화면 밖으로 나가면 상단 바에 보이는 경과 시간(#160). */
const val TOP_BAR_ELAPSED_TAG = "topBarElapsed"

/** 진행 표시 하나 뒤에 종목 머리, 세트들, 세트 추가가 이어진다. */
internal fun WorkoutUiState.listIndexOf(setId: Long): Int? {
    var index = 1
    exercises.forEach { block ->
        index++
        val position = block.sets.indexOfFirst { it.id == setId }
        if (position >= 0) return index + position
        index += block.sets.size + 1
    }
    return null
}

/** "모든 세트를 끝냈어요" 블록의 자리. 마지막 종목의 세트 추가 바로 뒤다. */
internal fun WorkoutUiState.allDoneListIndex(): Int = 1 + exercises.sumOf { it.sets.size + 2 }

internal fun WorkoutUiState.exerciseListIndexOf(exerciseId: Long): Int? {
    var index = 1
    exercises.forEach { block ->
        if (block.id == exerciseId) return index
        index += block.sets.size + 2
    }
    return null
}

/** 진행 표시와 펼친 세트가 목록 안에서 움직인다. 숫자판과 휴식은 그 아래에 붙는다. */
@Composable
fun WorkoutScreen(
    state: WorkoutUiState,
    now: Instant,
    actions: WorkoutActions,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    listState: LazyListState = rememberLazyListState(),
    restTimerBar: @Composable () -> Unit = {},
    restActive: Boolean = false,
) {
    val colors = NextSetTheme.colors
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val currentBlock = state.expandedSet?.first
    val currentIndex = state.exercises.indexOfFirst { it.id == currentBlock?.id }
    val nextExercise = state.exercises.getOrNull(currentIndex + 1).takeIf { currentIndex >= 0 }
    Column(modifier.fillMaxSize().background(colors.bg)) {
        // 진행 표시(목록의 첫 항목)의 큰 경과 시간이 상단 바에 가려지기 시작하면 상단 바에 경과 시간을 보인다(#160, #199).
        // 큰 숫자는 항목의 위 여백 바로 아래에 있어서 여백보다 더 밀려 올라갔을 때다.
        val clockTop = with(LocalDensity.current) { NextSetTheme.spacing.lg.roundToPx() }
        val clockCovered by remember(listState, clockTop) {
            derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > clockTop }
        }
        // 글자를 키워 경과 시간이 목록 위로 넘칠 때 그 띠의 높이. 세트 완료 뒤 움직일 자리를 그만큼 내린다.
        val topOverlap = remember { mutableIntStateOf(0) }
        WorkoutTopBar(state, now, showElapsed = !state.loading && clockCovered, actions) { topOverlap.intValue = it }
        if (state.loading) return@Column
        FollowExpandedSet(state, listState, topOverlap)
        NumberPadScaffold(
            numberPad = state.numberPad.padSpec,
            onNumberPadKey = actions.onNumberPadKey,
            modifier = Modifier.weight(1f),
            bottomBar = {
                Column {
                    if (!restActive && state.numberPad == null && nextExercise != null) {
                        NextExerciseBar(nextExercise) {
                            state.exerciseListIndexOf(nextExercise.id)?.let { index -> scope.launch { listState.animateScrollToItem(index) } }
                        }
                    }
                    restTimerBar()
                }
            },
        ) { padding ->
            val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            Box(Modifier.fillMaxSize().padding(bottom = maxOf(padding.calculateBottomPadding(), systemBottom))) {
                CompositionLocalProvider(LocalNumberPadOverlap provides null) {
                    ExerciseList(state, now, actions, listState, clockCovered)
                }
                state.dialog?.let { WorkoutDialogs(it, state, actions, now) }
                SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
            }
        }
        KeepFocusedPanelComposed(state, listState)
    }
}

/**
 * 숫자판 때문에 목록이 줄어도 고른 세트를 구성해 둔다. 칸 안의 requester가 실제 값 위치를 맞춘다.
 *
 * 숫자판을 열거나 다른 세트로 옮길 때와 목록의 높이가 바뀔 때만 맞춘다. 숫자판을 연 채 위쪽 종목의 세트를 지우거나
 * 더해 고른 세트의 목록 자리만 바뀌었을 때는 움직이지 않는다. 사용자가 보던 자리에서 목록이 뛰기 때문이다(#157).
 */
@Composable
private fun KeepFocusedPanelComposed(state: WorkoutUiState, listState: LazyListState) {
    val setId = state.numberPad?.focused?.id?.setId ?: return
    val index = state.listIndexOf(setId) ?: return
    val currentIndex by rememberUpdatedState(index)
    LaunchedEffect(setId) {
        snapshotFlow { listState.layoutInfo.viewportEndOffset }.collectLatest {
            if (listState.layoutInfo.visibleItemsInfo.none { item -> item.index == currentIndex }) listState.scrollToItem(currentIndex)
        }
    }
}

/** 목록이 따라가는 자리. 펼친 세트, 또는 모든 세트를 끝냈을 때의 "모든 세트를 끝냈어요" 블록이다. */
private sealed interface FollowTarget {
    data class Set(val id: Long) : FollowTarget
    data object AllDone : FollowTarget
}

/** [completed]는 완료한 세트 수, [followNext]는 펼친 세트가 다음 세트를 따르는지다. */
private data class FollowKey(val target: FollowTarget?, val completed: Int, val followNext: Boolean)

private fun WorkoutUiState.followKey() = FollowKey(
    target = expandedSet?.second?.id?.let(FollowTarget::Set) ?: FollowTarget.AllDone.takeIf { allDone },
    completed = exercises.sumOf { block -> block.sets.count { it.completed } },
    followNext = followNextSet && numberPad == null,
)

/** 맨 위에 맞출 항목. 새 종목의 첫 세트면 종목 머리(이름·목표·휴식)까지 보이게 그 머리다. */
private fun WorkoutUiState.topIndexOf(target: FollowTarget): Int? = when (target) {
    FollowTarget.AllDone -> allDoneListIndex()
    is FollowTarget.Set -> listIndexOf(target.id)?.let { index -> if (findSet(target.id)?.second?.position == 0) index - 1 else index }
}

/**
 * 펼친 세트를 따라 목록을 움직인다(docs/DESIGN.md "운동 중", #156).
 *
 * - 세트를 완료해 다음 세트가 펼쳐지면 그 세트의 머리를 목록 맨 위(상단 바 바로 아래)에 맞춘다. 무게 칸이 바로 그 아래에
 *   오고 아래 고정 바(휴식 바, 다음 종목 막대)와 멀어진다. 새 종목의 첫 세트면 종목 머리를 맞춘다. 모든 세트를 끝냈으면
 *   "모든 세트를 끝냈어요" 블록을 맞춘다. 이미 그 자리에서 [NEXT_SET_NEAR_TOP] 안이면 움직이지 않는다.
 * - 사용자가 다른 세트를 눌러 펼쳤으면 그 행이 다 보이지 않을 때만 움직인다.
 * - 화면을 처음 그릴 때는 움직이지 않는다. 진행 표시부터 읽는다.
 *
 * 완료는 완료한 세트 수가 늘고 펼친 세트가 다음 세트를 따를 때로 본다. 완료는 저장이 끝난 뒤 화면 상태에 들어오므로
 * 펼친 세트가 먼저 바뀌어도(다른 세트를 펼친 채 완료) 완료가 들어올 때 다시 맞춘다.
 */
@Composable
private fun FollowExpandedSet(state: WorkoutUiState, listState: LazyListState, topOverlap: IntState) {
    val current by rememberUpdatedState(state)
    val near = with(LocalDensity.current) { NEXT_SET_NEAR_TOP.roundToPx() }
    LaunchedEffect(listState) {
        var previous: FollowKey? = null
        snapshotFlow { current.followKey() }.distinctUntilChanged().collectLatest { key ->
            val before = previous
            previous = key
            if (before == null) return@collectLatest
            val target = key.target
            when {
                key.completed > before.completed && key.followNext && target != null ->
                    current.topIndexOf(target)?.let { listState.bringToTop(it, topOverlap, near) }
                target != before.target && target is FollowTarget.Set ->
                    current.listIndexOf(target.id)?.let { listState.bringIntoView(it) }
            }
        }
    }
}

/** 세트가 접히고 펼쳐진 새 배치에서 [index] 항목의 맨 위를 상단 바 바로 아래에 맞춘다. */
private suspend fun LazyListState.bringToTop(index: Int, topOverlap: IntState, near: Int) {
    withFrameNanos {}
    withFrameNanos {}
    val top = topOverlap.intValue
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item != null && item.offset in top..top + near) return
    animateScrollToItem(index, -top)
    // 목록을 처음 내리면 그제야 경과 시간이 상단 바에 나타나 넘친 띠의 높이를 안다. 띠에 가리면 그만큼 더 내린다.
    withFrameNanos {}
    val overlap = topOverlap.intValue
    val moved = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    if (moved.offset < overlap && canScrollBackward) animateScrollBy((moved.offset - overlap).toFloat())
}

/** [index] 항목이 목록 안에 다 보이지 않으면 그 맨 위를 목록 맨 위에 맞춘다. */
private suspend fun LazyListState.bringIntoView(index: Int) {
    val fullyVisible = layoutInfo.visibleItemsInfo.any { item ->
        item.index == index && item.offset >= 0 &&
            item.offset + item.size <= layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    }
    if (!fullyVisible) animateScrollToItem(index)
}

/** 펼친 세트가 이미 맨 위에서 이만큼 안에 있으면 세트를 완료해도 목록을 움직이지 않는다. 작은 떨림을 막는다. */
internal val NEXT_SET_NEAR_TOP = 24.dp

/**
 * 상단 바. 뒤로 가기, 루틴 이름, "끝내기", 더보기를 한 줄에 둔다.
 *
 * [showElapsed]이면 루틴 이름 아래 줄에 경과 시간을 보인다(#160). 바의 높이는 경과 시간과 상관없이
 * 버튼과 루틴 이름으로만 정해서, 시간이 나타나고 사라져도 아래 목록이 들썩이지 않는다.
 * 이름과 시간 두 줄이 바에 들어가면(글자 100%) 두 줄을 바의 가운데에 두고, 넘치면(글자를 키웠을 때)
 * 이름을 바의 위에 붙이고 시간이 목록 위로 걸쳐 그려진다. 이때 넘친 높이만큼 화면 폭 전체에 바탕 띠를 깔아
 * 시간 옆으로 목록 글자가 조각나 보이지 않게 한다.
 */
@Composable
private fun WorkoutTopBar(
    state: WorkoutUiState,
    now: Instant,
    showElapsed: Boolean,
    actions: WorkoutActions,
    onElapsedOverflow: (Int) -> Unit = {},
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    var menu by remember { mutableStateOf(false) }
    Layout(
        content = {
            IconButton(actions.onBack, Modifier.size(NextSetTheme.sizes.minTouchTarget).background(colors.surface, CircleShape)) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_back), tint = colors.text)
            }
            Text(state.routineName ?: stringResource(R.string.workout_empty_title), style = NextSetTheme.typography.heading,
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() })
            OutlinedButton(actions.onFinish, enabled = !state.loading, modifier = Modifier.heightIn(min = NextSetTheme.sizes.minTouchTarget),
                shape = NextSetTheme.radius.full, border = BorderStroke(1.dp, colors.text3),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.text)) {
                Text(stringResource(R.string.workout_finish), style = NextSetTheme.typography.bodyStrong)
            }
            Box {
                IconButton({ menu = true }, Modifier.size(NextSetTheme.sizes.minTouchTarget)) {
                    Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.workout_more), tint = colors.text)
                }
                DropdownMenu(menu, { menu = false }) {
                    MenuItem(R.string.workout_note) { menu = false; actions.onWorkoutNote() }
                    if (state.exercises.size > 1) MenuItem(R.string.workout_reorder) { menu = false; actions.onReorder() }
                    MenuItem(R.string.workout_discard, true) { menu = false; actions.onDiscard() }
                }
            }
            if (showElapsed) {
                TopBarElapsed(state, now)
                Box(Modifier.background(colors.bg))
            }
        },
        modifier = Modifier.zIndex(1f).fillMaxWidth().statusBarsPadding().padding(horizontal = spacing.xs),
    ) { measurables, constraints ->
        val gap = spacing.xs.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val back = measurables[0].measure(loose)
        val finish = measurables[2].measure(loose)
        val more = measurables[3].measure(loose)
        val nameWidth = (constraints.maxWidth - back.width - finish.width - more.width - gap * 3).coerceAtLeast(0)
        val name = measurables[1].measure(Constraints(minWidth = nameWidth, maxWidth = nameWidth))
        val elapsed = measurables.getOrNull(4)?.measure(Constraints(maxWidth = nameWidth))
        val height = maxOf(back.height, name.height, finish.height, more.height)
        val elapsedTop = elapsed?.let { Alignment.CenterVertically.align(name.height + it.height, height).coerceAtLeast(0) } ?: 0
        val overflow = elapsed?.let { elapsedTop + name.height + it.height - height } ?: 0
        // 바의 좌우 여백(spacing.xs)까지 덮어 화면 폭 전체에 깐다.
        val strip = if (overflow > 0) measurables[5].measure(Constraints.fixed(constraints.maxWidth + gap * 2, overflow)) else null
        // 시간이 보일 때만 알린다. 숨겨도 다음에 보일 때의 높이는 같으므로 마지막 값을 그대로 둔다.
        if (elapsed != null) onElapsedOverflow(overflow.coerceAtLeast(0))
        layout(constraints.maxWidth, height) {
            fun Placeable.center() = Alignment.CenterVertically.align(this.height, height)
            back.place(0, back.center())
            val nameX = back.width + gap
            if (elapsed == null) {
                name.place(nameX, name.center())
            } else {
                strip?.place(-gap, height)
                name.place(nameX, elapsedTop)
                elapsed.place(nameX, elapsedTop + name.height)
            }
            val finishX = nameX + nameWidth + gap
            finish.place(finishX, finish.center())
            more.place(finishX + finish.width + gap, more.center())
        }
    }
}

/**
 * 상단 바의 경과 시간. 1초마다 읽지 않도록 liveRegion을 주지 않고 "운동 시간 12분 34초"로 읽는다(#160).
 * 넘치면 12sp까지 줄인다. 글자를 키워 목록 위로 걸칠 때의 바탕은 상단 바가 깐다.
 */
@Composable
private fun TopBarElapsed(state: WorkoutUiState, now: Instant) {
    val style = NextSetTheme.typography.numeralRow
    val description = workoutElapsedClockDescription(state.startedAt, state.clockNow(now))
    Text(workoutElapsedClock(state.startedAt, state.clockNow(now)), style = style, color = NextSetTheme.colors.text2, maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = style.fontSize),
        modifier = Modifier.testTag(TOP_BAR_ELAPSED_TAG).clearAndSetSemantics { contentDescription = description })
}

@Composable
private fun ExerciseList(state: WorkoutUiState, now: Instant, actions: WorkoutActions, listState: LazyListState, clockCovered: Boolean) {
    val spacing = NextSetTheme.spacing
    val expandedId = state.expandedSet?.second?.id
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = spacing.lg),
        modifier = Modifier.fillMaxSize().testTag(WORKOUT_LIST_TAG)) {
        item(key = "progress", contentType = "progress") { WorkoutProgress(state, now, clockCovered, actions.onStartClock) }
        if (state.exercises.isEmpty()) {
            item(key = "empty") { EmptyWorkout(actions.onAddExercise) }
            return@LazyColumn
        }
        state.exercises.forEachIndexed { index, block ->
            item(key = "exercise-" + block.id, contentType = "header") {
                ExerciseHeader(block, state.defaultRestSeconds, index, state.exercises.size, actions, Modifier.animateItem())
            }
            block.sets.forEach { row ->
                item(key = "set-" + row.id, contentType = "set") {
                    if (row.id == expandedId) CurrentSetPanel(block, row, state, actions, listState, Modifier.animateItem())
                    else CollapsedSetRow(block, row, actions, Modifier.animateItem())
                }
            }
            item(key = "add-" + block.id, contentType = "addSet") {
                val description = stringResource(R.string.set_add_description, block.name)
                TextButton({ actions.onAddSet(block.id) }, Modifier.animateItem().padding(horizontal = spacing.lg)
                    .heightIn(min = NextSetTheme.sizes.minTouchTarget)
                    .semantics { contentDescription = description }, shape = NextSetTheme.radius.full) {
                    Text(stringResource(R.string.set_add), style = NextSetTheme.typography.bodyStrong)
                }
            }
        }
        if (state.allDone) item(key = "allDone") {
            Column(Modifier.fillMaxWidth().padding(spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                Text(stringResource(R.string.next_set_all_done), style = NextSetTheme.typography.heading, color = NextSetTheme.colors.text)
                PrimaryButton(stringResource(R.string.next_set_finish), actions.onFinish)
            }
        }
        item(key = "addExercise", contentType = "addExercise") {
            TextButton(actions.onAddExercise, Modifier.padding(spacing.lg).heightIn(min = NextSetTheme.sizes.minTouchTarget), shape = NextSetTheme.radius.full) {
                Text(stringResource(R.string.workout_add_exercise), style = NextSetTheme.typography.bodyStrong)
            }
        }
    }
}

/**
 * 운동 진행 표시. [clockCovered]면 상단 바가 경과 시간을 보이므로 큰 숫자를 그리지 않고 화면 낭독기에서도 뺀다(#199).
 * 자리는 그대로 두어 목록이 들썩이지 않는다. 위 여백을 바꾸면 [WorkoutScreen]이 가려짐을 보는 기준도 함께 바꾼다.
 * 시작 전이면 시간은 0:00이고 진행 막대 아래에 운동 시작 버튼을 둔다(#213).
 */
@Composable
private fun WorkoutProgress(state: WorkoutUiState, now: Instant, clockCovered: Boolean, onStartClock: () -> Unit) {
    val colors = NextSetTheme.colors
    val sets = state.exercises.flatMap { it.sets }
    val done = sets.count { it.completed }
    val fraction = if (sets.isEmpty()) 0f else done.toFloat() / sets.size
    Column(Modifier.fillMaxWidth().padding(NextSetTheme.spacing.lg), verticalArrangement = Arrangement.spacedBy(NextSetTheme.spacing.sm)) {
        Text(workoutElapsedClock(state.startedAt, state.clockNow(now)), style = NextSetTheme.typography.numeralHero, color = colors.text,
            maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = NextSetTheme.typography.numeralHero.fontSize),
            modifier = if (clockCovered) Modifier.drawWithContent {}.clearAndSetSemantics {} else Modifier)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(done.toString(), style = NextSetTheme.typography.title, color = colors.text)
            Text("/" + sets.size, style = NextSetTheme.typography.numeralRow, color = colors.text)
            Text(stringResource(R.string.workout_progress_sets), style = NextSetTheme.typography.caption, color = colors.text2)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(NextSetTheme.radius.full).background(colors.surface2)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }) {
            if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.go))
        }
        if (!state.started) {
            PrimaryButton(stringResource(R.string.workout_start), onStartClock, Modifier.padding(top = NextSetTheme.spacing.sm))
        }
    }
}

@Composable
private fun ExerciseHeader(block: ExerciseBlockUi, defaultRestSeconds: Int, index: Int, count: Int, actions: WorkoutActions, modifier: Modifier) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    var menu by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().testTag(exerciseHeaderTag(block.id)).padding(start = spacing.lg, end = spacing.lg, top = if (index == 0) spacing.sm else spacing.xl)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Text(block.name, style = NextSetTheme.typography.title, color = colors.text, modifier = Modifier.weight(1f).semantics { heading() })
            if (block.allDone) Box(Modifier.size(24.dp).background(colors.go, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_check), stringResource(R.string.exercise_header_all_done), tint = colors.goMark, modifier = Modifier.size(16.dp))
            }
            Box {
                IconButton({ menu = true }, Modifier.size(NextSetTheme.sizes.minTouchTarget)) {
                    Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.exercise_header_more, block.name), tint = colors.text)
                }
                DropdownMenu(menu, { menu = false }) {
                    MenuItem(R.string.exercise_note) { menu = false; actions.onExerciseNote(block.id) }
                    if (index > 0) MenuItem(R.string.exercise_move_up) { menu = false; actions.onMoveExercise(block.id, -1) }
                    if (index < count - 1) MenuItem(R.string.exercise_move_down) { menu = false; actions.onMoveExercise(block.id, 1) }
                    if (block.sets.isNotEmpty()) MenuItem(R.string.exercise_delete_last_set) { menu = false; actions.onDeleteLastSet(block.id) }
                    MenuItem(R.string.exercise_remove, true) { menu = false; actions.onRemoveExercise(block.id) }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            repsTargetText(block.target)?.let { reps ->
                Text(stringResource(R.string.workout_target_reps, reps), style = NextSetTheme.typography.caption, color = colors.text2,
                    modifier = Modifier.align(Alignment.CenterVertically))
            }
            RestTimeButton(block.restSecondsOr(defaultRestSeconds), block.name) { actions.onRestTime(block.id) }
            Text(stringResource(R.string.workout_exercise_position, index + 1, count), style = NextSetTheme.typography.label, color = colors.text2,
                modifier = Modifier.align(Alignment.CenterVertically).border(1.dp, colors.line, NextSetTheme.radius.full).padding(horizontal = spacing.sm, vertical = spacing.xs))
        }
        block.note?.takeIf { it.isNotBlank() }?.let { Text(it, style = NextSetTheme.typography.caption, color = colors.text2) }
    }
}

@Composable
private fun NextExerciseBar(block: ExerciseBlockUi, onClick: () -> Unit) {
    val colors = NextSetTheme.colors
    Column(Modifier.fillMaxWidth().background(colors.bg)) {
        HorizontalDivider(color = colors.line)
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp)
            .padding(horizontal = NextSetTheme.spacing.lg).navigationBarsPadding(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NextSetTheme.spacing.md)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.workout_next_exercise), style = NextSetTheme.typography.caption, color = colors.text2)
                Text(block.name, style = NextSetTheme.typography.bodyStrong, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(stringResource(R.string.workout_set_count, block.sets.size), style = NextSetTheme.typography.caption, color = colors.text2)
            Icon(painterResource(R.drawable.ic_arrow_upward), null, tint = colors.text2)
        }
    }
}

@Composable
private fun EmptyWorkout(onAddExercise: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(NextSetTheme.spacing.lg), verticalArrangement = Arrangement.spacedBy(NextSetTheme.spacing.lg)) {
        Text(stringResource(R.string.workout_empty), style = NextSetTheme.typography.body, color = NextSetTheme.colors.text)
        PrimaryButton(stringResource(R.string.workout_add_exercise), onAddExercise)
    }
}

@Composable
internal fun WorkoutMenuItem(text: Int, destructive: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(text), style = NextSetTheme.typography.body,
        color = if (destructive) NextSetTheme.colors.error else NextSetTheme.colors.text) }, onClick = onClick)
}

@Composable
private fun MenuItem(text: Int, destructive: Boolean = false, onClick: () -> Unit) = WorkoutMenuItem(text, destructive, onClick)

private val SET_NUMBER_WIDTH = 32.dp

/**
 * 순번 열의 폭. 32dp이고, 글자를 키워 머리의 "세트"가 32dp에 들어가지 않으면 그 글자 폭만큼 넓힌다.
 * 남는 폭은 직전 기록 열이 내준다. 입력 칸과 체크 버튼의 폭은 그대로다.
 */
@Composable
internal fun setNumberWidth(): Dp {
    val measurer = rememberTextMeasurer()
    val style = NextSetTheme.typography.label
    val text = stringResource(R.string.set_table_set)
    val density = LocalDensity.current
    val width = remember(text, style, density) { with(density) { measurer.measure(text, style).size.width.toDp() } }
    return maxOf(SET_NUMBER_WIDTH, width)
}

/** 입력 칸의 폭(docs/DESIGN.md `SetRow`). 칸이 하나인 종목은 88dp다. */
internal fun fieldWidth(kind: NumberFieldKind, count: Int) = when {
    count == 1 -> 88.dp
    kind == NumberFieldKind.WEIGHT -> 72.dp
    else -> 64.dp
}



fun fieldTag(setId: Long, kind: NumberFieldKind) = "field-$setId-$kind"
fun checkTag(setId: Long) = "check-$setId"
fun setRowTag(setId: Long) = "set-row-$setId"
fun exerciseHeaderTag(exerciseId: Long) = "exercise-header-$exerciseId"
