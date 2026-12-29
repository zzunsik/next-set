package io.github.zzunsik.nextset.ui.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.ui.history.historyPickerResultName
import io.github.zzunsik.nextset.ui.navigation.HistoryDetailKey
import io.github.zzunsik.nextset.ui.navigation.NavResults
import io.github.zzunsik.nextset.ui.navigation.WorkoutKey
import io.github.zzunsik.nextset.ui.navigation.WorkoutSummaryKey
import io.github.zzunsik.nextset.ui.navigation.pickedExercisesKey
import io.github.zzunsik.nextset.ui.routine.SerialWriter
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 운동 중 화면과 새 기록("지난 운동 적기")의 상세가 화면의 나가기(`leave`)를 거치지 않고 닫힐 때 손대지 않은 운동과 빈 기록을 버린다(#236).
 * 새 루틴의 `NewRoutineEdits`(#233)와 같은 일이다. 스택을 고치는 쪽이 [onRemoved]를 부른다.
 *
 * 버린 것은 되돌릴 수 없으므로 비었는지 확실할 때만 버린다. 사용자가 고친 것은 모두 저장소에 적혀 있어(`Workout.isEdited`) 저장소만 보면
 * 되고, 화면이나 메모리에 따로 적어 두지 않는다. 대신 두 화면의 저장을 여기의 [writes] 한 줄로 한다. 그러면 방금 넣은 내용이 먼저 저장된
 * 뒤에 비었는지 보게 되고, 화면이 닫혀도 저장을 마친다.
 *
 * @param isTimerRunning 그 운동의 휴식이나 세트 타이머가 돌고 있는지. 알림에서 시작한 타이머는 운동 시작을 조금 뒤에 저장한다.
 */
class UntouchedRecords(
    private val repository: WorkoutRepository,
    private val isTimerRunning: (workoutId: Long) -> Boolean = { false },
) : ViewModel() {
    internal val writes = SerialWriter(viewModelScope)

    /**
     * [keys]의 화면이 스택에서 빠졌거나 열리지 못했다. 그 운동과 새 기록이 비었을 때만 버린다. 원래 있던 기록은 건드리지 않는다.
     * 고른 종목이 아직 [results]에 있거나, 지금 스택([openKeys])에 같은 운동의 화면이 있으면 남긴다.
     */
    fun onRemoved(keys: List<NavKey>, results: NavResults, openKeys: () -> List<NavKey>) {
        keys.distinct().forEach { key ->
            when (key) {
                is WorkoutKey -> discard(key.workoutId, ADD_EXERCISE_RESULT, results, openKeys) {
                    if (!isTimerRunning(key.workoutId)) repository.discardWorkoutIfUntouched(key.workoutId)
                }
                is HistoryDetailKey -> if (key.isNew) {
                    discard(key.workoutId, historyPickerResultName(key.workoutId), results, openKeys) {
                        repository.deleteRecordIfBlank(key.workoutId)
                    }
                }
            }
        }
    }

    private fun discard(
        workoutId: Long,
        pickerResultName: String,
        results: NavResults,
        openKeys: () -> List<NavKey>,
        delete: suspend () -> Unit,
    ) {
        val picked = pickedExercisesKey(pickerResultName)
        if (results.has(picked)) return
        writes.enqueue {
            // 앞선 저장을 기다리는 사이에 바뀌었을 수 있어 지우기 직전에 본다.
            if (!results.has(picked) && openKeys().none { it.opens(workoutId) }) withContext(NonCancellable) { delete() }
        }
    }

    private fun NavKey.opens(id: Long): Boolean = when (this) {
        is WorkoutKey -> workoutId == id
        is WorkoutSummaryKey -> workoutId == id
        is HistoryDetailKey -> workoutId == id
        else -> false
    }
}
