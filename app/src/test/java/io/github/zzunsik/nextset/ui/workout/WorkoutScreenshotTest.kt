package io.github.zzunsik.nextset.ui.workout

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import io.github.zzunsik.nextset.R
import org.robolectric.RuntimeEnvironment
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 운동 중 화면의 스크린샷 비교와 접근성 검사. 종목 이름과 값은 지어낸 것이다([WorkoutSamples]).
 *
 * 기본 장면은 벤치 프레스 두 세트를 완료하고(둘째가 최고 기록) 셋째가 다음 세트인 상태다.
 * 미리 채운 값(`text2`)과 완료한 값(`text`), 횟수만과 시간 종목의 칸, 목표 횟수 "목표 8회"(예전 범위 값 8~12의 하한, #153), 종목 메모가 함께 보인다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class WorkoutScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(state: WorkoutUiState = WorkoutSamples.typical(), showFinish: Boolean = false, scrolled: Boolean = false) {
        compose.setContent {
            NextSetTheme { WorkoutScreen(state = state, now = WorkoutSamples.now, actions = WorkoutActions()) }
        }
        if (showFinish) compose.onNodeWithTag(WORKOUT_LIST_TAG)
            .performScrollToNode(hasText(RuntimeEnvironment.getApplication().getString(R.string.next_set_finish)))
        // 목록 끝까지 내려 진행 표시가 가려지면 상단 바에 경과 시간이 보인다(#160).
        if (scrolled) compose.onNodeWithTag(WORKOUT_LIST_TAG)
            .performScrollToNode(hasTestTag(setRowTag(state.exercises.last().sets.last().id)))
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

    /** 루틴을 열고 아직 시작하지 않았다(#213). 시간은 0:00이고 운동 시작 버튼이 있다. */
    @Test
    fun notStarted() = capture(WorkoutSamples.many().copy(started = false))

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun notStartedLargeFont() = capture(WorkoutSamples.many().copy(started = false))

    @Test
    @Config(qualifiers = "+night")
    fun notStartedDark() = capture(WorkoutSamples.many().copy(started = false))

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun notStartedDarkLargeFont() = capture(WorkoutSamples.many().copy(started = false))

    /** 빈 운동을 열고 아직 시작하지 않았다(#213). */
    @Test
    fun emptyNotStarted() = capture(WorkoutSamples.empty().copy(started = false))

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun emptyNotStartedLargeFont() = capture(WorkoutSamples.empty().copy(started = false))

    @Test
    @Config(qualifiers = "+night")
    fun emptyNotStartedDark() = capture(WorkoutSamples.empty().copy(started = false))

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun emptyNotStartedDarkLargeFont() = capture(WorkoutSamples.empty().copy(started = false))

    /** 빈 운동을 시작한 직후. */
    @Test
    fun emptyWorkout() = capture(WorkoutSamples.empty())

    @Test
    @Config(qualifiers = "+night")
    fun emptyWorkoutDark() = capture(WorkoutSamples.empty())

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun emptyWorkoutLargeFont() = capture(WorkoutSamples.empty())

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun emptyWorkoutDarkLargeFont() = capture(WorkoutSamples.empty())

    /** 종목이 여섯인 운동. 목록이 화면을 넘는다. */
    @Test
    fun manyExercises() = capture(WorkoutSamples.many())

    /** 모든 세트를 끝낸 목록과 목록 끝의 운동 끝내기를 각각 확인한다. */
    @Test
    fun allDone() = capture(WorkoutSamples.allDone())

    @Test
    @Config(qualifiers = "+night")
    fun allDoneDark() = capture(WorkoutSamples.allDone())

    @Test
    fun allDoneEnd() = capture(WorkoutSamples.allDone(), showFinish = true)

    @Test
    @Config(qualifiers = "+night")
    fun allDoneEndDark() = capture(WorkoutSamples.allDone(), showFinish = true)

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun allDoneEndLarge() = capture(WorkoutSamples.allDone(), showFinish = true)

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun allDoneEndDarkLarge() = capture(WorkoutSamples.allDone(), showFinish = true)

    /** 종목이 여섯인 운동을 끝까지 내렸다. 상단 바의 루틴 이름 아래에 경과 시간이 보인다(#160). */
    @Test
    fun scrolled() = capture(WorkoutSamples.many(), scrolled = true)

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun scrolledLargeFont() = capture(WorkoutSamples.many(), scrolled = true)

    @Test
    @Config(qualifiers = "+night")
    fun scrolledDark() = capture(WorkoutSamples.many(), scrolled = true)

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun scrolledDarkLargeFont() = capture(WorkoutSamples.many(), scrolled = true)

    /** 목록을 조금 내려 큰 경과 시간이 상단 바에 반쯤 가려질 자리다. 상단 바의 시간만 보이고 잘린 숫자가 없다(#199). */
    private fun captureClockHalfCovered() {
        val listState = LazyListState()
        compose.setContent {
            NextSetTheme {
                WorkoutScreen(state = WorkoutSamples.many(), now = WorkoutSamples.now, actions = WorkoutActions(), listState = listState)
            }
        }
        val list = compose.onNodeWithTag(WORKOUT_LIST_TAG).getBoundsInRoot()
        val clock = compose.onNodeWithText("32:00").getBoundsInRoot()
        val offset = with(compose.density) { ((clock.top + clock.bottom) / 2 - list.top).roundToPx() }
        compose.runOnIdle { runBlocking { listState.scrollToItem(0, offset) } }
        compose.assertAccessible()
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun clockHalfCovered() = captureClockHalfCovered()

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun clockHalfCoveredLargeFont() = captureClockHalfCovered()

    @Test
    @Config(qualifiers = "+night")
    fun clockHalfCoveredDark() = captureClockHalfCovered()

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun clockHalfCoveredDarkLargeFont() = captureClockHalfCovered()

    /** 다음 세트의 횟수 칸을 골라 숫자판이 열렸다. 선택한 숫자가 숫자판 위에 보인다. */
    @Test
    fun numberPadOpen() = capture(WorkoutSamples.typical(numberPadOn = 3L to NumberFieldKind.REPS))

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun numberPadOpenDarkLargeFont() = capture(WorkoutSamples.typical(numberPadOn = 3L to NumberFieldKind.REPS))
}
