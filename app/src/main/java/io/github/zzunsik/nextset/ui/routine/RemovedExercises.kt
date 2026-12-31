package io.github.zzunsik.nextset.ui.routine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState

/**
 * 종목 설정에서 뺀 종목을 루틴 편집에 넘기는 곳(#246). 편집은 이것으로 "되돌리기"를 한 번 보인다.
 *
 * 종목 설정을 닫는 일과 따로 둔다. 빼기가 끝나기 전에 뒤로 가면 종목 설정은 이미 스택에서 빠졌고, 그사이 회전 등으로 액티비티가 다시
 * 만들어지면 `NavResults`도 새것이다. 그래서 화면을 거치지 않고, 액티비티보다 오래 사는 [NewRoutineEdits]에 둔다.
 *
 * 값은 빼기를 부른 때 열려 있던 편집만 받는다. 그 편집이 스택에서 빠지면 받지 않은 값과 늦게 온 값을 버려, 나중에 다시 연 편집에 뜨지 않는다.
 *
 * 메인 스레드에서만 쓴다.
 */
class RemovedExercises {
    private val waiting = mutableStateMapOf<Long, RemovedRoutineExercise>()
    private var open = emptySet<Long>()

    /** 루틴마다 편집이 스택에서 빠진 횟수. */
    private val closed = mutableMapOf<Long, Int>()

    /** 빼기를 시작한다. 지금 열린 편집의 번호를 돌려준다. 일을 줄 세우기 전에, 누른 때 바로 부른다. */
    fun begin(routineId: Long): Int = closed[routineId] ?: 0

    /** 빼기를 마쳤다. [begun]번 편집이 이미 스택에서 빠졌으면 버린다. */
    fun put(routineId: Long, begun: Int, removed: RemovedRoutineExercise) {
        if (begun == begin(routineId)) waiting[routineId] = removed
    }

    /** 받지 않은 값. Compose 상태라서 값이 오면 읽은 곳이 다시 그려진다. */
    internal fun peek(routineId: Long): RemovedRoutineExercise? = waiting[routineId]

    /** 놓인 값을 꺼낸다. 꺼낸 값은 지운다. */
    internal fun take(routineId: Long): RemovedRoutineExercise? = waiting.remove(routineId)

    /** 스택에 편집이 있는 루틴이 [routineIds]다. 스택이 바뀔 때마다 부른다. */
    internal fun onOpenEditors(routineIds: Set<Long>) {
        (open - routineIds).forEach {
            closed[it] = begin(it) + 1
            waiting.remove(it)
        }
        open = routineIds
    }
}

/**
 * [routineId]의 편집에서 뺀 종목이 오면 [onRemoved]를 한 번 부른다. 편집이 맨 위에 있을 때([isOnTop])만 받는다. 전환 중에 다른 화면을
 * 열어 사라지는 편집이 받으면 알림 줄이 화면과 함께 사라진다.
 */
@Composable
internal fun RemovedExercises.RemovedEffect(routineId: Long, isOnTop: () -> Boolean, onRemoved: (RemovedRoutineExercise) -> Unit) {
    val currentOnRemoved = rememberUpdatedState(onRemoved)
    val arrived = if (isOnTop()) peek(routineId) else null
    LaunchedEffect(this, routineId, arrived) {
        if (arrived != null) take(routineId)?.let { currentOnRemoved.value(it) }
    }
}
