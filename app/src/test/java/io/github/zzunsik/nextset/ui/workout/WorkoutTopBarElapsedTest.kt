package io.github.zzunsik.nextset.ui.workout

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.robolectric.RuntimeEnvironment
import io.github.zzunsik.nextset.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 진행 표시가 화면 밖으로 나가면 상단 바에 경과 시간이 보인다(#160). 값은 [WorkoutSamples]의 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class WorkoutTopBarElapsedTest {
    @get:Rule
    val compose = createComposeRule()

    private var now by mutableStateOf(WorkoutSamples.now)

    private fun show(state: WorkoutUiState = WorkoutSamples.many()) {
        compose.setContent {
            NextSetTheme { WorkoutScreen(state = state, now = now, actions = WorkoutActions()) }
        }
    }

    private fun scrollToEnd(state: WorkoutUiState) {
        val last = state.exercises.last()
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(hasTestTag(setRowTag(last.sets.last().id)))
    }

    private fun listTop() = compose.onNodeWithTag(WORKOUT_LIST_TAG).getBoundsInRoot().top

    @Test
    fun elapsedTimeIsNotInTopBarWhileProgressIsVisible() {
        show()
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToIndex(0)
        compose.onNodeWithTag(TOP_BAR_ELAPSED_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription("운동 시간 32분 0초").assertDoesNotExist()
    }

    @Test
    fun elapsedTimeAppearsInTopBarAfterScrollingAndTicksEverySecond() {
        val state = WorkoutSamples.many()
        show(state)
        scrollToEnd(state)
        compose.onNodeWithTag(TOP_BAR_ELAPSED_TAG).assertIsDisplayed()
        compose.onNodeWithContentDescription("운동 시간 32분 0초").assertIsDisplayed()
        now = now.plusSeconds(1)
        compose.onNodeWithContentDescription("운동 시간 32분 1초").assertIsDisplayed()
        now = WorkoutSamples.startedAt.plusSeconds(3723)
        compose.onNodeWithContentDescription("운동 시간 1시간 2분 3초").assertIsDisplayed()
    }

    @Test
    fun elapsedTimeIsNotALiveRegion() {
        val state = WorkoutSamples.many()
        show(state)
        scrollToEnd(state)
        compose.onNodeWithTag(TOP_BAR_ELAPSED_TAG).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
    }

    @Test
    fun topBarHeightDoesNotChangeWhenElapsedTimeAppears() = assertListTopStays()

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun topBarHeightDoesNotChangeWhenElapsedTimeAppearsWithLargeFont() = assertListTopStays()

    /** 글자 200%에서도 시간과 루틴 이름이 "끝내기" 버튼 왼쪽에서 끝난다. */
    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun elapsedTimeDoesNotOverlapFinishButtonWithLargeFont() {
        val state = WorkoutSamples.many().copy(routineName = "아주 긴 이름의 하체 루틴 둘째 주")
        show(state)
        scrollToEnd(state)
        val finish = compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.workout_finish)).getBoundsInRoot()
        val elapsed = compose.onNodeWithTag(TOP_BAR_ELAPSED_TAG).getBoundsInRoot()
        val name = compose.onNodeWithText(state.routineName!!).getBoundsInRoot()
        assertTrue(elapsed.right <= finish.left)
        assertTrue(name.right <= finish.left)
    }

    private fun assertListTopStays() {
        val state = WorkoutSamples.many()
        show(state)
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToIndex(0)
        val before = listTop()
        scrollToEnd(state)
        compose.onNodeWithTag(TOP_BAR_ELAPSED_TAG).assertIsDisplayed()
        assertEquals(before, listTop())
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToIndex(0)
        compose.onNodeWithTag(TOP_BAR_ELAPSED_TAG).assertDoesNotExist()
        assertEquals(before, listTop())
    }

}
