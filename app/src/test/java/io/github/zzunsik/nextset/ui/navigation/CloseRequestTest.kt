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
    private val request = CloseRequest()
    private val stack = mutableStateListOf<NavKey>(HomeKey, record)

    /** 그려진 화면의 이름. 한 화면이 전환으로 사라지는 동안에는 둘이다. */
    private val drawn = mutableStateListOf("예전 화면")
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private fun show(state: Lifecycle.State = Lifecycle.State.RESUMED) {
        owner.registry.currentState = state
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                drawn.forEach { name -> key(name) { request.CloseEffect(record, stack) } }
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

    private fun request(begun: Int = request.begin()) = onUi { request.request(begun) }

    private fun setLifecycle(state: Lifecycle.State) = onUi { owner.registry.currentState = state }

    private fun assertStack(message: String, vararg keys: NavKey) = assertEquals(message, keys.toList(), stack.toList())

    /** 새로 그려진 화면이 같은 요청을 또 받지 않는다. */
    @Test
    fun requestClosesTheScreenOnce() {
        show()
        request()
        assertStack("닫혔다", HomeKey)
        setStack(HomeKey, record)
        draw("새 화면")
        assertStack("다시 연 화면이 남았다", HomeKey, record)
    }

    /** 화면이 다시 만들어지는 사이에 끝난 일. 스택은 그대로다. */
    @Test
    fun requestMadeBetweenScreensGoesToTheNewScreen() {
        show()
        val begun = request.begin()
        draw()
        request(begun)
        assertStack("받을 화면이 없다", HomeKey, record)
        draw("새 화면")
        assertStack("새 화면이 닫혔다", HomeKey)
    }

    /** 스택은 앱이 가려질 때 저장된다. 그 뒤에 닫으면 복원된 스택에 닫은 화면이 되살아난다. */
    @Test
    fun hiddenScreenWaitsUntilItIsShownAgain() {
        show()
        setLifecycle(Lifecycle.State.CREATED)
        request()
        assertStack("가려진 화면은 닫지 않는다", HomeKey, record)
        setLifecycle(Lifecycle.State.RESUMED)
        assertStack("다시 보이면 닫는다", HomeKey)
    }

    @Test
    fun clearedRequestDoesNotClose() {
        show(Lifecycle.State.CREATED)
        request()
        onUi { request.clear() }
        setLifecycle(Lifecycle.State.RESUMED)
        assertStack("닫지 않았다", HomeKey, record)
    }

    /** 화면을 닫은 뒤에 끝난 두 번째 일은 같은 자리에 다시 연 화면도 닫지 않는다. 다시 연 화면이 새로 부른 일은 닫는다. */
    @Test
    fun lateRequestOfAClosedScreenIsDropped() {
        show()
        val second = request.begin()
        request()
        setStack(HomeKey, record)
        request(second)
        assertStack("다시 연 화면이 남았다", HomeKey, record)
        request()
        assertStack("새로 부른 일은 닫는다", HomeKey)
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
        request(begun)
        assertStack("다시 연 화면이 남았다", HomeKey, record)
    }

    /** 전환 없이 스택에서 빠지는 것과 사라지는 것이 한 번에 일어났다. */
    @Test
    fun requestOfAScreenThatDisappearedAtOnceIsDropped() {
        show()
        val begun = request.begin()
        onUi {
            stack.removeAt(stack.lastIndex)
            drawn.clear()
        }
        setStack(HomeKey, record)
        draw("다시 연 화면")
        request(begun)
        assertStack("다시 연 화면이 남았다", HomeKey, record)
    }

    /** 다른 길로 빠진 화면이 전환으로 아직 그려져 있을 때 같은 자리에 다시 열려 이어서 그려진다. */
    @Test
    fun requestOfAScreenReopenedBeforeItDisappearsIsDropped() {
        show()
        val begun = request.begin()
        setStack(HomeKey)
        setStack(HomeKey, record)
        request(begun)
        assertStack("다시 연 화면이 남았다", HomeKey, record)
        request()
        assertStack("새로 부른 일은 닫는다", HomeKey)
    }

    /** 빠진 화면이 사라지는 것이 다시 연 화면의 일을 버리지 않는다. */
    @Test
    fun disappearingScreenKeepsTheRequestOfTheReopenedScreen() {
        show()
        setStack(HomeKey)
        setStack(HomeKey, record)
        draw("예전 화면", "다시 연 화면")
        val begun = request.begin()
        draw("다시 연 화면")
        request(begun)
        assertStack("다시 연 화면이 닫혔다", HomeKey)
    }

    /** 위의 화면이 사라지기 전에 같은 키의 아래 화면이 보인다. 위의 화면이 부른 일은 버리고, 아래 화면이 부른 일은 남긴다. */
    @Test
    fun lowerScreenWithTheSameKeyOnlyReceivesItsOwnRequest() {
        stack += listOf(exercise, record)
        show()
        val upper = request.begin()
        setStack(HomeKey, record)
        draw("예전 화면", "아래 화면")
        request(upper)
        assertStack("위의 화면이 부른 일", HomeKey, record)
        val lower = request.begin()
        draw("아래 화면")
        request(lower)
        assertStack("아래 화면이 부른 일", HomeKey)
    }

    /** 닫지 못했으면 화면이 남아 있다. 앞서 부른 두 번째 일이 닫는다. */
    @Test
    fun secondRequestClosesWhenTheFirstCouldNot() {
        show()
        val second = request.begin()
        setStack(HomeKey, record, exercise)
        request()
        assertStack("가려져 있어 닫지 못했다", HomeKey, record, exercise)
        setStack(HomeKey, record)
        request(second)
        assertStack("두 번째가 닫았다", HomeKey)
    }

    /** 닫지 못한 요청은 남지 않는다. 남으면 나중에 앱으로 돌아온 화면이 저절로 닫힌다. */
    @Test
    fun requestThatCouldNotCloseIsNotKept() {
        show()
        setStack(HomeKey, record, exercise)
        request()
        setStack(HomeKey, record)
        setLifecycle(Lifecycle.State.CREATED)
        setLifecycle(Lifecycle.State.RESUMED)
        assertStack("화면이 남았다", HomeKey, record)
    }
}
