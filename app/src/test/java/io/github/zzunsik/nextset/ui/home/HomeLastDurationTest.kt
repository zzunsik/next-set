package io.github.zzunsik.nextset.ui.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 다음 루틴 카드의 지난번 운동 시간은 기록 화면과 같은 꼴이다. 한 시간부터 시간과 분으로 적는다(#194). */
@RunWith(RobolectricTestRunner::class)
class HomeLastDurationTest {
    @get:Rule
    val compose = createComposeRule()

    private fun assertLastDuration(minutes: Long, expected: String) {
        val routine = HomeSamples.back.copy(lastMinutes = minutes)
        compose.setContent {
            NextSetTheme {
                HomeScreen(
                    state = HomeSamples.one.copy(top = routine, routines = listOf(routine)),
                    now = HomeSamples.now,
                    today = HomeSamples.today,
                    actions = HomeActions(),
                )
            }
        }
        compose.onNodeWithText("종목 4개 · 12세트 · 지난번 $expected").assertIsDisplayed()
    }

    @Test
    fun underAnHourShowsMinutesOnly() = assertLastDuration(45, "45분")

    @Test
    fun exactlyAnHourShowsZeroMinutes() = assertLastDuration(60, "1시간 0분")

    @Test
    fun overAnHourShowsHoursAndMinutes() = assertLastDuration(62, "1시간 2분")

    @Test
    fun manyHoursShowHoursAndMinutes() = assertLastDuration(889, "14시간 49분")
}
