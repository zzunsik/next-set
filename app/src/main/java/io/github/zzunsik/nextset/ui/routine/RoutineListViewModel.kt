package io.github.zzunsik.nextset.ui.routine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.ui.home.HomeRoutineUi
import io.github.zzunsik.nextset.ui.home.toUi
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn

data class RoutineListUiState(
    val loading: Boolean = true,
    /** 모든 루틴. 목록 순서대로(RTN-05). */
    val routines: List<HomeRoutineUi> = emptyList(),
    /** 홈의 다음 루틴 면에 올라갈 루틴. 루틴이 없으면 null이다. */
    val topId: Long? = null,
    /** 맨 위 루틴을 사용자가 직접 골랐다(HOME-03). */
    val topPinned: Boolean = false,
    /** 지울지 묻고 있는 루틴. 묻고 있지 않으면 null이다. */
    val deletingId: Long? = null,
)

/**
 * 루틴 화면의 상태(docs/DESIGN.md "루틴", RTN-06). 홈과 같은 [RoutineRepository.observeHome]을 읽어 맨 위 루틴이 홈과 어긋나지 않는다.
 *
 * 루틴 편집이 위에 있는 동안에도 계속 읽는다([SharingStarted.Eagerly]). 멈추면 돌아온 첫 프레임에 고치기 전 이름이 보인다(홈의 #101과 같다).
 *
 * @param newRoutineName "새 루틴"으로 만든 루틴의 이름. 문자열 리소스에서 받는다(NF-03).
 */
class RoutineListViewModel(
    private val routineRepository: RoutineRepository,
    settingsRepository: SettingsRepository,
    newRoutineName: String,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {
    private val writes = SerialWriter(viewModelScope)
    private val commands = RoutineListCommands(routineRepository, settingsRepository, newRoutineName, writes)
    private val leaving = LeaveGuard()
    private val deletingId = MutableStateFlow<Long?>(null)

    val uiState: StateFlow<RoutineListUiState> = combine(routineRepository.observeHome(), deletingId) { home, deletingId ->
        val topId = home.top?.id
        RoutineListUiState(
            loading = false,
            routines = home.routines.map { it.toUi(zone) },
            topId = topId,
            topPinned = topId != null && topId == home.pinnedRoutineId,
            deletingId = deletingId,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RoutineListUiState())

    /** 루틴 화면이 보인다(처음, 또는 루틴 편집에서 돌아와서). "새 루틴"을 다시 받는다(#103). */
    fun onShown() = leaving.reset()

    /** 루틴 화면이 뒤로 가기 스택의 맨 위일 때 눌렸다. 전환 중에 돌아왔으면 [onShown]이 불리지 않아 여기서 다시 받는다(#232). */
    fun onTappedOnTop() = leaving.resetIfSettled()

    fun onPin(routineId: Long) = commands.pin(routineId)

    fun onUnpin() = commands.unpin()

    fun onDeleteRequest(routineId: Long) {
        deletingId.value = routineId
    }

    fun onDeleteConfirm() {
        val routineId = deletingId.value ?: return
        deletingId.value = null
        commands.delete(routineId)
    }

    fun onDeleteDismiss() {
        deletingId.value = null
    }

    /** "새 루틴"과 "루틴 만들기". 빠르게 두 번 눌러도 하나만 만든다(#103). [onCreated]는 만든 루틴의 편집을 열고, 열었는지를 돌려준다. 열지 못하면 만든 루틴을 버린다(#223). 받지 않은 누르기면 false를 돌려준다. */
    fun createRoutine(onCreated: (Long) -> Boolean): Boolean {
        if (!leaving.begin()) return false
        commands.create { id -> onCreated(id).also { leaving.settle() } }
        return true
    }

    /** 만든 루틴이 남아 있는지. 버린 루틴이면 [uiState]에서도 빠진 뒤에 false를 돌려준다(#244). */
    suspend fun hasRoutine(routineId: Long): Boolean {
        if (commands.exists(routineId)) return true
        uiState.first { state -> state.routines.none { it.routine.id == routineId } }
        return false
    }

    /** 순서 편집(RTN-05). 다음 차례 계산(HOME-02)이 이 순서를 쓴다. */
    fun reorder(orderedIds: List<Long>) {
        if (orderedIds == uiState.value.routines.map { it.routine.id }) return
        writes.enqueue { routineRepository.reorderRoutines(orderedIds) }
    }
}
