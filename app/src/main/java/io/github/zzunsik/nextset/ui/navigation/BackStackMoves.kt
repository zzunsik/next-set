package io.github.zzunsik.nextset.ui.navigation

import androidx.navigation3.runtime.NavKey

// 화면 이동은 모두 이 함수들로 한다(#103). 화면이 뒤로 가기 스택을 직접 add·remove하지 않는다(BackStackMovesTest가 본다).
//
// 버튼을 빠르게 두 번 누르면 두 번째 누르기가 첫 번째 누르기의 화면 이동이 끝나기 전에 온다. 화면 전환 동안에는 앞 화면이 아직 그려져
// 있어 그 버튼도 눌린다. 그래서 이동을 부른 화면([from])이 스택의 맨 위일 때만 이동한다. 첫 번째 누르기로 다른 화면이 위에 올라간 뒤에
// 온 누르기는 아무것도 하지 않는다. 시간으로 거르지 않으므로 느린 기기에서도, 빠르게 연달아 다른 화면으로 가는 경우에도 같다.

/** [from] 화면이 맨 위에 있을 때만 [to]를 연다. 열었으면 true. */
fun MutableList<NavKey>.navigate(from: NavKey, to: NavKey): Boolean {
    if (lastOrNull() != from || to == from) return false
    add(to)
    return true
}

/**
 * 스택의 [index] 자리에 있던 [key] 화면 위에 다른 화면이 열려 있다. 전환 중에는 [key] 화면이 아직 그려져 있을 수 있다. 스택에서 이미 빠진
 * 화면이면 false다(#238). 기록 상세 > 종목별 기록 > 같은 기록 상세처럼 같은 키가 두 번 있을 수 있어, 키가 있는지가 아니라 그 자리를 본다.
 */
fun List<NavKey>.isCovered(key: NavKey, index: Int): Boolean = index in 0 until lastIndex && this[index] == key

/** [routineId]의 루틴 편집이 스택에 있다. 그 위에 종목 고르기 같은 화면이 떠 있어도 true다. */
fun List<NavKey>.hasRoutineEdit(routineId: Long): Boolean = any { it is RoutineEditKey && it.routineId == routineId }

/**
 * 맨 위 화면을 닫고 그 키를 돌려준다. 마지막 화면은 닫지 않고 null을 돌려준다.
 *
 * `NavDisplay`는 뒤로 가기를 받을지를 화면을 그릴 때 정한다. 뒤로 가기가 이어서 오면 화면이 하나만 남은 뒤에도 다시 그려지기 전까지 이 함수를
 * 부르고, 스택이 비면 앱을 멈춘다(#237). 다시 그려진 뒤의 뒤로 가기는 시스템이 받아 앱을 닫는다.
 */
fun MutableList<NavKey>.closeTop(): NavKey? = if (size > 1) removeAt(lastIndex) else null

/** [key] 화면이 맨 위에 있을 때만 닫는다. 닫았으면 true. 두 번 불려도 한 화면만 닫힌다. 마지막 화면은 닫지 않는다. */
fun MutableList<NavKey>.close(key: NavKey): Boolean = lastOrNull() == key && closeTop() != null

/** [key] 화면이 맨 위에 있을 때만 [to]로 바꾼다. 바꿨으면 true. */
fun MutableList<NavKey>.replace(key: NavKey, to: NavKey): Boolean {
    if (lastOrNull() != key) return false
    set(lastIndex, to)
    return true
}

/**
 * 알림에서 연 화면(#171). 맨 위가 이미 [key]면 그대로 두고, 아니면 홈 위에 [key] 하나만 둔다.
 * [key]가 홈이면 홈만 남긴다(#255). 뒤로 가면 홈으로 온다. 알림은 앱 밖에서 누르므로 맨 위 화면을 따지지 않는다.
 * 닫은 화면들을 돌려준다. 화면의 `leave`를 거치지 않으므로 부른 쪽이 뒷정리한다(#233, #236).
 */
fun MutableList<NavKey>.openFromOutside(key: NavKey): List<NavKey> {
    if (lastOrNull() == key) return emptyList()
    val removed = toList()
    clear()
    add(HomeKey)
    if (key != HomeKey) add(key)
    return removed
}
