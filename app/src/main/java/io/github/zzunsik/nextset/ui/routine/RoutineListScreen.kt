package io.github.zzunsik.nextset.ui.routine

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.home.HomeRoutineUi
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import java.time.LocalDate
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** 루틴 목록의 테스트 태그. 테스트가 아래 항목까지 내려 볼 때 쓴다. */
const val ROUTINE_LIST_TAG = "routineList"

/** 루틴 화면에서 일어나는 일. 화면 상태([RoutineListViewModel])와 화면 이동이 나눠 맡는다. */
data class RoutineListActions(
    val onEdit: (Long) -> Unit = {},
    val onNew: () -> Unit = {},
    val onPin: (Long) -> Unit = {},
    val onUnpin: () -> Unit = {},
    val onReorder: (List<Long>) -> Unit = {},
    val onDeleteRequest: (Long) -> Unit = {},
    val onDeleteConfirm: () -> Unit = {},
    val onDeleteDismiss: () -> Unit = {},
)

/**
 * [RoutineListViewModel]의 상태로 [RoutineListScreen]을 그린다. 루틴 편집은 [onOpenRoutine]으로 열고, 열었는지를 돌려받는다.
 * [isRoutineOpen]은 그 루틴의 편집이 이미 열려 있는지다. [isOnTop]은 루틴 화면이 뒤로 가기 스택의 맨 위인지다. 누를 때마다 묻는다.
 * [awaitEdits]는 닫힌 루틴 편집이 저장과 버리기를 마칠 때까지 기다린다.
 */
@Composable
fun RoutineListRoute(
    viewModel: RoutineListViewModel,
    onOpenRoutine: (routineId: Long, isNew: Boolean) -> Boolean,
    isRoutineOpen: (Long) -> Boolean,
    isOnTop: () -> Boolean,
    awaitEdits: suspend () -> Unit,
) {
    val latest by viewModel.uiState.collectAsStateWithLifecycle()
    val reveal = rememberNewRoutineReveal(viewModel::hasRoutine)
    val hold = rememberFrontScreenHold<RoutineListUiState>(reveal, isOnTop, awaitEdits, viewModel::hasRoutine)
    val state = hold.held?.copy(deletingId = latest.deletingId) ?: latest
    // 루틴 편집에서 돌아올 때도 다시 그려지며 여기를 지난다.
    LaunchedEffect(viewModel) { viewModel.onShown() }
    RoutineListScreen(
        state = state,
        today = LocalDate.now(),
        actions = RoutineListActions(
            onEdit = { onOpenRoutine(it, false) },
            onNew = {
                if (isOnTop()) viewModel.onTappedOnTop()
                hold.create(latest, viewModel::createRoutine) { id -> reveal.open(id, isRoutineOpen) { onOpenRoutine(id, true) } }
            },
            onPin = viewModel::onPin,
            onUnpin = viewModel::onUnpin,
            onReorder = viewModel::reorder,
            onDeleteRequest = viewModel::onDeleteRequest,
            onDeleteConfirm = viewModel::onDeleteConfirm,
            onDeleteDismiss = viewModel::onDeleteDismiss,
        ),
        revealRoutineId = reveal.routineId,
        onRevealed = reveal::onRevealed,
    )
}

/**
 * 루틴(docs/DESIGN.md "루틴", RTN-06). 루틴을 만들고 순서를 바꾸고 고치고 지운다. 운동은 시작하지 않는다.
 * 하단 내비게이션은 화면 이동(`NextSetNavDisplay`)이 붙인다.
 *
 * - 머리(제목, "순서 편집", "새 루틴")는 목록을 내려도 자리에 남는다. 루틴이 하나면 "순서 편집"을, 없으면 두 버튼을 모두 뺀다.
 * - "순서 편집"을 누르면 행이 순서 편집 상태가 된다(RTN-05). 루틴 편집에 다녀와도 남고, 다른 탭으로 가면 풀린다.
 *
 * @param revealRoutineId 목록에서 보이는 자리까지 움직일 루틴. 방금 만든 루틴이다(#211). 움직인 뒤 [onRevealed]를 부른다.
 */
@Composable
fun RoutineListScreen(
    state: RoutineListUiState,
    today: LocalDate,
    actions: RoutineListActions,
    modifier: Modifier = Modifier,
    initialReordering: Boolean = false,
    revealRoutineId: Long? = null,
    onRevealed: () -> Unit = {},
) {
    val spacing = NextSetTheme.spacing
    var reordering by rememberSaveable { mutableStateOf(initialReordering) }
    val canReorder = state.routines.size >= 2
    // 루틴이 둘보다 적어지면 순서 편집을 끝낸다. 아직 읽는 중이면 몇 개인지 모르므로 그대로 둔다.
    if (reordering && !state.loading && !canReorder) reordering = false
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NextSetTheme.colors.bg)
            .statusBarsPadding(),
    ) {
        RoutineListHeader(
            title = stringResource(R.string.routine_list_title),
            titleStyle = NextSetTheme.typography.title,
            modifier = Modifier.padding(start = spacing.lg, end = spacing.xs),
        ) {
            if (canReorder) {
                RoutineListButton(
                    text = stringResource(if (reordering) R.string.home_reorder_done else R.string.home_reorder),
                    onClick = { reordering = !reordering },
                )
            }
            if (state.routines.isNotEmpty()) RoutineListButton(stringResource(R.string.routine_new), actions.onNew)
        }
        when {
            state.loading -> Unit
            state.routines.isEmpty() -> NoRoutines(onCreate = actions.onNew)
            else -> RoutineList(state, today, actions, reordering, revealRoutineId, onRevealed)
        }
    }
    if (state.deletingId != null) {
        DeleteRoutineDialog(onConfirm = actions.onDeleteConfirm, onDismiss = actions.onDeleteDismiss)
    }
}

@Composable
private fun RoutineList(
    state: RoutineListUiState,
    today: LocalDate,
    actions: RoutineListActions,
    reordering: Boolean,
    revealRoutineId: Long?,
    onRevealed: () -> Unit,
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    val order = rememberDragOrder(state.routines)
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        moveByKey(order, { it.routine.id }, from, to)
    }
    // 목록에는 루틴 행만 있어 루틴의 순서가 곧 자리다.
    val revealIndex = state.routines.indexOfFirst { it.routine.id == revealRoutineId }.takeIf { it >= 0 }
    RevealRoutine(revealRoutineId, revealIndex, listState, onRevealed)
    val editLabel = stringResource(R.string.routine_edit_action)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag(ROUTINE_LIST_TAG),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.sm, bottom = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        if (reordering) {
            val routines = order.value
            itemsIndexed(routines, key = { _, it -> it.routine.id }) { index, item ->
                val routine = item.routine
                ReorderableItem(reorderState, key = routine.id) { isDragging ->
                    ReorderableRow(
                        modifier = Modifier.clip(NextSetTheme.radius.row),
                        containerColor = colors.surface,
                        draggingColor = colors.surface2,
                        title = routine.name,
                        caption = null,
                        onClick = { actions.onEdit(routine.id) },
                        onClickLabel = editLabel,
                        canMoveUp = index > 0,
                        canMoveDown = index < routines.lastIndex,
                        onMove = { offset -> routines.map { it.routine.id }.moved(index, offset)?.let(actions.onReorder) },
                        onDragStopped = { actions.onReorder(order.value.map { it.routine.id }) },
                        isDragging = isDragging,
                        trailing = {
                            IconButton(
                                onClick = { actions.onDeleteRequest(routine.id) },
                                modifier = Modifier.size(NextSetTheme.sizes.minTouchTarget),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = stringResource(R.string.home_routine_delete, routine.name),
                                    tint = colors.text2,
                                )
                            }
                        },
                    )
                }
            }
        } else {
            items(state.routines, key = { it.routine.id }) { ManagedRoutineRow(it, state, today, actions, editLabel) }
        }
    }
}

/** 관리 상태의 행. 누르면 루틴 편집을 연다. 맨 위 루틴이면 홈의 다음 루틴 면과 같은 라벨을 보조 줄 앞에 붙인다. */
@Composable
private fun ManagedRoutineRow(
    routine: HomeRoutineUi,
    state: RoutineListUiState,
    today: LocalDate,
    actions: RoutineListActions,
    editLabel: String,
) {
    val id = routine.routine.id
    val isTop = id == state.topId
    val isPinned = isTop && state.topPinned
    RoutineRow(
        routine = routine,
        today = today,
        onClick = { actions.onEdit(id) },
        onClickLabel = editLabel,
        topLabel = if (isTop) stringResource(if (isPinned) R.string.home_pinned_label else R.string.home_next_label) else null,
        menu = listOf(
            if (isPinned) {
                MenuAction(stringResource(R.string.home_unpin), actions.onUnpin)
            } else {
                MenuAction(stringResource(R.string.home_pin)) { actions.onPin(id) }
            },
            MenuAction(stringResource(R.string.home_edit)) { actions.onEdit(id) },
            MenuAction(stringResource(R.string.action_delete)) { actions.onDeleteRequest(id) },
        ),
    )
}
