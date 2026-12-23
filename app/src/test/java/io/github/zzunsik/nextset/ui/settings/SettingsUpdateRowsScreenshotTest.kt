package io.github.zzunsik.nextset.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.zzunsik.nextset.domain.model.ThemeMode
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 설정 끝의 "새 버전 자동 확인"과 "새 버전 확인" 행(UPD-02). 확인하는 중인 상태를 찍는다. 값은 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class SettingsUpdateRowsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture() {
        compose.setContent {
            NextSetTheme {
                SettingsScreen(
                    state = SettingsUiState(defaultRestSeconds = 120, themeMode = ThemeMode.SYSTEM, checkingUpdate = true),
                    versionName = "0.1.0",
                    onDefaultRestChange = {},
                    onThemeModeChange = {},
                    onOpenLicenses = {},
                    onOpenSourceCode = {},
                    onManageExercises = {},
                    onBackup = {},
                    onCheckUpdate = {},
                )
            }
        }
        compose.onNodeWithText("버전 0.1.0").performScrollTo()
        compose.assertAccessible()
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun light() = capture()

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun lightLargeFont() = capture()

    @Test
    @Config(qualifiers = "+night")
    fun dark() = capture()

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun darkLargeFont() = capture()
}
