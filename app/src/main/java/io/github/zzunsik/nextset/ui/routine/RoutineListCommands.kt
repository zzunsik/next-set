package io.github.zzunsik.nextset.ui.routine

import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * 루틴 목록에서 하는 일. 홈의 "내 루틴"과 루틴 화면이 함께 쓴다(#212). 쓰기는 [writes]로 부른 순서대로 한다.
 *
 * @param newRoutineName "새 루틴"으로 만든 루틴의 이름. 문자열 리소스에서 받는다(NF-03).
 */
internal class RoutineListCommands(
    private val routineRepository: RoutineRepository,
    private val settingsRepository: SettingsRepository,
    private val newRoutineName: String,
    private val writes: SerialWriter,
) {
    /** "맨 위에 올리기"(HOME-03). */
    fun pin(routineId: Long) = writes.enqueue { settingsRepository.setPinnedRoutine(routineId) }

    /** "자동 순서로"(HOME-03). */
    fun unpin() = writes.enqueue { settingsRepository.setPinnedRoutine(null) }

    /** 루틴을 지운다. 지난 운동 기록은 남고, 직접 고른 루틴이었으면 고른 것이 풀린다(저장소가 한다). */
    fun delete(routineId: Long) = writes.enqueue { routineRepository.deleteRoutine(routineId) }

    /**
     * "새 루틴"과 "루틴 만들기". 목록 끝에 "새 루틴"이라는 이름으로 바로 저장하고(NF-09) 만든 루틴의 식별자를
     * [onCreated]로 넘긴다. [onCreated]는 루틴 편집을 열고, 열었으면 true를 돌려준다.
     * 이름도 종목도 없이 루틴 편집을 나가면 루틴 편집이 이 루틴을 버린다.
     *
     * 루틴 편집을 열지 못했으면 버릴 화면이 없으므로 여기서 버린다(#223). 저장하는 사이 다른 행이나 탭을 눌러 다른 화면이
     * 열렸거나, 화면 상태가 사라진 때다. 저장한 뒤 취소되면 식별자를 잃어 버릴 수 없으므로, 만들기부터 버리기까지는 취소하지 않는다.
     */
    fun create(onCreated: (Long) -> Boolean) = writes.enqueue {
        val screenState = currentCoroutineContext()
        withContext(NonCancellable) {
            val id = routineRepository.addRoutine(newRoutineName)
            val opened = screenState.isActive && onCreated(id)
            if (!opened) routineRepository.discardIfBlank(id, newRoutineName)
        }
    }

    /**
     * 루틴이 저장소에 남아 있는지. 새 루틴을 만들고 돌아왔을 때 그 행으로 움직일지 정한다(#211).
     * 화면 상태는 쓰기보다 늦게 따라와, 이름도 종목도 없어 방금 버린 루틴이 아직 들어 있을 수 있으므로 저장소를 읽는다.
     * 편집을 열지 못한 루틴은 [create]가 버리므로 앞서 부른 쓰기를 마친 뒤에 읽는다.
     */
    suspend fun exists(routineId: Long): Boolean {
        writes.awaitWritten()
        return routineRepository.observeRoutine(routineId).first() != null
    }
}

/**
 * 화면을 떠나는 동작(운동 시작, 새 루틴)을 하나만 받는다. 화면이 다시 보일 때([reset])까지 같은 동작을 더 받지 않는다(#103).
 * 버튼을 빠르게 두 번 누르면 두 번째 누르기가 첫 번째의 저장이 끝나기 전에, 또는 화면 전환 중에 아직 보이는 화면에서 온다.
 * 그때 루틴이나 운동을 하나 더 만들거나, 막 시작한 운동을 "손대지 않은 운동"으로 보고 버리면 안 된다.
 * 시간으로 거르지 않고 화면이 다시 보이는 때로 푼다.
 *
 * 전환이 끝나기 전에 뒤로 가면 앞 화면이 사라진 적이 없어 다시 보이는 때도 없다. 그래서 떠나는 일이 끝났는지([settle])를
 * 적어 두고, 뒤로 가기 스택의 맨 위로 돌아온 화면을 누르면([resetIfSettled]) 푼다(#232).
 */
internal class LeaveGuard {
    private var leaving = false
    private var settled = false

    /** 떠나는 동작을 받는다. 이미 받았으면 false다. */
    fun begin(): Boolean {
        if (leaving) return false
        leaving = true
        settled = false
        return true
    }

    fun reset() {
        leaving = false
    }

    /** 떠나는 일이 끝났다. 다른 화면을 열었거나 열지 못했다. 앞 화면은 아직 보일 수 있어 풀지는 않는다. */
    fun settle() {
        settled = true
    }

    /** 스택의 맨 위에 있는 화면을 눌렀다. 떠나는 일이 끝났는데도 맨 위면 돌아온 것이다. 저장 중이면 풀지 않는다. */
    fun resetIfSettled() {
        if (settled) reset()
    }
}
