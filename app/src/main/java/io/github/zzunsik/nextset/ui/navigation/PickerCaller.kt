package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.ui.component.LocalBackWhileCovered

/**
 * 종목 고르기를 여는 화면(루틴 편집, 운동 중, 기록 상세)의 뒤로 가기(#238). 상단 바의 뒤로 가기와 시스템 뒤로 가기를 함께 다룬다.
 *
 * 화면 전환 동안에는 이 화면과 고르기가 함께 그려져 있어, 뒤로 가기를 받은 화면이 맨 위 화면이 아닐 수 있다. 시간으로 가리지 않고 스택만 본다.
 *
 * - 이 화면이 맨 위다: [onLeave]로 나간다.
 * - 이 화면 위에 다른 화면이 열렸다: 나가는 것이 아니다. [closeTop]으로 위의 화면을 닫는다. 숫자판이 받은 뒤로 가기도 같다.
 * - 이 화면이 스택에서 이미 빠졌다: 닫히는 중에 또 눌린 것이라 아무것도 하지 않는다(#103).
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
    val closeCover = {
        val covered = backStack.isCovered(key)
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
