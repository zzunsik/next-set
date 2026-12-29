package io.github.zzunsik.nextset.ui.routine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.ui.navigation.RoutineEditKey
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 루틴 편집이 [RoutineEditViewModel.leave]를 거치지 않고 뒤로 가기 스택에서 빠질 때 빈 새 루틴을 버린다(#233).
 * 편집이 그려지기 전에 뒤로 가거나, 알림이 스택을 비우고 다른 화면을 열거나, 편집을 연 채 앱이 닫힐 때다. 스택을 고치는 쪽이 [onRemoved]를 부른다.
 *
 * 편집 화면의 상태는 스택에서 빠지면 사라지므로 화면보다 오래 사는 곳(액티비티의 ViewModel)에 둔다. 루틴 편집의 저장도 여기의
 * [writes]로 한다. 그러면 방금 친 이름이나 더한 종목이 먼저 저장된 뒤에 비었는지 보게 되어, 그 루틴을 버리지 않는다.
 *
 * @param newRoutineName "새 루틴"으로 만든 루틴의 이름. 문자열 리소스에서 받는다(NF-03).
 */
class NewRoutineEdits(private val repository: RoutineRepository, private val newRoutineName: String) : ViewModel() {
    internal val writes = SerialWriter(viewModelScope)

    /** 이름 칸에 글자가 있는 루틴. 사용자가 이름을 직접 "새 루틴"으로 적으면 저장소만 봐서는 이름을 넣은 줄 모른다. */
    private val named = mutableSetOf<Long>()

    internal fun onNameChange(routineId: Long, name: String) {
        if (name.isBlank()) named -= routineId else named += routineId
    }

    /** [keys]의 화면이 스택에서 빠졌다. 새 루틴의 편집이 있으면 그 루틴이 비었을 때만 버린다. 원래 있던 루틴은 건드리지 않는다. */
    fun onRemoved(keys: List<NavKey>) {
        keys.filterIsInstance<RoutineEditKey>().filter { it.isNew }.forEach { key ->
            writes.enqueue {
                if (key.routineId !in named) withContext(NonCancellable) { repository.discardIfBlank(key.routineId, newRoutineName) }
            }
        }
    }
}
