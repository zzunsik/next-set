package io.github.zzunsik.nextset.ui.workout

import io.github.zzunsik.nextset.ui.navigation.replace
import io.github.zzunsik.nextset.ui.navigation.navigate
import io.github.zzunsik.nextset.ui.navigation.close
import io.github.zzunsik.nextset.ui.navigation.closeTop
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.domain.repository.ExerciseRepository
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.domain.rest.RestTimer
import io.github.zzunsik.nextset.domain.rest.SetTimer
import io.github.zzunsik.nextset.ui.navigation.CloseEffect
import io.github.zzunsik.nextset.ui.navigation.ExercisePickerKey
import io.github.zzunsik.nextset.ui.navigation.ExercisePickerMode
import io.github.zzunsik.nextset.ui.navigation.NavResults
import io.github.zzunsik.nextset.ui.navigation.PickerCaller
import io.github.zzunsik.nextset.ui.navigation.ResultEffect
import io.github.zzunsik.nextset.ui.navigation.WorkoutSummaryKey
import io.github.zzunsik.nextset.ui.navigation.WorkoutKey
import io.github.zzunsik.nextset.ui.navigation.pickedExercisesKey

/** 운동 중 화면이 종목 고르기에서 고른 종목을 돌려받는 이름. 꺼내지 않은 종목을 다른 운동이 꺼내지 않게 운동마다 다르다(#251). */
internal fun workoutPickerResultName(workoutId: Long) = "workout/$workoutId/add-exercise"

/** v0.2.1까지 모든 운동이 함께 쓰던 이름. 앱을 업데이트한 뒤 되살아난 스택의 종목 고르기에 남아 있을 수 있다. */
private const val SHARED_RESULT_NAME = "workout/add-exercise"

/** [picker]가 고른 종목을 놓을 이름. 옛 이름으로 연 고르기면 [backStack]에서 바로 밑에 있는 운동의 이름이다(#251). */
internal fun pickerResultName(picker: ExercisePickerKey, backStack: List<NavKey>): String {
    if (picker.resultName != SHARED_RESULT_NAME) return picker.resultName
    val caller = backStack.getOrNull(backStack.lastIndexOf(picker) - 1) as? WorkoutKey
    return caller?.let { workoutPickerResultName(it.workoutId) } ?: picker.resultName
}

/**
 * 운동 중 화면을 뒤로 가기 스택에 잇는다. 운동 요약은 기록 화면들과 함께 `historyEntries`가 잇는다.
 *
 * - 뒤로 가기: 앞 화면(홈)으로 간다. 운동은 저장돼 있어 계속된다(docs/DESIGN.md "운동 중").
 *   손대지 않은 운동은 버리고 간다(docs/DESIGN.md "한 번 눌러 시작", [WorkoutViewModel.onLeave]).
 *   이 화면을 거치지 않고 닫히면 스택을 고치는 쪽이 [UntouchedRecords]로 버린다(#236).
 * - 끝내기: 운동 중 화면을 운동 요약(#27)으로 바꾼다. 요약의 "확인"과 뒤로 가기는 홈으로 간다.
 * - 버리기: 운동 중 화면을 닫는다.
 * - 종목 추가: 종목 고르기(#21)를 [workoutPickerResultName]으로 열고 고른 종목을 끝에 더한다.
 * - 알림에서 열기: 루틴과 달라진 운동의 "모든 세트 완료" 알림을 누르면 이 화면이 열리고 끝내기 물음을 이어 간다([finishRequest], #171).
 *   끝내기를 잊은 운동의 알림을 누르면 이 화면이 열리고 운동 시간을 묻는다([finishTimeRequest], #255).
 */
fun EntryProviderScope<NavKey>.workoutEntries(
    backStack: MutableList<NavKey>,
    results: NavResults,
    workoutRepository: WorkoutRepository,
    routineRepository: RoutineRepository,
    settingsRepository: SettingsRepository? = null,
    exerciseRepository: ExerciseRepository? = null,
    restTimer: RestTimer? = null,
    setTimer: SetTimer? = null,
    /**
     * 알림에서 열어 끝내기 물음을 이어 갈 운동(#171). 이 운동의 화면이 읽고 비운 뒤 묻는다. 값이 아니라 상태 객체라
     * 이 화면이 이미 맨 위에 떠 있을 때 들어와도 바로 본다.
     */
    finishRequest: MutableState<Long?> = mutableStateOf(null),
    /** 끝내기를 잊은 운동의 알림에서 열어 운동 시간을 물을 운동(#255). [finishRequest]처럼 이 운동의 화면이 읽고 비운다. */
    finishTimeRequest: MutableState<Long?> = mutableStateOf(null),
    records: UntouchedRecords? = null,
    /** 화면이 받지 않은 뒤로 가기로 맨 위 화면을 닫는다. 종목 고르기에 가려진 화면이 뒤로 가기를 받았을 때 쓴다(#238). */
    closeTop: () -> Unit = { backStack.closeTop() },
    forgotten: ForgottenWorkoutReminder? = null,
) {
    entry<WorkoutKey> { key ->
        val viewModel = viewModel {
            WorkoutViewModel(
                workoutRepository = workoutRepository,
                routineRepository = routineRepository,
                workoutId = key.workoutId,
                settingsRepository = settingsRepository,
                exerciseRepository = exerciseRepository,
                setTimer = setTimer,
                restTimer = restTimer,
                records = records,
                forgotten = forgotten,
            )
        }
        val pickedKey = pickedExercisesKey(workoutPickerResultName(key.workoutId))
        results.ResultEffect(pickedKey) { ids -> viewModel.onExercisesPicked(ids) }
        val request = finishRequest.value
        LaunchedEffect(request) {
            if (request == key.workoutId) {
                finishRequest.value = null
                viewModel.requestFinishWhenLoaded()
            }
        }
        val timeRequest = finishTimeRequest.value
        LaunchedEffect(timeRequest) {
            if (timeRequest == key.workoutId) {
                finishTimeRequest.value = null
                viewModel.onOpenedFromReminder()
            }
        }
        viewModel.closeRequest.CloseEffect { backStack.close(key) }
        // 이 화면이 맨 위일 때만 불린다([PickerCaller]). 고른 종목을 아직 꺼내지 않았으면 먼저 더한다(#236). 루틴 편집과 같다(#233).
        val leave = {
            results.take(pickedKey)?.let(viewModel::onExercisesPicked)
            viewModel.onLeave()
        }
        PickerCaller(key, backStack, results, closeTop, onLeave = leave) { onBack ->
            WorkoutRoute(
                viewModel = viewModel,
                onBack = onBack,
                onAddExercise = {
                    val picker = ExercisePickerKey(mode = ExercisePickerMode.Pick, resultName = workoutPickerResultName(key.workoutId))
                    if (!viewModel.isClosing && backStack.navigate(key, picker)) viewModel.onOpened()
                },
                restActive = restTimer?.state?.collectAsStateWithLifecycle()?.value?.workoutId == key.workoutId,
                onSetCompleted = { event ->
                    if (restTimer != null) {
                        // 휴식 중에 다른 세트를 완료하면 그 세트의 휴식 시간으로 다시 시작한다. 마지막 세트면 시작하지 않는다(제안).
                        val seconds = restSecondsToStart(event, viewModel.uiState.value)
                        if (seconds == null) restTimer.cancel() else restTimer.start(key.workoutId, event.setId, seconds)
                    }
                },
                onSetUncompleted = { event -> restTimer?.stopForSet(event.setId) },
                setTimerNow = { setTimer?.now() ?: 0L },
                restTimerBar = {
                    if (restTimer != null) WorkoutRestBarHost(restTimer, viewModel, key.workoutId, settingsRepository)
                },
                onExit = { destination ->
                    // 운동을 끝냈거나 버렸다. 휴식과 세트 타이머, 알림을 정리한다.
                    restTimer?.cancel()
                    setTimer?.cancel()
                    // 두 번 불려도 이 화면만 바꾼다.
                    when (destination) {
                        is WorkoutExit.Finished -> backStack.replace(key, WorkoutSummaryKey(destination.workoutId))
                        else -> backStack.close(key)
                    }
                },
            )
        }
    }
}
