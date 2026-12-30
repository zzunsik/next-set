package io.github.zzunsik.nextset.ui.workout

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.github.takahirom.roborazzi.captureScreenRoboImage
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

/** 운동 시간 고르기 대화상자(LOG-23, #255)의 스크린샷 비교와 접근성 검사. 50분에 마지막 세트를 마치고 3시간째에 돌아왔다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class FinishTimeDialogScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val startedAt = WorkoutSamples.startedAt
    private val lastSet = startedAt.plusSeconds(50 * 60)
    private val now = startedAt.plusSeconds(180 * 60)

    /** 대화상자는 창이 따로 떠서 접근성 검사가 닿지 않는다. 글과 버튼을 같은 바탕 위에 그려 먼저 검사한다. */
    private fun capture() {
        var showDialog by mutableStateOf(false)
        compose.setContent {
            NextSetTheme {
                if (showDialog) {
                    FinishTimeDialog(startedAt, lastSet, now, stay = "계속 운동", onChoose = {}, onStay = {}, onDismiss = {})
                } else {
                    Surface(color = NextSetTheme.colors.surface) {
                        Column {
                            FinishTimeTitle()
                            FinishTimeText(lastSet, now)
                            FinishTimeButtons(startedAt, lastSet, now, stay = "계속 운동", onChoose = {}, onStay = {})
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
