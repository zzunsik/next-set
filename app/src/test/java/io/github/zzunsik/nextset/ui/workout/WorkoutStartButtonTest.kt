package io.github.zzunsik.nextset.ui.workout

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 시작 전인 운동 중 화면(#213). 연 지 32분이 지나도 시간은 0:00이고 운동 시작 버튼이 있다. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class WorkoutStartButtonTest {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf(WorkoutSamples.many().copy(started = false))
    private var clicks = 0

    private fun show() = compose.setContent {
        NextSetTheme { WorkoutScreen(state = state, now = WorkoutSamples.now, actions = WorkoutActions(onStartClock = { clicks++ })) }
    }

    @Test
    fun theClockStaysAtZeroUntilStartedAndThenTheButtonGoesAway() {
        show()
        compose.onNodeWithText("0:00").assertIsDisplayed()
        compose.onNodeWithText("32:00").assertDoesNotExist()
        compose.onNodeWithText("운동 시작").assertIsDisplayed().performClick()
        assertEquals(1, clicks)

        state = state.copy(started = true)
        compose.onNodeWithText("32:00").assertIsDisplayed()
        compose.onNodeWithText("운동 시작").assertDoesNotExist()
    }

    @Test
    fun theTopBarClockAlsoStaysAtZero() {
        show()
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(hasTestTag(setRowTag(state.exercises.last().sets.last().id)))
        compose.onNodeWithTag(TOP_BAR_ELAPSED_TAG).assertIsDisplayed()
        compose.onNodeWithContentDescription("운동 시간 0분 0초").assertIsDisplayed()
    }

    @Test
    fun anEmptyWorkoutHasTheButtonToo() {
        state = WorkoutSamples.empty().copy(started = false)
        show()
        compose.onNodeWithText("0:00").assertIsDisplayed()
        compose.onNodeWithText("운동 시작").performClick()
        assertEquals(1, clicks)
    }
}
