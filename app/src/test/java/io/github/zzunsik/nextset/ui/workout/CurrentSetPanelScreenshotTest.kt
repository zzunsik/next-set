package io.github.zzunsik.nextset.ui.workout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 펼친 세트의 기록 방식·완료·빈 값·최대 값을 네 조합으로 본다. 모두 지어낸 값이다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class CurrentSetPanelScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun capture(kind: String = "weight") {
        val state = when (kind) {
            "empty" -> WorkoutSamples.state(WorkoutSamples.workout(WorkoutSamples.block(1, "풀업", listOf(WorkoutSamples.todo(null, null)), RecordType.REPS)))
            "duration" -> WorkoutSamples.state(WorkoutSamples.workout(WorkoutSamples.block(1, "플랭크", listOf(WorkoutSamples.SampleSet(SetValue(durationSeconds = 60))), RecordType.DURATION)))
            "maximum" -> WorkoutSamples.state(WorkoutSamples.workout(WorkoutSamples.block(1, "벤치 프레스", listOf(WorkoutSamples.todo(999.99, 999)))))
            else -> WorkoutSamples.typical()
        }
        val block = state.exercises.first()
        val row = if (kind == "done") block.sets[1] else block.sets.first { !it.completed }
        compose.setContent {
            NextSetTheme {
                Box(Modifier.fillMaxWidth().background(NextSetTheme.colors.bg).padding(vertical = 16.dp).testTag("panel-capture")) {
                    CurrentSetPanel(block, row, state, WorkoutActions(), rememberLazyListState())
                }
            }
        }
        compose.assertAccessible()
        if (kind == "maximum") {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("999.99", useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            assertFalse("최대 무게의 숫자와 단위가 잘리지 않는다", results.single().hasVisualOverflow)
        }
        compose.onNodeWithTag("panel-capture").captureRoboImage()
    }

    @Test fun light() = capture()
    @Test @Config(qualifiers = "+night") fun dark() = capture()
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun large() = capture()
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun darkLarge() = capture()
    @Test fun done() = capture("done")
    @Test @Config(qualifiers = "+night") fun doneDark() = capture("done")
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun doneLarge() = capture("done")
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun doneDarkLarge() = capture("done")
    @Test fun empty() = capture("empty")
    @Test @Config(qualifiers = "+night") fun emptyDark() = capture("empty")
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun emptyLarge() = capture("empty")
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun emptyDarkLarge() = capture("empty")
    @Test fun duration() = capture("duration")
    @Test @Config(qualifiers = "+night") fun durationDark() = capture("duration")
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun durationLarge() = capture("duration")
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun durationDarkLarge() = capture("duration")
    @Test fun maximum() = capture("maximum")
    @Test @Config(qualifiers = "+night") fun maximumDark() = capture("maximum")
    @Test @Config(fontScale = LARGE_FONT_SCALE) fun maximumLarge() = capture("maximum")
    @Test @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE) fun maximumDarkLarge() = capture("maximum")
}
