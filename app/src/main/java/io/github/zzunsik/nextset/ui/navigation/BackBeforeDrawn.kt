package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation3.runtime.NavKey

/**
 * 홈 위에 막 연 화면이 그려지기 전의 뒤로 가기(#233). 돌려준 함수를 화면을 연 직후에 부르면, 그 화면이 그려질 때까지 온
 * 뒤로 가기에 [onBack]을 부른다.
 *
 * `NavDisplay`의 뒤로 가기 처리는 다시 그려질 때 켜진다. 스택에 홈만 있던 동안에는 꺼져 있어서, 막 연 화면을 닫을 뒤로 가기가
 * 앱을 닫았다. 새 루틴의 편집이면 액티비티와 함께 사라져 빈 루틴이 남았다.
 *
 * 먼저 등록한 것이 나중에 불리므로 `NavDisplay`보다 앞에서 부른다. 새 화면이 그려지면 그쪽 처리가 이것을 대신한다.
 */
@Composable
internal fun rememberBackBeforeDrawn(top: NavKey?, onBack: () -> Unit): () -> Unit {
    val currentOnBack by rememberUpdatedState(onBack)
    val callback = remember {
        object : OnBackPressedCallback(enabled = false) {
            override fun handleOnBackPressed() {
                isEnabled = false
                currentOnBack()
            }
        }
    }
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    DisposableEffect(dispatcher) {
        dispatcher?.addCallback(callback)
        onDispose { callback.remove() }
    }
    LaunchedEffect(top) { callback.isEnabled = false }
    return remember { { callback.isEnabled = true } }
}
