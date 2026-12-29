package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.ui.component.LocalBackWhileCovered

/**
 * 종목 고르기를 여는 화면(루틴 편집, 운동 중, 기록 상세)의 뒤로 가기(#238). 상단 바의 뒤로 가기와 시스템 뒤로 가기를 함께 다룬다.
 *
 * 화면 전환 동안에는 이 화면과 고르기가 함께 그려져 있어, 뒤로 가기를 받은 화면이 맨 위 화면이 아닐 수 있다. 시간으로 가리지 않고 스택만 본다.
 *
 * - 이 화면이 맨 위다: [onLeave]로 나간다.
 * - 이 화면 위에 다른 화면이 열렸다: 나가는 것이 아니다. [closeTop]으로 위의 화면을 닫는다. 숫자판이 받은 뒤로 가기도 같다.
 * - 이 화면이 스택에서 이미 빠졌다: 닫히는 중에 또 눌린 것이라 아무것도 하지 않는다(#103). 밑에 같은 키의 화면이 있어도 같다.
 *
 * "n개 추가"로 닫힌 고르기의 뒤로 버튼은 [leaveRequestKey]로 넘어온다.
 *
 * @param closeTop 화면이 받지 않은 뒤로 가기와 같은 일. 뺀 화면의 뒷정리를 한다(#233, #236).
 * @param content 화면. 넘겨받은 함수를 상단 바의 뒤로 가기에 잇는다.
 */
@Composable
internal fun PickerCaller(
    key: NavKey,
    backStack: List<NavKey>,
    results: NavResults,
    closeTop: () -> Unit,
    onLeave: () -> Unit,
    content: @Composable (onBack: () -> Unit) -> Unit,
) {
    // 스택에서 이 화면의 자리. 같은 키가 스택에 두 번 있으면 키만으로는 가려진 것과 빠진 것을 가르지 못한다. 맨 위에 그려질 때마다 다시 적는다.
    // 그려진 화면에만 둔다. ViewModel과 저장되는 상태는 키가 같은 두 화면이 함께 쓴다. 회전 등으로 화면이 다시 만들어지면 맨 위 화면만 그려진다.
    val place = remember { intArrayOf(backStack.lastIndexOf(key)) }
    val top = backStack.lastIndex
    val isOnTop = backStack.lastOrNull() == key
    SideEffect { if (isOnTop) place[0] = top }
    val closeCover = {
        val covered = backStack.isCovered(key, place[0])
        if (covered) closeTop()
        covered
    }
    val back = {
        // 이 뒤로 가기가 아직 꺼내지 않은 요청을 대신한다. 남겨 두면 다음에 연 화면이 저절로 닫힌다.
        results.take(leaveRequestKey(key))
        if (!closeCover() && backStack.lastOrNull() == key) onLeave()
    }
    results.ResultEffect(leaveRequestKey(key)) { back() }
    BackHandler(onBack = back)
    CompositionLocalProvider(LocalBackWhileCovered provides closeCover) { content(back) }
}

/**
 * [key] 화면을 나가 달라는 요청. "n개 추가"로 닫히는 고르기는 [key] 화면 위에 아직 그려져 있어 뒤로 버튼을 대신 받는다(#238).
 * [key] 화면이 아직 그려지지 않았어도 그려진 뒤에 꺼내므로, 고른 종목을 저장하고 나간다.
 * 그 전에 화면이 스택에서 빠지면 스택을 고치는 쪽이 지운다.
 */
internal fun leaveRequestKey(key: NavKey) = ResultKey<Unit>("leave/$key")

/**
 * [picker]가 "n개 추가"로 닫혀 돌아간 화면. 사라지는 고르기의 뒤로 버튼이 꺼내 [leaveRequestKey]로 넘긴다.
 * 고르기를 전환 중에 다시 열면 같은 고르기가 이어서 그려지므로, 다른 길(뒤로 가기, 알림)로 닫힐 때 지운다. 남겨 두면 그 뒤의 뒤로 버튼이
 * 두 번 눌린 것인데도(#103) 부른 화면까지 닫는다.
 */
internal fun returnedToKey(picker: NavKey) = ResultKey<NavKey>("returned/$picker")
