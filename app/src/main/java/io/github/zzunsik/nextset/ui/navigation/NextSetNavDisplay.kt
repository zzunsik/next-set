package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import io.github.zzunsik.nextset.R
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.zzunsik.nextset.domain.repository.BackupRepository
import io.github.zzunsik.nextset.domain.repository.ExerciseRepository
import io.github.zzunsik.nextset.domain.repository.LicenseRepository
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.domain.rest.RestTimer
import io.github.zzunsik.nextset.domain.rest.SetTimer
import io.github.zzunsik.nextset.domain.update.UpdateChecker
import io.github.zzunsik.nextset.ui.exercise.exerciseEntries
import io.github.zzunsik.nextset.ui.history.historyEntries
import io.github.zzunsik.nextset.ui.home.HomeRoute
import io.github.zzunsik.nextset.ui.home.HomeViewModel
import io.github.zzunsik.nextset.ui.workout.UntouchedRecords
import io.github.zzunsik.nextset.ui.workout.workoutEntries
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.zzunsik.nextset.ui.routine.NewRoutineEdits
import io.github.zzunsik.nextset.ui.routine.routineEntries
import io.github.zzunsik.nextset.ui.settings.backupEntries
import io.github.zzunsik.nextset.ui.settings.settingsEntries
import kotlinx.coroutines.flow.first

/**
 * 앱의 화면 이동. 뒤로 가기 스택은 화면 키의 목록이다.
 * 화면을 더할 때는 [NavKeys.kt]에 키를 만들고 [NextSetNavHost]의 entryProvider에 연결한다.
 *
 * 탭 화면(홈, 루틴, 기록, 설정) 아래에는 하단 내비게이션을 붙인다([TopLevelScaffold]). 운동 중과 하위 화면에서는 숨긴다.
 */
@Composable
fun NextSetNavDisplay(
    settingsRepository: SettingsRepository,
    licenseRepository: LicenseRepository,
    exerciseRepository: ExerciseRepository,
    workoutRepository: WorkoutRepository,
    routineRepository: RoutineRepository,
    backupRepository: BackupRepository,
    modifier: Modifier = Modifier,
    restTimer: RestTimer? = null,
    setTimer: SetTimer? = null,
    installedVersionName: String? = null,
    isFreshInstall: Boolean = false,
    updateChecker: UpdateChecker? = null,
    /** 끝내기를 잊은 운동 알리기(#255). 없으면 운동 시간을 묻지 않는다. */
    forgotten: ForgottenWorkoutReminder? = null,
    externalOpen: ExternalOpen? = null,
    onExternalOpenHandled: () -> Unit = {},
) {
    val backStack = rememberNavBackStack(HomeKey)
    val results = remember { NavResults() }
    val newRoutineName = stringResource(R.string.routine_new)
    val routineEdits = viewModel { NewRoutineEdits(routineRepository, newRoutineName, createSavedStateHandle()) }
    val records = viewModel {
        UntouchedRecords(workoutRepository) { id -> restTimer?.state?.value?.workoutId == id || setTimer?.state?.value?.workoutId == id }
    }
    // 화면의 나가기를 거치지 않고 스택에서 빠진 화면. 빈 새 루틴, 빈 새 기록, 손대지 않은 운동을 버린다(#233, #236).
    // 알림이 같은 운동을 다시 열 수 있어, 운동과 기록은 지금 스택에 있으면 남긴다.
    val onRemoved: (List<NavKey>) -> Unit = { keys ->
        routineEdits.onRemoved(keys, results)
        records.onRemoved(keys, results) { backStack }
        // 나가기 전에 닫힌 화면을 다시 열었을 때 저절로 나가지 않게 한다(#238).
        keys.forEach {
            results.take(leaveRequestKey(it))
            results.take(returnedToKey(it))
        }
    }
    // 스택에서 빠진 루틴 편집은 종목 설정에서 뺀 종목을 받지 않는다(#246). 화면이 스스로 닫힌 때도 알아야 해서 스택이 바뀔 때마다 본다.
    val openEditors = backStack.filterIsInstance<RoutineEditKey>().map { it.routineId }.toSet()
    SideEffect { routineEdits.removedExercises.onOpenEditors(openEditors) }
    // 화면이 스스로 닫히지 않고 스택에서 빠지는 뒤로 가기. 화면이 그려진 뒤의 뒤로 가기는 화면이 받는다.
    val goBack: () -> Unit = { backStack.closeTop()?.let { onRemoved(listOf(it)) } }
    // 홈에서 막 연 편집이 그려지기 전의 뒤로 가기는 시스템이 받아 앱을 닫는다. 끝난 액티비티의 스택은 돌아오지 않는다.
    // 회전이나 시스템이 정리한 액티비티는 끝난 것이 아니고 스택이 복원되므로 버리지 않는다.
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (activity?.isFinishing == true) {
            routineEdits.onRemoved(backStack.toList(), results)
            records.onRemoved(backStack.toList(), results) { emptyList() }
        }
    }
    // 막 만든 운동이나 기록을 연다. 저장하는 사이에 뒤로 가거나 다른 화면을 열었거나 앱이 닫히는 중이면 열지 못하므로 비었을 때 버린다(#236).
    val openOrDiscard: (NavKey, NavKey) -> Unit = { from, key ->
        if (activity?.isFinishing == true) {
            records.onRemoved(listOf(key), results) { emptyList() }
        } else if (!backStack.navigate(from, key)) {
            records.onRemoved(listOf(key), results) { backStack }
        }
    }
    // 알림에서 연 운동 중 화면이 끝내기 물음을 이어 갈 운동(#171). 그 화면이 읽고 비운다. 값이 아니라 상태 객체를 넘긴다:
    // 화면이 이미 맨 위면 Navigation3가 그 화면을 새 인자로 다시 그리지 않아, 화면 안에서 읽어야 바뀐 것을 본다.
    val finishRequest = rememberSaveable { mutableStateOf<Long?>(null) }
    // 끝내기를 잊은 운동의 알림에서 연 운동(#255). 화면이 이미 맨 위면 알림을 누른 것을 이것으로만 안다.
    val finishTimeRequest = rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(externalOpen) {
        when (val open = externalOpen ?: return@LaunchedEffect) {
            is ExternalOpen.Summary -> onRemoved(backStack.openFromOutside(WorkoutSummaryKey(open.workoutId)))
            is ExternalOpen.FinishWorkout -> {
                onRemoved(backStack.openFromOutside(WorkoutKey(open.workoutId)))
                finishRequest.value = open.workoutId
            }
            is ExternalOpen.ChooseFinishTime -> {
                // 알림을 누르기 전에 운동을 끝냈거나 지웠을 수 있다.
                val workout = workoutRepository.observeWorkout(open.workoutId).first()
                val key = when {
                    workout == null -> HomeKey
                    workout.isInProgress -> WorkoutKey(open.workoutId)
                    else -> WorkoutSummaryKey(open.workoutId)
                }
                onRemoved(backStack.openFromOutside(key))
                if (key is WorkoutKey) finishTimeRequest.value = open.workoutId
            }
        }
        onExternalOpenHandled()
    }
    val entries: EntryProviderScope<NavKey>.() -> Unit = {
        entry<HomeKey> {
            val viewModel = viewModel {
                HomeViewModel(workoutRepository, routineRepository, settingsRepository, newRoutineName, installedVersionName = installedVersionName, isFreshInstall = isFreshInstall, forgotten = forgotten)
            }
            HomeRoute(
                viewModel = viewModel,
                onOpenWorkout = { openOrDiscard(HomeKey, WorkoutKey(it)) },
                onOpenRoutine = { id, isNew -> backStack.navigate(HomeKey, RoutineEditKey(id, isNew)) },
                isRoutineOpen = backStack::hasRoutineEdit,
                isOnTop = { backStack.lastOrNull() == HomeKey },
                awaitEdits = routineEdits::awaitWritten,
                onOpenHistory = { backStack.navigate(HomeKey, HistoryKey) },
                discardUntouched = { records.discardUntouchedWorkout(it, results) { backStack } },
            )
        }
        workoutEntries(
            backStack, results, workoutRepository, routineRepository, settingsRepository, exerciseRepository, restTimer, setTimer,
            finishRequest = finishRequest,
            finishTimeRequest = finishTimeRequest,
            records = records,
            closeTop = goBack,
            forgotten = forgotten,
        )
        historyEntries(
            backStack, results, workoutRepository, routineRepository, exerciseRepository,
            records = records,
            onOpenCreated = { openOrDiscard(HistoryKey, it) },
            closeTop = goBack,
        )
        routineEntries(backStack, results, routineRepository, exerciseRepository, settingsRepository, routineEdits, closeTop = goBack)
        settingsEntries(
            backStack = backStack,
            settingsRepository = settingsRepository,
            licenseRepository = licenseRepository,
            onManageExercises = { backStack.navigate(SettingsKey, ExercisePickerKey(mode = ExercisePickerMode.Manage)) },
            onBackup = { backStack.navigate(SettingsKey, BackupKey) },
            onNotificationsAllowed = { restTimer?.onNotificationsAllowed() },
            updateChecker = updateChecker,
        )
        backupEntries(backStack = backStack, backupRepository = backupRepository)
    }
    TopLevelScaffold(
        current = backStack.lastOrNull(),
        onSelect = {
            // 하단 바는 하위 화면이 열린 뒤 다시 그려질 때까지 남아 있다. 그사이 온 누르기로 막 연 화면을 닫지 않는다(#103과 같다).
            // 새 루틴의 편집을 이렇게 닫으면 빈 루틴을 버리지 못한다(#223).
            if (topLevelTabOf(backStack.lastOrNull()) != null) backStack.selectTab(it)
        },
        modifier = modifier,
    ) { contentModifier ->
        NextSetNavHost(
            backStack = backStack,
            results = results,
            exerciseRepository = exerciseRepository,
            modifier = contentModifier,
            onBack = goBack,
            entries = entries,
        )
    }
}

/**
 * [backStack]을 그리는 곳. 여러 화면이 함께 쓰는 화면(종목 고르기 등)은 여기서 잇고,
 * 부르는 쪽 화면은 [entries]로 더한다. 테스트도 이 함수로 같은 화면을 띄운다.
 * [results]는 뒤 화면이 앞 화면에 값을 돌려줄 때 쓴다. [onBack]은 화면이 받지 않은 뒤로 가기로 맨 위 화면을 닫는다. 마지막 화면은 닫지 않아야 한다([closeTop]).
 */
@Composable
fun NextSetNavHost(
    backStack: MutableList<NavKey>,
    results: NavResults,
    exerciseRepository: ExerciseRepository,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = { backStack.closeTop() },
    entries: EntryProviderScope<NavKey>.() -> Unit,
) {
    // Android 8.x에서 화면이 바뀔 때 입력 칸이 저절로 포커스를 잡아 키보드가 뜨지 않게 한다(#105).
    KeepWindowRefocusOffTextFields()
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = onBack,
        // 뒤로 가기 제스처 중에 지금 화면이 줄어들며 앞 화면을 미리 보이지 않게 한다(NF-12).
        predictivePopTransitionSpec = { noPredictiveBackPreview() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            // 화면마다 ViewModel 범위를 따로 잡는다.
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entries()
            exerciseEntries(backStack, results, exerciseRepository)
        },
    )
}

/**
 * 뒤로 가기 제스처 중의 전환(NF-12). 기본값은 지금 화면을 줄이고 앞 화면을 흐리게 드러낸다.
 * 들어오고 나가는 움직임을 모두 없애서 제스처 동안 화면이 그대로 있고, 제스처를 마치면 앞 화면으로 바로 바뀐다.
 */
internal fun noPredictiveBackPreview(): ContentTransform =
    ContentTransform(EnterTransition.None, ExitTransition.None)
