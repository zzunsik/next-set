package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 닫아 달라는 요청은 지금 그려지고 보이는 화면이 한 번만 받는다(#246). */
@RunWith(RobolectricTestRunner::class)
class CloseRequestTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val request = CloseRequest<String>()
    private val closed = mutableListOf<String>()
    private var screen by mutableStateOf<String?>("예전 화면")
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private fun show(state: Lifecycle.State = Lifecycle.State.RESUMED) {
        owner.registry.currentState = state
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                screen?.let { name -> key(name) { request.CloseEffect { closed += "$name: $it" } } }
            }
        }
        compose.waitForIdle()
    }

    private fun onUi(block: () -> Unit) {
        compose.runOnUiThread(block)
        compose.waitForIdle()
    }

    @Test
    fun screenReceivesTheRequestOnce() {
        show()
        onUi { request.request("값") }
        onUi { screen = "새 화면" }
        assertEquals(listOf("예전 화면: 값"), closed)
    }

    @Test
    fun requestMadeBetweenScreensGoesToTheNewScreen() {
        show()
        onUi { screen = null }
        onUi { request.request("값") }
        assertEquals("받을 화면이 없다", emptyList<String>(), closed)
        onUi { screen = "새 화면" }
        assertEquals(listOf("새 화면: 값"), closed)
    }

    /** 스택은 앱이 가려질 때 저장된다. 그 뒤에 닫으면 복원된 스택에 닫은 화면이 되살아난다. */
    @Test
    fun hiddenScreenWaitsUntilItIsShownAgain() {
        show()
        onUi { owner.registry.currentState = Lifecycle.State.CREATED }
        onUi { request.request("값") }
        assertEquals("가려진 화면은 받지 않는다", emptyList<String>(), closed)
        onUi { owner.registry.currentState = Lifecycle.State.RESUMED }
        assertEquals(listOf("예전 화면: 값"), closed)
    }

    @Test
    fun clearedRequestDoesNotClose() {
        show(Lifecycle.State.CREATED)
        onUi { request.request("값") }
        onUi { request.clear() }
        onUi { owner.registry.currentState = Lifecycle.State.RESUMED }
        assertEquals(emptyList<String>(), closed)
    }
}
