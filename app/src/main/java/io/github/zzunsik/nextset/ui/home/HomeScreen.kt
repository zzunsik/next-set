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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.component.PrimaryButton
import io.github.zzunsik.nextset.ui.routine.DeleteRoutineDialog
import io.github.zzunsik.nextset.ui.routine.MenuAction
import io.github.zzunsik.nextset.ui.routine.NoRoutines
import io.github.zzunsik.nextset.ui.routine.RevealRoutine
import io.github.zzunsik.nextset.ui.routine.RoutineListButton
import io.github.zzunsik.nextset.ui.routine.RoutineListHeader
import io.github.zzunsik.nextset.ui.routine.RoutineRow
import io.github.zzunsik.nextset.ui.routine.rememberFrontScreenHold
import io.github.zzunsik.nextset.ui.routine.rememberNewRoutineReveal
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.zzunsik.nextset.domain.rest.WorkoutPause
import androidx.lifecycle.repeatOnLifecycle
import io.github.zzunsik.nextset.ui.workout.FinishTimeDialog
import java.time.Instant
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId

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
    val onPromptResume: () -> Unit = {},
    val onPromptFinishAndStart: () -> Unit = {},
    /** 끝낼 운동의 시간을 골랐다(#255). */
    val onFinishTimeChosen: (end: Instant) -> Unit = {},
    val onDismissDialog: () -> Unit = {},
    /** 이어서 하기 면에 [WorkoutPause] 뒤로 지난 시간이 보인다(#255). */
    val onIdleShown: (WorkoutPause) -> Unit = {},
    val onOpenHistory: () -> Unit = {},
    /** "이 버전 건너뛰기"(UPD-05). */
    val onSkipUpdate: (String) -> Unit = {},
    /** 새 기능 카드의 닫기(WN-02). */
    val onDismissWhatsNew: () -> Unit = {},
)

/**
 * [HomeViewModel]의 상태로 [HomeScreen]을 그린다. 시작한 운동은 [onOpenWorkout]으로,
 * "새 루틴"으로 만든 루틴과 메뉴의 "편집"은 [onOpenRoutine]으로 연다. [onOpenRoutine]은 열었는지를 돌려준다.
 * [isRoutineOpen]은 그 루틴의 편집이 이미 열려 있는지다. [isOnTop]은 홈이 뒤로 가기 스택의 맨 위인지다. 누를 때마다 묻는다.
 * [awaitEdits]는 닫힌 루틴 편집이 저장과 버리기를 마칠 때까지 기다린다.
 * [discardUntouched]는 다른 운동을 시작하기 전에 손대지 않은 진행 중인 운동을 버린다(#251).
 */
@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    onOpenWorkout: (Long) -> Unit,
    onOpenRoutine: (routineId: Long, isNew: Boolean) -> Boolean,
    isRoutineOpen: (Long) -> Boolean,
    isOnTop: () -> Boolean,
    awaitEdits: suspend () -> Unit,
    onOpenHistory: () -> Unit = {},
    clock: () -> Instant = Instant::now,
    discardUntouched: suspend (workoutId: Long) -> Unit,
) {
    val latest by viewModel.uiState.collectAsStateWithLifecycle()
    val now = rememberHomeNow(clock)
    val currentOnOpen by rememberUpdatedState(onOpenWorkout)
    val reveal = rememberNewRoutineReveal(viewModel::hasRoutine)
    val hold = rememberFrontScreenHold<HomeUiState>(reveal, isOnTop, awaitEdits, viewModel::hasRoutine)
    val state = hold.held?.copy(dialog = latest.dialog) ?: latest
    LaunchedEffect(viewModel) {
        // 홈이 화면에 들어올 때마다(다른 화면에서 돌아올 때도) 다시 그려지며 여기를 지난다. 떠나는 동작을 다시 받는다(#103).
        viewModel.onShown()
        viewModel.openWorkout.collect {
            currentOnOpen(it)
            viewModel.onWorkoutOpened()
        }
    }

    /** 홈을 떠나는 버튼을 눌렀다. */
    fun leaveBy(action: () -> Unit) {
        if (isOnTop()) viewModel.onTappedOnTop()
        action()
    }

    HomeScreen(
        state = state,
        now = now,
        today = now.atZone(ZoneId.systemDefault()).toLocalDate(),
        actions = HomeActions(
            onStartRoutine = { leaveBy { viewModel.onStartRoutine(it, discardUntouched) } },
            onStartEmpty = { leaveBy { viewModel.onStartEmpty(discardUntouched) } },
            onResume = viewModel::onResume,
            onPin = viewModel::onPin,
            onUnpin = viewModel::onUnpin,
            onEditRoutine = { onOpenRoutine(it, false) },
            onDeleteRequest = viewModel::onDeleteRequest,
            onDeleteConfirm = viewModel::onDeleteConfirm,
            onNewRoutine = {
                leaveBy {
                    hold.create(latest, viewModel::createRoutine) { id -> reveal.open(id, isRoutineOpen) { onOpenRoutine(id, true) } }
                }
            },
            onPromptResume = viewModel::onPromptResume,
            onPromptFinishAndStart = viewModel::onPromptFinishAndStart,
            onFinishTimeChosen = viewModel::onFinishTimeChosen,
            onDismissDialog = viewModel::dismissDialog,
            onIdleShown = viewModel::onIdleShown,
            onOpenHistory = onOpenHistory,
            onSkipUpdate = viewModel::skipUpdate,
            onDismissWhatsNew = viewModel::dismissWhatsNew,
        ),
        revealRoutineId = reveal.routineId,
        onRevealed = reveal::onRevealed,
    )
}

/** 홈이 보이는 동안 따라가는 지금. 앱을 내렸다가 돌아오면 바로 고쳐 지난 시간이 옛 값으로 남지 않게 한다(#255). */
@Composable
private fun rememberHomeNow(clock: () -> Instant): Instant {
    var now by remember { mutableStateOf(clock()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = clock()
                delay(NOW_REFRESH_MILLIS)
            }
        }
    }
    return now
}

private const val NOW_REFRESH_MILLIS = 10_000L

/**
 * 홈(docs/DESIGN.md "홈"). 날짜와 빈 운동, 다음 루틴 면, 통계, 내 루틴 순서다.
 * 하단 내비게이션은 화면 이동(`NextSetNavDisplay`)이 붙인다.
 *
 * - 루틴이 없으면 카드와 목록 자리에 "아직 루틴이 없어요."와 "루틴 만들기"를 보인다.
 * - "내 루틴"에는 맨 위 카드의 루틴까지 모든 루틴을 보인다(HOME-04). 행을 누르면 시작한다. 순서는 루틴 화면에서 바꾼다(RTN-05, #212).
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
    initialUpdateDialog: Boolean = false,
    revealRoutineId: Long? = null,
    onRevealed: () -> Unit = {},
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    var updateDialog by rememberSaveable { mutableStateOf(initialUpdateDialog) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val openReleasePage = rememberReleasePageOpener()
    val openLinkFailed = stringResource(R.string.settings_open_link_failed)
    Scaffold(
        modifier = modifier.fillMaxSize().statusBarsPadding(),
        containerColor = colors.bg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        if (state.loading) return@Scaffold
        val listState = rememberLazyListState()
        RevealRoutine(revealRoutineId, revealRoutineId?.let(state::listIndexOf), listState, onRevealed)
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
                    RoutineListHeader(
                        title = stringResource(R.string.home_other_routines),
                        titleStyle = NextSetTheme.typography.heading,
                        modifier = Modifier.padding(start = spacing.lg, end = spacing.sm, top = spacing.sm),
                    ) { RoutineListButton(stringResource(R.string.routine_new), actions.onNewRoutine) }
                }
            }
            items(state.routines, key = { it.routine.id }) { routine ->
                val start = { actions.onStartRoutine(routine.routine.id) }
                Column {
                    RoutineRow(
                        modifier = Modifier.padding(horizontal = spacing.lg),
                        routine = routine,
                        today = today,
                        onClick = start,
                        onClickLabel = stringResource(R.string.home_start),
                        onStart = start,
                        menu = rowMenu(routine.routine.id, actions, menuLabels),
                    )
                    Spacer(Modifier.height(spacing.sm))
                }
            }
            item(key = "bottom") { Spacer(Modifier.height(spacing.lg)) }
        }
    }
    HomeDialogs(state.dialog, now, actions)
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

/** 앱이 화면에 있을 때만 보인 것으로 알린다. 앱을 내렸다가 돌아오면 다시 알린다. */
@Composable
private fun IdleShownEffect(pause: WorkoutPause, onShown: (WorkoutPause) -> Unit) {
    val currentOnShown by rememberUpdatedState(onShown)
    LifecycleStartEffect(pause) {
        currentOnShown(pause)
        onStopOrDispose {}
    }
}

/** 맨 위 자리. 이어서 하기 카드, 다음 차례 카드, 빈 상태 가운데 하나다. */
@Composable
private fun TopItem(state: HomeUiState, now: Instant, today: LocalDate, actions: HomeActions, labels: MenuLabels) {
    val spacing = NextSetTheme.spacing
    val cardModifier = Modifier.padding(start = spacing.lg, end = spacing.lg, top = spacing.sm, bottom = spacing.xl)
    val inProgress = state.inProgress
    val top = state.top
    var idleVisible by remember { mutableStateOf(false) }
    val pause = inProgress?.idleSince?.let { WorkoutPause(inProgress.workoutId, it) }
    if (idleVisible && pause != null) IdleShownEffect(pause, actions.onIdleShown)
    when {
        inProgress != null -> ResumeCard(
            workout = inProgress,
            now = now,
            onResume = { actions.onResume(inProgress.workoutId) },
            onIdleVisible = { idleVisible = it },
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
        else -> NoRoutines(onCreate = actions.onNewRoutine)
    }
}

/**
 * 홈의 대화상자. "진행 중인 운동이 있어요."는 docs/DESIGN.md가 하단 시트로 정했지만 `ModalBottomSheet`이
 * Material 3 안정판에서 실험 API라(NF-07) 대화상자로 묻는다. 설정과 루틴 편집이 시트 대신 화면이나 대화상자를 쓴 것과 같다.
 */
@Composable
private fun HomeDialogs(dialog: HomeDialog?, now: Instant, actions: HomeActions) {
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
        is HomeDialog.FinishTime -> FinishTimeDialog(
            startedAt = dialog.startedAt,
            lastCompletedAt = dialog.pause.lastCompletedAt,
            now = now,
            stay = stringResource(R.string.action_cancel),
            onChoose = actions.onFinishTimeChosen,
            onStay = actions.onDismissDialog,
            onDismiss = actions.onDismissDialog,
        )
        is HomeDialog.DeleteRoutine -> DeleteRoutineDialog(onConfirm = actions.onDeleteConfirm, onDismiss = actions.onDismissDialog)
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
