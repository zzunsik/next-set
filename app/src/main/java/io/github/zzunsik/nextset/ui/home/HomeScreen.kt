package io.github.zzunsik.nextset.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.component.PrimaryButton
import io.github.zzunsik.nextset.ui.routine.ReorderableRow
import io.github.zzunsik.nextset.ui.routine.moveByKey
import io.github.zzunsik.nextset.ui.routine.moved
import io.github.zzunsik.nextset.ui.routine.rememberDragOrder
import io.github.zzunsik.nextset.ui.settings.ScreenTitleBar
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.update.UpdateDialog
import io.github.zzunsik.nextset.ui.update.UpdateNotice
import io.github.zzunsik.nextset.ui.update.WhatsNewCardFor
import io.github.zzunsik.nextset.ui.update.rememberReleasePageOpener
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** 홈 목록의 테스트 태그. 테스트가 아래 항목까지 내려 볼 때 쓴다. */
const val HOME_LIST_TAG = "homeList"

/** 홈에서 일어나는 일. 화면 상태([HomeViewModel])와 화면 이동이 나눠 맡는다. */
data class HomeActions(
    val onStartRoutine: (Long) -> Unit = {},
    val onStartEmpty: () -> Unit = {},
    val onResume: (Long) -> Unit = {},
    val onPin: (Long) -> Unit = {},
    val onUnpin: () -> Unit = {},
    val onEditRoutine: (Long) -> Unit = {},
    val onDeleteRequest: (Long) -> Unit = {},
    val onDeleteConfirm: () -> Unit = {},
    val onNewRoutine: () -> Unit = {},
    val onReorder: (List<Long>) -> Unit = {},
    val onPromptResume: () -> Unit = {},
    val onPromptFinishAndStart: () -> Unit = {},
    val onDismissDialog: () -> Unit = {},
    val onOpenHistory: () -> Unit = {},
    /** "이 버전 건너뛰기"(UPD-05). */
    val onSkipUpdate: (String) -> Unit = {},
    /** 새 기능 카드의 닫기(WN-02). */
    val onDismissWhatsNew: () -> Unit = {},
)

/**
 * [HomeViewModel]의 상태로 [HomeScreen]을 그린다. 시작한 운동은 [onOpenWorkout]으로,
 * "새 루틴"으로 만든 루틴과 메뉴의 "편집"은 [onOpenRoutine]으로 연다.
 */
@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    onOpenWorkout: (Long) -> Unit,
    onOpenRoutine: (routineId: Long, isNew: Boolean) -> Unit,
    onOpenHistory: () -> Unit = {},
    now: Instant = Instant.now(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnOpen by rememberUpdatedState(onOpenWorkout)
    // 루틴 편집에 다녀오는 동안(프로세스가 다시 만들어져도) 남아야 해서 저장한다.
    var createdRoutineId by rememberSaveable { mutableStateOf<Long?>(null) }
    var revealRoutineId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(viewModel) {
        // 새 루틴을 만들고 돌아왔다. 버리지 않고 남은 루틴이면 그 행을 보인다(#211).
        val created = createdRoutineId ?: return@LaunchedEffect
        createdRoutineId = null
        if (viewModel.hasRoutine(created)) revealRoutineId = created
    }
    LaunchedEffect(viewModel) {
        // 홈이 화면에 들어올 때마다(다른 화면에서 돌아올 때도) 다시 그려지며 여기를 지난다. 떠나는 동작을 다시 받는다(#103).
        viewModel.onShown()
        viewModel.openWorkout.collect { currentOnOpen(it) }
    }
    HomeScreen(
        state = state,
        now = now,
        today = now.atZone(ZoneId.systemDefault()).toLocalDate(),
        actions = HomeActions(
            onStartRoutine = viewModel::onStartRoutine,
            onStartEmpty = viewModel::onStartEmpty,
            onResume = viewModel::onResume,
            onPin = viewModel::onPin,
            onUnpin = viewModel::onUnpin,
            onEditRoutine = { onOpenRoutine(it, false) },
            onDeleteRequest = viewModel::onDeleteRequest,
            onDeleteConfirm = viewModel::onDeleteConfirm,
            onNewRoutine = {
                viewModel.createRoutine { id ->
                    createdRoutineId = id
                    onOpenRoutine(id, true)
                }
            },
            onReorder = viewModel::reorder,
            onPromptResume = viewModel::onPromptResume,
            onPromptFinishAndStart = viewModel::onPromptFinishAndStart,
            onDismissDialog = viewModel::dismissDialog,
            onOpenHistory = onOpenHistory,
            onSkipUpdate = viewModel::skipUpdate,
            onDismissWhatsNew = viewModel::dismissWhatsNew,
        ),
        revealRoutineId = revealRoutineId,
        onRevealed = { revealRoutineId = null },
    )
}

/**
 * 홈(docs/DESIGN.md "홈"). 날짜와 빈 운동, 다음 루틴 면, 통계, 내 루틴 순서다.
 * 하단 내비게이션은 화면 이동(`NextSetNavDisplay`)이 붙인다.
 *
 * - 루틴이 없으면 카드와 목록 자리에 "아직 루틴이 없어요."와 "루틴 만들기"를 보인다.
 * - "내 루틴"에는 맨 위 카드의 루틴까지 모든 루틴을 보인다(HOME-04). 루틴이 하나뿐이면 순서 편집만 숨긴다.
 * - "순서 편집"을 누르면 행이 순서 편집 상태가 된다(RTN-05).
 *
 * @param revealRoutineId 목록에서 보이는 자리까지 움직일 루틴. 방금 만든 루틴이다(#211). 움직인 뒤 [onRevealed]를 부른다.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    now: Instant,
    today: LocalDate,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    initialReordering: Boolean = false,
    initialUpdateDialog: Boolean = false,
    revealRoutineId: Long? = null,
    onRevealed: () -> Unit = {},
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    var reordering by rememberSaveable { mutableStateOf(initialReordering) }
    var updateDialog by rememberSaveable { mutableStateOf(initialUpdateDialog) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val openReleasePage = rememberReleasePageOpener()
    val openLinkFailed = stringResource(R.string.settings_open_link_failed)
    // 루틴이 둘보다 적어지면 순서 편집을 끝낸다.
    if (reordering && state.routines.size < 2) reordering = false
    Scaffold(
        modifier = modifier.fillMaxSize().statusBarsPadding(),
        containerColor = colors.bg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        if (state.loading) return@Scaffold
        val order = rememberDragOrder(state.routines)
        val listState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
            moveByKey(order, { it.routine.id }, from, to)
        }
        RevealRoutine(revealRoutineId, state, listState, onRevealed)
        val menuLabels = MenuLabels(
            pin = stringResource(R.string.home_pin),
            edit = stringResource(R.string.home_edit),
            delete = stringResource(R.string.action_delete),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .testTag(HOME_LIST_TAG),
        ) {
            state.whatsNew?.let { version ->
                item(key = "whatsNew") {
                    WhatsNewCardFor(
                        version = version,
                        onClose = actions.onDismissWhatsNew,
                        onMore = { if (!openReleasePage(version)) scope.launch { snackbarHostState.showSnackbar(openLinkFailed) } },
                        modifier = Modifier.padding(start = spacing.lg, end = spacing.lg, top = spacing.sm),
                    )
                }
            }
            state.update?.let { version ->
                item(key = "update") {
                    UpdateNotice(
                        version = version,
                        onClick = { updateDialog = true },
                        modifier = Modifier.padding(start = spacing.lg, end = spacing.lg, top = spacing.sm),
                    )
                }
            }
            item(key = "date") { HomeDateHeader(today, actions.onStartEmpty) }
            item(key = "top") {
                TopItem(state, now, today, actions, menuLabels)
            }
            state.stats?.let { stats ->
                item(key = "stats") { HomeStatsContent(stats, today, actions.onOpenHistory) }
            }
            if (state.routines.isNotEmpty()) {
                item(key = "header") {
                    ListHeader(
                        reordering = reordering,
                        canReorder = state.routines.size >= 2,
                        onToggle = { reordering = !reordering },
                        onNew = actions.onNewRoutine,
                    )
                }
            }
            if (reordering) {
                val routines = order.value
                items(routines, key = { it.routine.id }) { routine ->
                    val index = routines.indexOf(routine)
                    ReorderableItem(reorderState, key = routine.routine.id) { isDragging ->
                        ReorderableRow(
                            modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs).clip(NextSetTheme.radius.row),
                            containerColor = colors.surface,
                            draggingColor = colors.surface2,
                            title = routine.routine.name,
                            caption = null,
                            onClick = { actions.onEditRoutine(routine.routine.id) },
                            onClickLabel = stringResource(R.string.routine_edit_action),
                            canMoveUp = index > 0,
                            canMoveDown = index < routines.lastIndex,
                            onMove = { offset ->
                                routines.map { it.routine.id }.moved(index, offset)?.let(actions.onReorder)
                            },
                            onDragStopped = { actions.onReorder(order.value.map { it.routine.id }) },
                            isDragging = isDragging,
                            trailing = {
                                IconButton(
                                    onClick = { actions.onDeleteRequest(routine.routine.id) },
                                    modifier = Modifier.size(NextSetTheme.sizes.minTouchTarget),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_delete),
                                        contentDescription = stringResource(R.string.home_routine_delete, routine.routine.name),
                                        tint = colors.text2,
                                    )
                                }
                            },
                        )
                    }
                }
            } else {
                items(state.routines, key = { it.routine.id }) { routine ->
                    Column {
                        RoutineRow(
                            modifier = Modifier.padding(horizontal = spacing.lg),
                            routine = routine,
                            today = today,
                            onStart = { actions.onStartRoutine(routine.routine.id) },
                            menu = rowMenu(routine.routine.id, actions, menuLabels),
                        )
                        Spacer(Modifier.height(spacing.sm))
                    }
                }
            }
            item(key = "bottom") { Spacer(Modifier.height(spacing.lg)) }
        }
    }
    HomeDialogs(state.dialog, actions)
    val update = state.update
    if (updateDialog && update != null) {
        UpdateDialog(
            version = update,
            onOpen = {
                updateDialog = false
                if (!openReleasePage(update)) scope.launch { snackbarHostState.showSnackbar(openLinkFailed) }
            },
            onDismiss = { updateDialog = false },
            onSkip = {
                updateDialog = false
                actions.onSkipUpdate(update)
            },
        )
    }
}

/** [HomeScreen] 목록에서 루틴 행의 자리. 그 앞의 항목은 날짜, 맨 위 카드, 구역 머리와 있을 때만 보이는 안내 둘, 통계다. */
private fun HomeUiState.listIndexOf(routineId: Long): Int? {
    val position = routines.indexOfFirst { it.routine.id == routineId }
    if (position < 0) return null
    return 3 + listOfNotNull(whatsNew, update, stats).size + position
}

/** [routineId]의 행이 다 보이지 않으면 보이는 자리까지 목록을 움직인다. 목록에 아직 없으면 들어올 때까지 기다린다. */
@Composable
private fun RevealRoutine(routineId: Long?, state: HomeUiState, listState: LazyListState, onRevealed: () -> Unit) {
    val index = routineId?.let(state::listIndexOf) ?: return
    val currentIndex by rememberUpdatedState(index)
    val currentOnRevealed by rememberUpdatedState(onRevealed)
    LaunchedEffect(routineId) {
        // 돌아온 첫 프레임에는 아직 배치가 없다. 배치된 뒤에 보이는지 잰다.
        withFrameNanos {}
        withFrameNanos {}
        val visible = listState.layoutInfo.visibleItemsInfo.any { item ->
            item.index == currentIndex && item.offset >= 0 && item.offset + item.size <= listState.layoutInfo.viewportEndOffset
        }
        if (!visible) listState.animateScrollToItem(currentIndex)
        currentOnRevealed()
    }
}

private data class MenuLabels(val pin: String, val edit: String, val delete: String)

/** 제목 대신 오늘 날짜와 빈 운동의 입구를 둔다. */
@Composable
private fun HomeDateHeader(today: LocalDate, onStartEmpty: () -> Unit) {
    val spacing = NextSetTheme.spacing
    val colors = NextSetTheme.colors
    val weekday = stringArrayResource(R.array.weekdays_short)[today.dayOfWeek.value - 1]
    Row(Modifier.fillMaxWidth().padding(spacing.lg), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.home_weekday, weekday), style = NextSetTheme.typography.headline, color = colors.text)
            Text(stringResource(R.string.home_date, today.monthValue, today.dayOfMonth), style = NextSetTheme.typography.caption, color = colors.text2)
        }
        OutlinedButton(onStartEmpty, Modifier.heightIn(min = NextSetTheme.sizes.minTouchTarget),
            shape = NextSetTheme.radius.full, border = BorderStroke(androidx.compose.ui.unit.Dp(1f), colors.text3),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.text)) {
            Text(stringResource(R.string.home_start_empty), style = NextSetTheme.typography.bodyStrong)
        }
    }
}

private fun rowMenu(routineId: Long, actions: HomeActions, labels: MenuLabels) = listOf(
    MenuAction(labels.pin) { actions.onPin(routineId) },
    MenuAction(labels.edit) { actions.onEditRoutine(routineId) },
    MenuAction(labels.delete) { actions.onDeleteRequest(routineId) },
)

/** 맨 위 자리. 이어서 하기 카드, 다음 차례 카드, 빈 상태 가운데 하나다. */
@Composable
private fun TopItem(state: HomeUiState, now: Instant, today: LocalDate, actions: HomeActions, labels: MenuLabels) {
    val spacing = NextSetTheme.spacing
    val cardModifier = Modifier.padding(start = spacing.lg, end = spacing.lg, top = spacing.sm, bottom = spacing.xl)
    val inProgress = state.inProgress
    val top = state.top
    when {
        inProgress != null -> ResumeCard(
            workout = inProgress,
            now = now,
            onResume = { actions.onResume(inProgress.workoutId) },
            modifier = cardModifier,
        )
        top != null -> NextRoutineCard(
            routine = top,
            pinned = state.topPinned,
            today = today,
            onStart = { actions.onStartRoutine(top.routine.id) },
            onUnpin = actions.onUnpin,
            menu = listOf(
                MenuAction(labels.edit) { actions.onEditRoutine(top.routine.id) },
                MenuAction(labels.delete) { actions.onDeleteRequest(top.routine.id) },
            ),
            modifier = cardModifier,
        )
        else -> EmptyState(onCreate = actions.onNewRoutine)
    }
}

/** 루틴이 없을 때. 한 문장과 버튼 하나(docs/DESIGN.md "문구"의 빈 상태). */
@Composable
private fun EmptyState(onCreate: () -> Unit) {
    val spacing = NextSetTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.home_empty),
            style = NextSetTheme.typography.body,
            color = NextSetTheme.colors.text2,
            textAlign = TextAlign.Center,
        )
        PrimaryButton(text = stringResource(R.string.routine_create), onClick = onCreate)
    }
}

/** 큰 글자에서는 제목과 조작을 두 줄로 나눠 버튼을 읽을 폭을 확보한다. */
@Composable
private fun ListHeader(reordering: Boolean, canReorder: Boolean, onToggle: () -> Unit, onNew: () -> Unit) {
    val spacing = NextSetTheme.spacing
    val large = LocalDensity.current.fontScale >= 1.3f
    Column(Modifier.fillMaxWidth().padding(start = spacing.lg, end = spacing.sm, top = spacing.sm)) {
        if (large) Text(
            stringResource(R.string.home_other_routines), style = NextSetTheme.typography.heading,
            color = NextSetTheme.colors.text, modifier = Modifier.semantics { heading() },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!large) Text(
                text = stringResource(R.string.home_other_routines),
                style = NextSetTheme.typography.heading,
                color = NextSetTheme.colors.text,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (canReorder) {
                HomeTextButton(
                    text = stringResource(if (reordering) R.string.home_reorder_done else R.string.home_reorder),
                    onClick = onToggle,
                )
            }
            HomeTextButton(stringResource(R.string.routine_new), onNew)
        }
    }
}

@Composable
private fun HomeTextButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
        shape = NextSetTheme.radius.full,
    ) {
        Text(text = text, style = NextSetTheme.typography.label)
    }
}

/**
 * 홈의 대화상자. "진행 중인 운동이 있어요."는 docs/DESIGN.md가 하단 시트로 정했지만 `ModalBottomSheet`이
 * Material 3 안정판에서 실험 API라(NF-07) 대화상자로 묻는다. 설정과 루틴 편집이 시트 대신 화면이나 대화상자를 쓴 것과 같다.
 */
@Composable
private fun HomeDialogs(dialog: HomeDialog?, actions: HomeActions) {
    val colors = NextSetTheme.colors
    when (dialog) {
        null -> Unit
        is HomeDialog.InProgress -> AlertDialog(
            onDismissRequest = actions.onDismissDialog,
            title = { InProgressPromptTitle() },
            text = { InProgressPromptText(dialog.workout) },
            confirmButton = { InProgressPromptButtons(actions) },
            containerColor = colors.surface,
            titleContentColor = colors.text,
            textContentColor = colors.text,
        )
        is HomeDialog.DeleteRoutine -> AlertDialog(
            onDismissRequest = actions.onDismissDialog,
            text = { Text(text = stringResource(R.string.routine_delete_confirm), style = NextSetTheme.typography.body) },
            confirmButton = {
                TextButton(
                    onClick = actions.onDeleteConfirm,
                    modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                ) {
                    Text(text = stringResource(R.string.action_delete), style = NextSetTheme.typography.label)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = actions.onDismissDialog,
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

@Composable
internal fun InProgressPromptTitle() {
    Text(text = stringResource(R.string.home_in_progress_title), style = NextSetTheme.typography.heading)
}

/** "가슴 루틴 · 5세트 완료". */
@Composable
internal fun InProgressPromptText(workout: InProgressWorkoutUi) {
    Text(
        text = stringResource(
            R.string.home_in_progress_detail,
            workout.routineName ?: stringResource(R.string.workout_empty_title),
            workout.completedSets,
        ),
        style = NextSetTheme.typography.body,
    )
}

/** 선택 셋을 세로로 놓는다. 채운 버튼이 "이어서 하기"다. */
@Composable
internal fun InProgressPromptButtons(actions: HomeActions) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NextSetTheme.spacing.xs),
    ) {
        PrimaryButton(text = stringResource(R.string.home_resume), onClick = actions.onPromptResume)
        DialogTextButton(stringResource(R.string.home_finish_and_start), actions.onPromptFinishAndStart)
        DialogTextButton(stringResource(R.string.action_cancel), actions.onDismissDialog)
    }
}

@Composable
private fun DialogTextButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = NextSetTheme.sizes.buttonHeight),
        shape = NextSetTheme.radius.full,
    ) {
        Text(text = text, style = NextSetTheme.typography.label, textAlign = TextAlign.Center)
    }
}
