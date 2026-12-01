package io.github.zzunsik.nextset.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 시간 종목 펼친 세트의 타이머(LOG-18). 세는 중과 빈 칸을 네 조합으로 본다. 모두 지어낸 값이다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class SetTimerPanelScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val started = mutableListOf<Long>()
    private var stopped = 0
    private var rowId = 0L

    private fun show(kind: String) {
        val seconds = if (kind == "empty") null else 60
        val base = WorkoutSamples.state(WorkoutSamples.workout(
            WorkoutSamples.block(1, "플랭크", listOf(WorkoutSamples.SampleSet(SetValue(durationSeconds = seconds))), RecordType.DURATION),
        ))
        val block = base.exercises.first()
        val row = block.sets.first()
        rowId = row.id
        val state = if (kind == "running") base.copy(setTimer = SetTimerUi(row.id, endsAt = 45_000, totalMillis = 60_000)) else base
        val actions = WorkoutActions(
            onSetTimerStart = { started += it },
            onSetTimerStop = { stopped++ },
            setTimerNow = { 0L },
        )
        compose.setContent {
            NextSetTheme {
                Box(Modifier.fillMaxWidth().background(NextSetTheme.colors.bg).padding(vertical = 16.dp).testTag("panel-capture")) {
                    CurrentSetPanel(block, row, state, actions, rememberLazyListState())
                }
            }
        }
    }

    private fun capture(kind: String) {
        show(kind)
        compose.assertAccessible()
        compose.onNodeWithTag("panel-capture").captureRoboImage()
    }

    @Test fun running() = capture("running")
    @Test @Config(qualifiers = "+night") fun runningDark() = capture("running")
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun runningLarge() = capture("running")
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun runningDarkLarge() = capture("running")
    @Test fun empty() = capture("empty")
    @Test @Config(qualifiers = "+night") fun emptyDark() = capture("empty")
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun emptyLarge() = capture("empty")
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun emptyDarkLarge() = capture("empty")

    @Test
    fun startButtonStartsTheTimerWhenTheTimeIsFilled() {
        show("idle")
        compose.onNodeWithTag(setTimerTag(rowId)).assertIsEnabled().performClick()
        assertEquals(listOf(rowId), started)
    }

    @Test
    fun startButtonIsDisabledWhenTheTimeIsEmpty() {
        show("empty")
        compose.onNodeWithTag(setTimerTag(rowId)).assertIsNotEnabled()
    }

    @Test
    fun runningShowsTheRemainingTimeAndStops() {
        show("running")
        compose.onNodeWithTag(SET_TIMER_REMAINING_TAG, useUnmergedTree = true).assertIsDisplayed().assertTextEquals("0:45")
        compose.onNodeWithTag(setTimerTag(rowId)).performClick()
        assertEquals(1, stopped)
    }
}
