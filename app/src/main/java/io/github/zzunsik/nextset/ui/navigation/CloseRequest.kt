package io.github.zzunsik.nextset.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavKey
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
 *
 * 요청은 그 일을 부른 화면에만 먹는다. 키가 같은 화면은 ViewModel을 함께 쓰므로(같은 기록 상세가 스택에 두 번 있을 때, 닫히는 전환 중에
 * 같은 화면을 다시 열었을 때), 두 번 누른 나가기의 늦은 요청이 다른 화면을 닫을 수 있다. 그래서 일을 시작할 때 [begin]으로 지금 화면의
 * 번호를 받아 두고 [request]에 넘긴다. 화면이 스택에서 빠지면 번호가 바뀌어 앞 번호의 요청을 버린다. 화면이 다시 만들어지는 것은 스택의
 * 자리가 그대로라 번호가 바뀌지 않는다.
 *
 * 메인 스레드에서만 쓴다.
 */
class CloseRequest<T : Any> {
    private val requested = MutableStateFlow<T?>(null)
    private var screen = 0

    /** 지금 번호의 화면이 있는 스택의 자리. 아직 그려지지 않았거나 스택에서 빠졌으면 null이다. */
    private var place: Int? = null

    /** 아직 아무 화면도 받지 않은 요청. 없으면 null이다. */
    val value: StateFlow<T?> = requested.asStateFlow()

    /** 화면을 닫을 일을 시작한다. 지금 화면의 번호를 돌려준다. 일을 줄 세우기 전에, 누른 때 바로 부른다. */
    fun begin(): Int = screen

    /** 일을 마쳐 [begun]번 화면을 닫아 달라고 한다. 그 화면이 이미 스택에서 빠졌으면 아무것도 하지 않는다. */
    fun request(value: T, begun: Int) {
        if (begun == screen) requested.value = value
    }

    /** 요청을 거둔다. 화면이 받았거나, 닫기 전에 이 화면 위에 다른 화면을 열었다. */
    fun clear() {
        requested.value = null
    }

    /** 스택의 [index] 자리에 화면이 보인다. 앞서 보인 자리와 다르면 다른 화면이다. */
    internal fun onShown(index: Int) {
        if (place != null && place != index) onClosed()
        place = index
    }

    /** 화면이 스택에서 빠졌다. 그 화면이 부른 일의 요청은 모두 버린다. */
    internal fun onClosed() {
        screen++
        place = null
        clear()
    }
}

/**
 * 닫아 달라는 요청이 있으면 [backStack]에서 [key] 화면을 한 번 닫는다. 그 화면이 맨 위일 때만 닫는다([close]). [onClosing]은 닫기 전에
 * 앞 화면에 값을 넘길 때 쓴다.
 *
 * 앱이 가려진 동안에는 받지 않고 다시 보일 때 받는다. 스택은 앱이 가려질 때 저장되므로, 그 뒤에 닫으면 다시 만들어진 액티비티에 닫은
 * 화면이 되살아난다.
 */
@Composable
fun <T : Any> CloseRequest<T>.CloseEffect(key: NavKey, backStack: MutableList<NavKey>, onClosing: (T) -> Unit = {}) {
    val currentOnClosing = rememberUpdatedState(onClosing)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // 스택에서 이 화면의 자리. 맨 위에 그려질 때마다 다시 적는다([PickerCaller]와 같다).
    val place = remember { intArrayOf(backStack.lastIndexOf(key)) }
    val top = backStack.lastIndex
    val isOnTop = backStack.lastOrNull() == key
    SideEffect {
        if (isOnTop) {
            place[0] = top
            onShown(top)
        }
    }
    // 화면의 뒤로 가기를 거치지 않고 빠졌을 때(그려지기 전의 뒤로 가기, 알림)도 요청을 버린다. 다시 만들어질 때와 다른 화면에 가려질 때는
    // 스택에 그대로 있어 버리지 않는다. 사라지는 중에 같은 키의 아래 화면이 맨 위가 되면 자리도 그 화면의 것으로 바뀌어 역시 버리지 않는다.
    DisposableEffect(this, key, backStack) {
        onDispose { if (backStack.getOrNull(place[0]) != key) onClosed() }
    }
    LaunchedEffect(this, key, backStack, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value.filterNotNull().collect {
                clear()
                currentOnClosing.value(it)
                if (backStack.close(key)) onClosed()
            }
        }
    }
}
