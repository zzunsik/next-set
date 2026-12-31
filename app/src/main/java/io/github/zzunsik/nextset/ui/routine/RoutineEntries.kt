package io.github.zzunsik.nextset.ui.routine

import io.github.zzunsik.nextset.ui.navigation.navigate
import io.github.zzunsik.nextset.ui.navigation.hasRoutineEdit
import io.github.zzunsik.nextset.ui.navigation.close
import io.github.zzunsik.nextset.ui.navigation.closeTop
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.repository.ExerciseRepository
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.ui.navigation.CloseEffect
import io.github.zzunsik.nextset.ui.navigation.ExercisePickerKey
import io.github.zzunsik.nextset.ui.navigation.ExercisePickerMode
import io.github.zzunsik.nextset.ui.navigation.NavResults
import io.github.zzunsik.nextset.ui.navigation.PickerCaller
import io.github.zzunsik.nextset.ui.navigation.ResultEffect
import io.github.zzunsik.nextset.ui.navigation.ResultKey
import io.github.zzunsik.nextset.ui.navigation.RoutineEditKey
import io.github.zzunsik.nextset.ui.navigation.RoutineExerciseKey
import io.github.zzunsik.nextset.ui.navigation.RoutineListKey
import io.github.zzunsik.nextset.ui.navigation.pickedExercisesKey
import kotlinx.coroutines.launch

/** 루틴 편집이 종목 고르기에 넘기는 결과 이름. 루틴마다 다르게 한다. */
internal fun routinePickerResultName(routineId: Long) = "routine-edit/$routineId/picked"

/** 종목 설정에서 뺀 종목을 루틴 편집에 돌려주는 키. */
internal fun removedRoutineExerciseKey(routineId: Long) = ResultKey<RemovedRoutineExercise>("routine-edit/$routineId/removed")

/**
 * 루틴 화면(하단 내비게이션의 "루틴" 탭), 루틴 편집, 종목 설정을 [backStack]에 잇는다.
 * 루틴 편집은 홈의 "새 루틴"과 메뉴의 "편집", 루틴 화면의 행과 메뉴의 "편집", "새 루틴"이 연다. 뒤로 가면 연 화면으로 돌아간다.
 *
 * - 루틴 편집의 "종목 추가"는 종목 고르기를 고르기로 열고, 고른 종목을 [NavResults]로 받아 루틴 끝에 더한다.
 *   새로 더한 첫 종목 행이 펼쳐져 세트 수와 목표, 휴식 시간을 바로 정한다.
 * - 종목 설정의 "루틴에서 빼기"는 뺀 종목을 루틴 편집에 돌려주고, 루틴 편집이 "되돌리기"가 있는 알림 줄을 보인다.
 * - 루틴 편집을 나갈 때(상단 바의 뒤로 가기, 시스템 뒤로 가기)는 앞서 고친 내용을 저장한 뒤 닫는다.
 *   이름도 종목도 없는 새 루틴은 이때 버린다.
 */
fun EntryProviderScope<NavKey>.routineEntries(
    backStack: MutableList<NavKey>,
    results: NavResults,
    routineRepository: RoutineRepository,
    exerciseRepository: ExerciseRepository,
    settingsRepository: SettingsRepository,
    edits: NewRoutineEdits,
    /** 화면이 받지 않은 뒤로 가기로 맨 위 화면을 닫는다. 종목 고르기에 가려진 화면이 뒤로 가기를 받았을 때 쓴다(#238). */
    closeTop: () -> Unit = { backStack.closeTop() },
) {
    /** [key] 화면이 맨 위에 있을 때만 닫는다. 두 번 불려도 한 화면만 닫힌다. */
    fun close(key: NavKey) {
        backStack.close(key)
    }

    entry<RoutineListKey> {
        val newRoutineName = stringResource(R.string.routine_new)
        val viewModel = viewModel { RoutineListViewModel(routineRepository, settingsRepository, newRoutineName) }
        RoutineListRoute(
            viewModel = viewModel,
            onOpenRoutine = { id, isNew -> backStack.navigate(RoutineListKey, RoutineEditKey(id, isNew)) },
            isRoutineOpen = backStack::hasRoutineEdit,
            isOnTop = { backStack.lastOrNull() == RoutineListKey },
            awaitEdits = edits::awaitWritten,
        )
    }
    entry<RoutineEditKey> { key ->
        val newRoutineName = stringResource(R.string.routine_new)
        val viewModel = viewModel {
            RoutineEditViewModel(routineRepository, key.routineId, key.isNew, newRoutineName, exerciseRepository, settingsRepository, edits)
        }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        // 알림 줄 문구. 뺀 종목 이름은 돌아온 값에서 채운다.
        val removedMessage = stringResource(R.string.routine_exercise_removed)
        val undoLabel = stringResource(R.string.action_undo)
        val pickedKey = pickedExercisesKey(routinePickerResultName(key.routineId))
        results.ResultEffect(pickedKey) { ids -> viewModel.addExercises(ids) }
        results.ResultEffect(removedRoutineExerciseKey(key.routineId)) { removed ->
            scope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = removedMessage.format(removed.exerciseName),
                    actionLabel = undoLabel,
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) viewModel.restore(removed)
            }
        }
        viewModel.closeRequest.CloseEffect { close(key) }
        // 편집이 맨 위일 때만 불린다([PickerCaller]). 고른 종목을 아직 꺼내지 않았으면 먼저 더한다(#233).
        val leave = {
            results.take(pickedKey)?.let(viewModel::addExercises)
            viewModel.leave()
        }
        // 뒤로 간 뒤 저장을 기다리는 사이에 다른 화면을 열면 나가기를 취소하고, 루틴을 버리기 시작했으면 열지 않는다(#244).
        // 그러지 않으면 열린 화면 밑에 이미 버린 루틴의 편집이 남는다.
        val open = { next: NavKey ->
            if (!viewModel.isClosing && backStack.navigate(key, next)) viewModel.onOpened()
        }
        PickerCaller(key, backStack, results, closeTop, onLeave = leave) { onBack ->
            RoutineEditScreen(
                // 이름 칸은 화면 상태가 아니라 화면 상태 객체의 Compose 상태를 바로 읽는다(RoutineEditViewModel.nameText).
                state = state.copy(name = viewModel.nameText),
                onBack = onBack,
                onNameChange = viewModel::onNameChange,
                onAddExercise = {
                    open(ExercisePickerKey(ExercisePickerMode.Pick, routinePickerResultName(key.routineId)))
                },
                onOpenExercise = {
                    viewModel.onOpenExercise(it.id)
                    open(RoutineExerciseKey(key.routineId, it.id))
                },
                onReorder = viewModel::reorder,
                onDelete = viewModel::delete,
                snackbarHostState = snackbarHostState,
                onToggleExercise = viewModel::onToggleExercise,
                onSetCountChange = viewModel::onSetCountChange,
                onFieldClick = viewModel::onFieldClick,
                onNumberPadKey = viewModel::onNumberPadKey,
                onRestChange = viewModel::onRestChange,
            )
        }
    }
    entry<RoutineExerciseKey> { key ->
        val viewModel = viewModel {
            RoutineExerciseViewModel(
                routineRepository,
                exerciseRepository,
                settingsRepository,
                key.routineId,
                key.routineExerciseId,
            )
        }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        viewModel.closeRequest.CloseEffect { removed ->
            results.put(removedRoutineExerciseKey(key.routineId), removed)
            close(key)
        }
        RoutineExerciseScreen(
            state = state,
            onBack = { close(key) },
            onSetCountChange = viewModel::onSetCountChange,
            onFieldClick = viewModel::onFieldClick,
            onNumberPadKey = viewModel::onNumberPadKey,
            onRestChange = viewModel::onRestChange,
            onRemove = viewModel::remove,
        )
    }
}
