package io.github.zzunsik.nextset.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.navigation.HomeKey
import io.github.zzunsik.nextset.ui.navigation.TopLevelScaffold
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.update.UpdateDialogButtons
import io.github.zzunsik.nextset.ui.update.UpdateDialogText
import io.github.zzunsik.nextset.ui.update.UpdateDialogTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 홈 위의 새 버전 안내 줄과 확인 대화상자(UPD-05)의 스크린샷 비교와 접근성 검사. 버전은 지어낸 것이다.
 * 대화상자는 창이 따로 떠서 글과 버튼을 대화상자 바탕 위에 먼저 그려 검사하고 화면 전체를 찍는다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class HomeUpdateScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val state = HomeSamples.many.copy(update = "0.2.0")

    private fun captureNotice() {
        compose.setContent {
            NextSetTheme {
                TopLevelScaffold(current = HomeKey, onSelect = {}) { modifier ->
                    HomeScreen(state = state, now = HomeSamples.now, today = HomeSamples.today, actions = HomeActions(), modifier = modifier)
                }
            }
        }
        compose.assertAccessible()
        compose.onRoot().captureRoboImage()
    }

    private fun captureDialog() {
        var showDialog by mutableStateOf(false)
        compose.setContent {
            NextSetTheme {
                if (showDialog) {
                    TopLevelScaffold(current = HomeKey, onSelect = {}) { modifier ->
                        HomeScreen(
                            state = state,
                            now = HomeSamples.now,
                            today = HomeSamples.today,
                            actions = HomeActions(),
                            modifier = modifier,
                            initialUpdateDialog = true,
                        )
                    }
                } else {
                    Surface(color = NextSetTheme.colors.surface) {
                        Column {
                            UpdateDialogTitle("0.2.0")
                            UpdateDialogText()
                            UpdateDialogButtons(onOpen = {}, onDismiss = {}, onSkip = {})
                        }
                    }
                }
            }
        }
        compose.assertAccessible()
        showDialog = true
        compose.waitForIdle()
        captureScreenRoboImage()
    }

    @Test
    fun notice() = captureNotice()

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun noticeLargeFont() = captureNotice()

    @Test
    @Config(qualifiers = "+night")
    fun noticeDark() = captureNotice()

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun noticeDarkLargeFont() = captureNotice()

    @Test
    fun dialog() = captureDialog()

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun dialogLargeFont() = captureDialog()

    @Test
    @Config(qualifiers = "+night")
    fun dialogDark() = captureDialog()

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun dialogDarkLargeFont() = captureDialog()
}
