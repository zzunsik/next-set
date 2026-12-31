package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 닫아 달라는 요청은 그 일을 부른 화면이 그려지고 보일 때 한 번만 받는다(#246). */
@RunWith(RobolectricTestRunner::class)
class CloseRequestTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val record = HistoryDetailKey(1)
    private val exercise = ExerciseHistoryKey("지어낸 종목")
    private val request = CloseRequest<String>()
    private val stack = mutableStateListOf<NavKey>(HomeKey, record)

    /** 그려진 화면의 이름. 한 화면이 전환으로 사라지는 동안에는 둘이다. */
    private val drawn = mutableStateListOf("예전 화면")
    private val received = mutableListOf<String>()
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private fun show(state: Lifecycle.State = Lifecycle.State.RESUMED) {
        owner.registry.currentState = state
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                drawn.forEach { name -> key(name) { request.CloseEffect(record, stack) { received += "$name: $it" } } }
            }
        }
        compose.waitForIdle()
    }

    private fun onUi(block: () -> Unit) {
        compose.runOnUiThread(block)
        compose.waitForIdle()
    }

    private fun draw(vararg names: String) = onUi {
        drawn.clear()
        drawn += names
    }

    private fun setStack(vararg keys: NavKey) = onUi {
        stack.clear()
        stack += keys
    }

    private fun request(value: String, begun: Int = request.begin()) = onUi { request.request(value, begun) }

    @Test
    fun screenReceivesTheRequestOnce() {
        show()
        request("값")
        draw("새 화면")
        assertEquals(listOf("예전 화면: 값"), received)
        assertEquals("한 화면만 닫혔다", listOf<NavKey>(HomeKey), stack.toList())
    }

    /** 화면이 다시 만들어지는 사이에 끝난 일. 스택은 그대로다. */
    @Test
    fun requestMadeBetweenScreensGoesToTheNewScreen() {
        show()
        val begun = request.begin()
        draw()
        request("값", begun)
        assertEquals("받을 화면이 없다", emptyList<String>(), received)
        draw("새 화면")
        assertEquals(listOf("새 화면: 값"), received)
        assertEquals(listOf<NavKey>(HomeKey), stack.toList())
    }

    /** 스택은 앱이 가려질 때 저장된다. 그 뒤에 닫으면 복원된 스택에 닫은 화면이 되살아난다. */
    @Test
    fun hiddenScreenWaitsUntilItIsShownAgain() {
        show()
        onUi { owner.registry.currentState = Lifecycle.State.CREATED }
        request("값")
        assertEquals("가려진 화면은 받지 않는다", emptyList<String>(), received)
        onUi { owner.registry.currentState = Lifecycle.State.RESUMED }
        assertEquals(listOf("예전 화면: 값"), received)
    }

    @Test
    fun clearedRequestDoesNotClose() {
        show(Lifecycle.State.CREATED)
        request("값")
        onUi { request.clear() }
        onUi { owner.registry.currentState = Lifecycle.State.RESUMED }
        assertEquals(emptyList<String>(), received)
    }

    /** 화면을 닫은 뒤에 끝난 두 번째 일은 같은 자리에 다시 연 화면도 닫지 않는다. 다시 연 화면이 새로 부른 일은 닫는다. */
    @Test
    fun lateRequestOfAClosedScreenIsDropped() {
        show()
        val second = request.begin()
        request("첫 번째")
        setStack(HomeKey, record)
        request("두 번째", second)
        assertEquals(listOf("예전 화면: 첫 번째"), received)
        assertEquals("다시 연 화면이 남았다", listOf(HomeKey, record), stack.toList())
        request("새로")
        assertEquals(listOf("예전 화면: 첫 번째", "예전 화면: 새로"), received)
    }

    /** 요청으로 닫히지 않고 다른 길(알림, 그려지기 전의 뒤로 가기)로 스택에서 빠졌다. */
    @Test
    fun requestOfAScreenRemovedAnotherWayIsDropped() {
        show()
        val begun = request.begin()
        setStack(HomeKey)
        draw()
        setStack(HomeKey, record)
        draw("다시 연 화면")
        request("값", begun)
        assertEquals(emptyList<String>(), received)
        assertEquals(listOf(HomeKey, record), stack.toList())
    }

    /** 위의 화면이 사라지기 전에 같은 키의 아래 화면이 보인다. 위의 화면이 부른 일은 버리고, 아래 화면이 부른 일은 남긴다. */
    @Test
    fun lowerScreenWithTheSameKeyOnlyReceivesItsOwnRequest() {
        stack += listOf(exercise, record)
        show()
        val upper = request.begin()
        setStack(HomeKey, record)
        draw("예전 화면", "아래 화면")
        request("위", upper)
        assertEquals("위의 화면이 부른 일", emptyList<String>(), received)
        val lower = request.begin()
        draw("아래 화면")
        request("아래", lower)
        assertEquals(listOf("아래 화면: 아래"), received)
        assertEquals(listOf<NavKey>(HomeKey), stack.toList())
    }

    /** 닫지 못했으면 화면이 남아 있다. 앞서 부른 두 번째 일이 닫는다. */
    @Test
    fun secondRequestClosesWhenTheFirstCouldNot() {
        show()
        val second = request.begin()
        setStack(HomeKey, record, exercise)
        request("첫 번째")
        assertEquals("가려져 있어 닫지 못했다", listOf(HomeKey, record, exercise), stack.toList())
        setStack(HomeKey, record)
        request("두 번째", second)
        assertEquals(listOf<NavKey>(HomeKey), stack.toList())
    }
}
