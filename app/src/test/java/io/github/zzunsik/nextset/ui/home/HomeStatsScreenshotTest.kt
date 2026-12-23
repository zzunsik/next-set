package io.github.zzunsik.nextset.ui.home

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.rule.HomeRecord
import io.github.zzunsik.nextset.domain.rule.HomeStats
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.navigation.HomeKey
import io.github.zzunsik.nextset.ui.navigation.TopLevelScaffold
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 숫자와 이름은 테스트 전용이다. 타일과 볼륨을 각각 스크롤해 네 조합으로 검증한다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class HomeStatsScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private val stats = HomeStats(LocalDate.of(2026, 11, 16), 2, setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
        listOf(2_400_000L, 0L, 3_600_000L, 0L, 0L, 0L, 0L),
        HomeRecord("벤치 프레스", RecordType.WEIGHT_REPS, SetValue(Weight(65000), 5), HomeSamples.now.minusSeconds(86400)))

    private fun capture(focus: String = "이번 주", zero: Boolean = false) {
        val data = if (zero) stats.copy(count = 0, activeDays = emptySet(), dailyVolumeGrams = List(7) { 0L }, latestRecord = null) else stats
        compose.setContent {
            NextSetTheme {
                TopLevelScaffold(HomeKey, {}) { modifier ->
                    HomeScreen(HomeSamples.many.copy(stats = data), HomeSamples.now, HomeSamples.today, HomeActions(), modifier)
                }
            }
        }
        compose.onNodeWithTag(HOME_LIST_TAG).performScrollToNode(hasText(focus))
        compose.assertAccessible()
        compose.onRoot().captureRoboImage()
    }

    @Test fun light() = capture()
    @Test @Config(qualifiers = "+night") fun dark() = capture()
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun large() = capture()
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun darkLarge() = capture()
    @Test fun record() = capture("최고 기록")
    @Test @Config(qualifiers = "+night") fun recordDark() = capture("최고 기록")
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun recordLarge() = capture("최고 기록")
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun recordDarkLarge() = capture("최고 기록")
    @Test fun volume() = capture("주간 볼륨")
    @Test @Config(qualifiers = "+night") fun volumeDark() = capture("주간 볼륨")
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun volumeLarge() = capture("주간 볼륨")
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun volumeDarkLarge() = capture("주간 볼륨")
    @Test fun zero() = capture(zero = true)
    @Test @Config(qualifiers = "+night") fun zeroDark() = capture(zero = true)
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun zeroLarge() = capture(zero = true)
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun zeroDarkLarge() = capture(zero = true)

    @Test fun allStatsActionsOpenHistory() {
        var opened = 0
        compose.setContent { NextSetTheme { HomeStatsContent(stats, HomeSamples.today) { opened++ } } }
        compose.onNode(hasText("이번 주") and hasClickAction()).performClick()
        compose.onNode(hasText("최고 기록") and hasClickAction()).performClick()
        compose.onNode(hasText("주간 볼륨") and hasClickAction()).performClick()
        assertEquals(3, opened)
    }
}
