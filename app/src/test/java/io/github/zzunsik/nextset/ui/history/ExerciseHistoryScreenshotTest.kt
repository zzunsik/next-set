package io.github.zzunsik.nextset.ui.history

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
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

/** 종목별 기록(docs/DESIGN.md "종목별 기록"). 값은 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class ExerciseHistoryScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(state: ExerciseHistoryUiState = ExerciseHistorySamples.bench) {
        compose.setContent {
            NextSetTheme {
                ExerciseHistoryScreen(state = state, onBack = {}, onEdit = {}, onOpenWorkout = {})
            }
        }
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

    @Test
    fun singlePointCustom() = capture(ExerciseHistorySamples.customSingle)

    @Test
    fun empty() = capture(ExerciseHistorySamples.empty)
}
