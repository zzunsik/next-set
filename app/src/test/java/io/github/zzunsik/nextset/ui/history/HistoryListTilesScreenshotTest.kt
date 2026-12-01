package io.github.zzunsik.nextset.ui.history

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsDisplayed
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.zzunsik.nextset.domain.rule.MonthStats
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import java.time.YearMonth
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 기록 목록 위 타일의 경우별 스크린샷과 접근성 검사(HIST-09). 값은 지어낸 것이다.
 * 최고 기록이 있는 기본 경우는 [HistoryScreenshotTest]의 목록 스크린샷이 찍는다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class HistoryListTilesScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(stats: MonthStats) {
        compose.setContent {
            NextSetTheme { HistoryListScreen(state = HistorySamples.list().copy(monthStats = stats), actions = HistoryListActions()) }
        }
        compose.assertAccessible()
        compose.onRoot().captureRoboImage()
    }

    /** 이번 달에 세운 최고 기록이 없다. 기록 타일을 숨기고 이번 달 타일이 한 줄을 쓴다. */
    private val noRecord = MonthStats(YearMonth.of(2026, 3), count = 2, volumeGrams = 0, averageMinutes = 36, recordCount = 0)

    /** 이번 달 운동이 없다. "0회"만 적는다. */
    private val noWorkout = MonthStats(YearMonth.of(2026, 3), count = 0, volumeGrams = 0, averageMinutes = null, recordCount = 0)

    @Test
    fun noRecordThisMonth() {
        capture(noRecord)
        compose.onNodeWithText("평균 36분").assertIsDisplayed()
        compose.onNodeWithText("개").assertDoesNotExist()
    }

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun noRecordThisMonthLargeFont() = capture(noRecord)

    @Test
    @Config(qualifiers = "+night")
    fun noRecordThisMonthDark() = capture(noRecord)

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun noRecordThisMonthDarkLargeFont() = capture(noRecord)

    @Test
    fun noWorkoutThisMonth() {
        capture(noWorkout)
        compose.onNodeWithText("0").assertIsDisplayed()
        compose.onNodeWithText("평균", substring = true).assertDoesNotExist()
    }

    @Test
    fun oneRecordThisMonth() {
        capture(noRecord.copy(volumeGrams = 9_250_000, recordCount = 1))
        compose.onNodeWithText("9,250kg · 평균 36분").assertIsDisplayed()
    }
}
