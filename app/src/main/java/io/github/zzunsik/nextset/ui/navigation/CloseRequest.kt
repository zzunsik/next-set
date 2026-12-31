package io.github.zzunsik.nextset.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull

/**
 * 저장이나 버리기를 마친 ViewModel이 화면을 닫아 달라고 남기는 상태(#246). [value]는 닫을 때 앞 화면에 넘길 값이고, 없으면 `Unit`이다.
 *
 * ViewModel은 닫는 함수를 받지 않는다. 기다리는 사이 회전이나 테마 전환으로 액티비티가 다시 만들어지면 그 함수는 예전 스택을 닫고,
 * 복원된 스택에는 화면이 남는다. 지금 그려진 화면이 [CloseEffect]로 읽어 자기 스택에서 닫는다.
 * 이벤트가 아니라 상태라서 화면이 다시 만들어지는 사이에 잃지 않는다.
 */
class CloseRequest<T : Any> {
    private val requested = MutableStateFlow<T?>(null)

    /** 아직 아무 화면도 받지 않은 요청. 없으면 null이다. */
    val value: StateFlow<T?> = requested.asStateFlow()

    fun request(value: T) {
        requested.value = value
    }

    /** 요청을 거둔다. 화면이 받았거나, 닫기 전에 이 화면 위에 다른 화면을 열었다. */
    fun clear() {
        requested.value = null
    }
}

/**
 * 닫아 달라는 요청이 있으면 [onClose]를 한 번 부른다. [onClose]는 지금 그려진 화면의 스택에서, 그 화면이 맨 위일 때만 닫아야 한다([close]).
 *
 * 앱이 가려진 동안에는 받지 않고 다시 보일 때 받는다. 스택은 앱이 가려질 때 저장되므로, 그 뒤에 닫으면 다시 만들어진 액티비티에 닫은
 * 화면이 되살아난다.
 */
@Composable
fun <T : Any> CloseRequest<T>.CloseEffect(onClose: (T) -> Unit) {
    val currentOnClose = rememberUpdatedState(onClose)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(this, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value.filterNotNull().collect {
                clear()
                currentOnClose.value(it)
            }
        }
    }
}
