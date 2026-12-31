package io.github.zzunsik.nextset.ui.history

import io.github.zzunsik.nextset.domain.repository.ExerciseRepository
import io.github.zzunsik.nextset.ui.navigation.ExerciseFormKey
import io.github.zzunsik.nextset.ui.navigation.ExerciseHistoryKey

import io.github.zzunsik.nextset.ui.navigation.navigate
import io.github.zzunsik.nextset.ui.navigation.close
import io.github.zzunsik.nextset.ui.navigation.closeTop
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.ui.navigation.CloseEffect
import io.github.zzunsik.nextset.ui.navigation.ExercisePickerKey
import io.github.zzunsik.nextset.ui.navigation.ExercisePickerMode
import io.github.zzunsik.nextset.ui.navigation.HistoryDetailKey
import io.github.zzunsik.nextset.ui.navigation.HistoryKey
import io.github.zzunsik.nextset.ui.navigation.NavResults
import io.github.zzunsik.nextset.ui.navigation.PickerCaller
import io.github.zzunsik.nextset.ui.navigation.ResultEffect
import io.github.zzunsik.nextset.ui.navigation.TopLevelTab
import io.github.zzunsik.nextset.ui.navigation.selectTab
import io.github.zzunsik.nextset.ui.navigation.WorkoutSummaryKey
import io.github.zzunsik.nextset.ui.navigation.pickedExercisesKey
import io.github.zzunsik.nextset.ui.workout.UntouchedRecords
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

/** 기록 수정이 종목 고르기에 넘기는 결과 이름. 기록마다 다르게 한다. */
internal fun historyPickerResultName(workoutId: Long) = "history/$workoutId/add-exercise"

/**
 * 운동 요약, 기록 목록, 기록 상세·수정을 [backStack]에 잇는다(docs/DESIGN.md "이동 구조").
 *
 * - 운동 요약: "확인"과 뒤로 가기 모두 앞 화면(홈)으로 간다. 운동 중 화면은 이미 스택에서 빠졌다.
 * - 기록 목록: 기록 행은 기록 상세를 연다. "지난 운동 적기"는 날짜와 루틴을 고른 뒤 기록 상세를 수정 상태로 연다.
 *   하단 내비게이션의 "기록" 탭이라 상단 바에 뒤로 가기가 없다. "홈으로"는 홈 탭으로 간다.
 * - 기록 상세: 나갈 때(상단 바의 뒤로 가기, 시스템 뒤로 가기) 빈 세트를 정리한 뒤 닫는다. 종목 추가는 종목 고르기를 연다.
 */
fun EntryProviderScope<NavKey>.historyEntries(
    backStack: MutableList<NavKey>,
    results: NavResults,
    workoutRepository: WorkoutRepository,
    routineRepository: RoutineRepository,
    exerciseRepository: ExerciseRepository,
    zone: ZoneId = ZoneId.systemDefault(),
    records: UntouchedRecords? = null,
    /** "지난 운동 적기"로 만든 기록의 상세를 연다. */
    onOpenCreated: (HistoryDetailKey) -> Unit = { backStack.navigate(HistoryKey, it) },
    /** 화면이 받지 않은 뒤로 가기로 맨 위 화면을 닫는다. 종목 고르기에 가려진 화면이 뒤로 가기를 받았을 때 쓴다(#238). */
    closeTop: () -> Unit = { backStack.closeTop() },
) {
    /** [key] 화면이 맨 위에 있을 때만 닫는다. 두 번 불려도 한 화면만 닫힌다. */
    fun close(key: NavKey) {
        backStack.close(key)
    }

    entry<WorkoutSummaryKey> { key ->
        val viewModel = viewModel { WorkoutReportViewModel(workoutRepository, key.workoutId, zone = zone) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        WorkoutSummaryScreen(
            state = state,
            noteText = viewModel.noteText,
            onNoteChange = viewModel::onNoteChange,
            onConfirm = { close(key) },
            onOpenExercise = { id -> backStack.navigate(key, ExerciseHistoryKey(id)) },
        )
    }
    entry<ExerciseHistoryKey> { key ->
        val viewModel = viewModel { ExerciseHistoryViewModel(exerciseRepository, workoutRepository, key.exerciseId, zone = zone) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        // 종목이 지워져 보여 줄 것이 없으면 닫는다.
        LaunchedEffect(state.loading, state.exercise == null) {
            if (!state.loading && state.exercise == null) close(key)
        }
        ExerciseHistoryScreen(
            state = state,
            onBack = { close(key) },
            onEdit = { backStack.navigate(key, ExerciseFormKey(exerciseId = key.exerciseId)) },
            onOpenWorkout = { id -> backStack.navigate(key, HistoryDetailKey(id)) },
        )
    }
    entry<HistoryKey> {
        val viewModel = viewModel { HistoryListViewModel(workoutRepository, routineRepository, zone = zone) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        LaunchedEffect(viewModel) {
            viewModel.openCreated.collect { id -> onOpenCreated(HistoryDetailKey(id, editing = true, isNew = true)) }
        }
        HistoryListScreen(
            state = state,
            actions = HistoryListActions(
                onOpen = { backStack.navigate(HistoryKey, HistoryDetailKey(it)) },
                onAddPast = {
                    val today = LocalDate.now(zone)
                    showDatePicker(context, today, today, zone, viewModel::onDatePicked)
                },
                onAddPastChoice = viewModel::onAddPast,
                onDismissAddPast = viewModel::dismissAddPast,
                // 홈으로 가는 전환 중에는 이 화면이 아직 그려져 있어 또 눌린다. 그사이 홈에서 연 화면을 닫지 않는다(#239).
                onGoHome = { if (backStack.lastOrNull() == HistoryKey) backStack.selectTab(TopLevelTab.Home) },
            ),
        )
    }
    entry<HistoryDetailKey> { key ->
        val viewModel = viewModel {
            WorkoutReportViewModel(workoutRepository, key.workoutId, startEditing = key.editing, isNew = key.isNew, zone = zone, records = records)
        }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val snackbarHostState = remember { SnackbarHostState() }
        val resources = LocalResources.current
        val context = LocalContext.current
        val pickedKey = pickedExercisesKey(historyPickerResultName(key.workoutId))
        results.ResultEffect(pickedKey) { ids ->
            viewModel.onExercisesPicked(ids)
        }
        LaunchedEffect(viewModel) {
            viewModel.events.collect { event ->
                when (event) {
                    ReportEvent.Deleted -> close(key)
                    ReportEvent.SetDeleted -> launch {
                        val result = snackbarHostState.showSnackbar(
                            message = resources.getString(R.string.set_deleted),
                            actionLabel = resources.getString(R.string.action_undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) viewModel.onUndoDelete()
                    }
                }
            }
        }
        // 다른 곳에서 지워져 기록이 없어졌으면 닫는다.
        LaunchedEffect(state.loading, state.report == null) {
            if (!state.loading && state.report == null) close(key)
        }
        viewModel.closeRequest.CloseEffect(key, backStack)
        // 이 화면이 맨 위일 때만 불린다([PickerCaller]). 고른 종목을 아직 꺼내지 않았으면 먼저 더한다(#236). 루틴 편집과 같다(#233).
        val leave = {
            results.take(pickedKey)?.let(viewModel::onExercisesPicked)
            viewModel.leave()
        }
        val open = { next: NavKey -> if (!viewModel.isClosing && backStack.navigate(key, next)) viewModel.onOpened() }
        PickerCaller(key, backStack, results, closeTop, onLeave = leave) { onBack ->
            HistoryDetailScreen(
                state = state,
                noteText = viewModel.noteText,
                today = LocalDate.now(zone),
                zone = zone,
                snackbarHostState = snackbarHostState,
                actions = HistoryDetailActions(
                    onBack = onBack,
                    onEditToggle = viewModel::onEditToggle,
                    onDeleteRequest = viewModel::onDeleteRequest,
                    onDeleteConfirm = viewModel::onDeleteConfirm,
                    onDismissDialog = viewModel::dismissDialog,
                    onPickDate = {
                        state.report?.let { report ->
                            val today = LocalDate.now(zone)
                            showDatePicker(context, report.startedAt.atZone(zone).toLocalDate(), today, zone, viewModel::onDateChange)
                        }
                    },
                    onPickTime = {
                        state.report?.let { report ->
                            showTimePicker(context, report.startedAt.atZone(zone).toLocalTime(), viewModel::onStartTimeChange)
                        }
                    },
                    onMinutesClick = viewModel::onMinutesClick,
                    onNumberPadKey = viewModel::onNumberPadKey,
                    onAddExercise = {
                        open(ExercisePickerKey(ExercisePickerMode.Pick, historyPickerResultName(key.workoutId)))
                    },
                    onRemoveExerciseConfirm = viewModel::onRemoveExerciseConfirm,
                    onExerciseNoteChange = viewModel::onExerciseNoteChange,
                    onNoteChange = viewModel::onNoteChange,
                    edit = ReportEditActions(
                        onFieldClick = viewModel::onFieldClick,
                        onAddSet = viewModel::onAddSet,
                        onDeleteSet = viewModel::onDeleteSet,
                        onDeleteLastSet = viewModel::onDeleteLastSet,
                        onExerciseNote = viewModel::onExerciseNoteRequest,
                        onRemoveExercise = viewModel::onRemoveExerciseRequest,
                        onOpenExercise = { id -> open(ExerciseHistoryKey(id)) },
                    ),
                ),
            )
        }
    }
}
