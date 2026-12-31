package io.github.zzunsik.nextset.ui.routine

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.ui.navigation.NavResults
import io.github.zzunsik.nextset.ui.navigation.RoutineEditKey
import io.github.zzunsik.nextset.ui.navigation.pickedExercisesKey
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 루틴 편집이 [RoutineEditViewModel.leave]를 거치지 않고 뒤로 가기 스택에서 빠질 때 빈 새 루틴을 버린다(#233).
 * 편집이 그려지기 전에 뒤로 가거나, 알림이 스택을 비우고 다른 화면을 열거나, 편집을 연 채 앱이 닫힐 때다. 스택을 고치는 쪽이 [onRemoved]를 부른다.
 *
 * 버린 루틴은 되돌릴 수 없으므로 비었는지 확실할 때만 버린다. 사용자가 넣은 것이 저장소에 아직 없거나 저장소만 봐서는 모를 수 있으면 남긴다.
 *
 * 편집 화면의 상태는 스택에서 빠지면 사라지므로 화면보다 오래 사는 곳(액티비티의 ViewModel)에 둔다. 루틴 편집의 저장도 여기의
 * [writes]로 한다. 그러면 방금 친 이름이나 더한 종목이 먼저 저장된 뒤에 비었는지 보게 되고, 화면이 닫혀도 저장을 마친다.
 *
 * @param newRoutineName "새 루틴"으로 만든 루틴의 이름. 문자열 리소스에서 받는다(NF-03).
 * @param savedState 이름이나 종목을 넣은 루틴을 적어 두는 곳. 프로세스가 죽었다 살아나도 남는다.
 */
class NewRoutineEdits(
    private val repository: RoutineRepository,
    private val newRoutineName: String,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    internal val writes = SerialWriter(viewModelScope)

    /** 종목 설정에서 뺀 종목. 루틴 편집이 받아 "되돌리기"를 보인다(#246). */
    val removedExercises = RemovedExercises()

    /** [onRemoved]가 버린 루틴. 저장하지 않으므로 복원된 편집은 루틴이 없는 것을 그대로 보인다. */
    private val discarded = mutableSetOf<Long>()

    internal fun onNameChange(routineId: Long, name: String) = mark(NAMED, routineId, name.isNotBlank())

    /** 이름 칸에 글자를 넣은 루틴인지. 사용자가 이름을 직접 "새 루틴"으로 적으면 저장소만 봐서는 이름을 넣은 줄 모른다. */
    internal fun isNamed(routineId: Long): Boolean = routineId in marked(NAMED)

    /** 종목을 더했다. 그 뒤 모두 빼도 "되돌리기"로 돌아올 수 있어, 한 번 더한 루틴은 [onRemoved]가 버리지 않는다. */
    internal fun onExercisesAdded(routineId: Long) = mark(FILLED, routineId, true)

    /** 이름도 종목도 넣은 적이 없는 새 루틴인지. 저장소를 읽지 않고도 편집이 빈 채로 시작하는 것을 안다(#244). */
    internal fun isUntouched(routineId: Long): Boolean = !isNamed(routineId) && routineId !in marked(FILLED)

    /** 스택에서 빠진 편집의 루틴을 버렸거나 버리는 중인지. 그 편집은 닫히는 전환 동안 본문을 남긴다(#244). */
    internal fun isDiscarded(routineId: Long): Boolean = routineId in discarded

    /** 닫힌 편집의 저장과 빈 루틴 버리기가 끝날 때까지 기다린다. */
    suspend fun awaitWritten() = writes.awaitWritten()

    /**
     * [keys]의 화면이 스택에서 빠졌다. 새 루틴의 편집이 있으면 그 루틴이 비었을 때만 버린다. 원래 있던 루틴은 건드리지 않는다.
     * 종목 고르기에서 고른 종목은 편집이 다시 그려질 때까지 [results]에 있다. 아직 꺼내지 않았으면 빈 루틴이 아니다.
     */
    fun onRemoved(keys: List<NavKey>, results: NavResults) {
        keys.filterIsInstance<RoutineEditKey>()
            .filter { it.isNew && !results.has(pickedExercisesKey(routinePickerResultName(it.routineId))) }
            .forEach { key ->
                writes.enqueue {
                    if (!isUntouched(key.routineId)) return@enqueue
                    discarded += key.routineId
                    withContext(NonCancellable) { repository.discardIfBlank(key.routineId, newRoutineName) }
                }
            }
    }

    private fun marked(name: String): LongArray = savedState[name] ?: longArrayOf()

    private fun mark(name: String, routineId: Long, on: Boolean) {
        val others = marked(name).filter { it != routineId }
        savedState[name] = (if (on) others + routineId else others).toLongArray()
    }

    private companion object {
        const val NAMED = "named"
        const val FILLED = "filled"
    }
}
