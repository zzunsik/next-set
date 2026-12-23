package io.github.zzunsik.nextset.ui.workout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 세트를 완료하면 다음 세트의 머리가 목록 맨 위(상단 바 바로 아래)에 와서 무게 칸이 화면 위쪽에 보인다(#156).
 * 세 종목 × 3세트를 차례로 완료한다. 종목 이름과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class WorkoutNextSetScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private val workout: Workout = WorkoutSamples.run {
        workout(
            block(1, "스쿼트", List(3) { todo(60.0, 8) }),
            block(2, "레그 프레스", List(3) { todo(120.0, 10) }),
            block(3, "레그 컬", List(3) { todo(30.0, 12) }),
            routineName = "하체 루틴",
        )
    }
    private val sets = workout.exercises.flatMap { it.sets }

    /** 앞에서부터 [count]개 세트를 완료한 화면 상태. */
    private fun completed(count: Int): WorkoutUiState {
        var left = count
        return WorkoutSamples.state(
            workout.copy(
                exercises = workout.exercises.map { block ->
                    block.copy(sets = block.sets.map { set -> if (left-- > 0) set.copy(completedAt = WorkoutSamples.startedAt) else set })
                },
            ),
        )
    }

    private var state by mutableStateOf(completed(0))
    private var restActive by mutableStateOf(false)
    private lateinit var listState: LazyListState

    private fun show(withRest: Boolean) {
        compose.setContent {
            NextSetTheme {
                listState = rememberLazyListState()
                WorkoutScreen(
                    state = state, now = WorkoutSamples.now, actions = WorkoutActions(), listState = listState,
                    restActive = withRest && restActive,
                    restTimerBar = {
                        if (withRest && restActive) {
                            Box(Modifier.testTag(REST_BAR)) {
                                RestTimerBar(90_000, 0.5f, "레그 프레스 120kg × 10", compact = false, onDecrease = {}, onIncrease = {}, onSkip = {})
                            }
                        }
                    },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag).getBoundsInRoot().toPx()

    private fun DpRect.toPx(): Rect = with(compose.density) { Rect(left.toPx(), top.toPx(), right.toPx(), bottom.toPx()) }

    private fun Dp.px() = with(compose.density) { toPx() }

    /** 목록 위쪽의 가려지지 않는 선. 글자를 키워 경과 시간이 목록 위로 넘치면 그 띠의 아래다. */
    private fun visibleTop(): Float {
        val list = bounds(WORKOUT_LIST_TAG).top
        val elapsed = compose.onAllNodes(hasTestTag(TOP_BAR_ELAPSED_TAG)).fetchSemanticsNodes()
        return if (elapsed.isEmpty()) list else maxOf(list, bounds(TOP_BAR_ELAPSED_TAG).bottom)
    }

    /** 아래 고정 바(휴식 바 또는 다음 종목 막대)를 뺀 목록의 아래 선. */
    private fun visibleBottom(): Float {
        val list = bounds(WORKOUT_LIST_TAG).bottom
        val rest = compose.onAllNodes(hasTestTag(REST_BAR)).fetchSemanticsNodes()
        return if (rest.isEmpty()) list else minOf(list, bounds(REST_BAR).top)
    }

    private fun completeInOrder(withRest: Boolean) {
        show(withRest)
        for (done in 1..sets.size) {
            restActive = done < sets.size
            state = completed(done)
            compose.waitForIdle()
            if (done == sets.size) {
                val allDone = RuntimeEnvironment.getApplication().getString(R.string.next_set_all_done)
                compose.onNodeWithText(allDone).assertIsDisplayed()
                val block = compose.onNodeWithText(allDone).getBoundsInRoot().toPx()
                assertTrue("모든 세트를 끝냈어요가 아래에 가림: $block", block.bottom <= visibleBottom())
                break
            }
            val next = sets[done]
            assertEquals(next.id, state.expandedSet?.second?.id)
            val weight = bounds(fieldTag(next.id, NumberFieldKind.WEIGHT))
            val top = visibleTop()
            val bottom = visibleBottom()
            // 무게 칸이 다 보이고 아래 바에 가리지 않는다.
            assertTrue("세트 ${done + 1}: 무게 칸이 위에 가림 $weight, 위 $top", weight.top >= top)
            assertTrue("세트 ${done + 1}: 무게 칸이 아래 바에 가림 $weight, 아래 $bottom", weight.bottom <= bottom)
            // 무게 칸이 화면 위쪽(목록의 위 절반)에 있다.
            assertTrue("세트 ${done + 1}: 무게 칸이 아래쪽 $weight", weight.top < top + (bottom - top) / 2)
            // 맞춘 항목(새 종목의 첫 세트면 종목 머리, 아니면 세트 패널)이 목록 맨 위에 있다. 목록 끝이라 더 못 내리면 예외다.
            val aligned = if (next.position == 0) bounds(exerciseHeaderTag(next.workoutExerciseId)) else bounds(CURRENT_SET_TAG)
            assertTrue("세트 ${done + 1}: 맞춘 항목이 위에 가림 $aligned, 위 $top", aligned.top >= top - 1f)
            assertTrue(
                "세트 ${done + 1}: 맞춘 항목이 맨 위가 아님 $aligned, 위 $top",
                aligned.top - top <= NEXT_SET_NEAR_TOP.px() + 1f || !listState.canScrollForward,
            )
        }
    }

    @Test
    fun nextSetWeightComesToTheTopWhileResting() = completeInOrder(withRest = true)

    @Test
    fun nextSetWeightComesToTheTopWithNextExerciseBar() = completeInOrder(withRest = false)

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun nextSetWeightIsNotUnderTheElapsedStripWithLargeFont() = completeInOrder(withRest = true)

    /**
     * 사용자가 세트를 눌러 펼치면 지금처럼 그 행이 다 보이지 않을 때만 움직이고, 행 맨 위를 목록 맨 위에 붙인다.
     * 완료 뒤처럼 종목 머리에 맞추지 않는다.
     */
    @Test
    fun selectingASetKeepsTheOldScrollRule() {
        show(withRest = false)
        state = state.copy(expandedSetId = sets[1].id, followNextSet = false)
        compose.waitForIdle()
        compose.onNodeWithTag(fieldTag(sets[1].id, NumberFieldKind.WEIGHT)).assertIsDisplayed()
        assertEquals(state.listIndexOf(sets[1].id) to 0, listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset)
        // 이미 다 보이는 세트를 다시 고르면(접었다 펼침) 움직이지 않는다.
        state = state.copy(expandedSetId = null)
        compose.waitForIdle()
        val before = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        state = state.copy(expandedSetId = sets[1].id)
        compose.waitForIdle()
        assertEquals(before, listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset)
    }

    /** 다른 세트를 펼친 채 완료해도 완료가 들어오면 다음 세트를 맨 위에 맞춘다. */
    @Test
    fun completingAnotherExpandedSetStillBringsNextSetToTheTop() {
        show(withRest = true)
        // 마지막 세트를 펼쳐 먼저 완료한다. 뒤에 남은 세트가 없어 다음 세트는 앞으로 돌아가 첫 세트다(#171 F).
        state = state.copy(expandedSetId = sets.last().id, followNextSet = false)
        compose.waitForIdle()
        restActive = true
        val workoutWithSecondDone = workout.copy(
            exercises = workout.exercises.map { block ->
                block.copy(sets = block.sets.map { if (it.id == sets.last().id) it.copy(completedAt = WorkoutSamples.startedAt) else it })
            },
        )
        state = WorkoutSamples.state(workoutWithSecondDone)
        compose.waitForIdle()
        assertEquals(sets[0].id, state.expandedSet?.second?.id)
        val header = bounds(exerciseHeaderTag(sets[0].workoutExerciseId))
        assertTrue("첫 종목 머리가 맨 위가 아님 $header", header.top - visibleTop() in -1f..NEXT_SET_NEAR_TOP.px() + 1f)
        val weight = bounds(fieldTag(sets[0].id, NumberFieldKind.WEIGHT))
        assertTrue(weight.bottom <= visibleBottom())
    }

    private companion object {
        const val REST_BAR = "restBar"
    }
}
