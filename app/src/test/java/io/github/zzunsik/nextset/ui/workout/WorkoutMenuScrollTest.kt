package io.github.zzunsik.nextset.ui.workout

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.model.WorkoutSet
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 숫자판을 연 채 위쪽 종목의 메뉴로 목록을 바꿔도 보던 자리에 머문다(#157).
 *
 * 숫자판은 마지막 종목의 첫 세트에 열려 있고, 목록은 위로 올려 첫 종목을 본다. 첫 종목 메뉴에서 마지막 세트를 지우거나
 * 첫 종목에 세트를 더하면 숫자판 세트의 목록 자리만 바뀐다. 이때 목록이 숫자판 세트로 뛰어내리면 안 된다.
 * 종목 이름과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class WorkoutMenuScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()

    private val workout: Workout = WorkoutSamples.run {
        workout(
            block(1, "벤치 프레스", List(2) { todo(40.0, 10) }),
            block(2, "바벨 로우", List(4) { todo(50.0, 8) }),
            block(3, "숄더 프레스", List(4) { todo(20.0, 12) }),
            block(4, "스쿼트", List(4) { todo(60.0, 8) }),
        )
    }
    private val first = workout.exercises.first()
    private val focused = workout.exercises.last().sets.first().id

    private val added = WorkoutSet(ADDED_SET_ID, first.id, first.sets.size, SetValue(null, null), null)

    private fun stateOf(workout: Workout): WorkoutUiState = WorkoutSamples.state(workout, numberPadOn = focused to NumberFieldKind.WEIGHT)

    private var firstSets: List<WorkoutSet> = first.sets
    private var state: WorkoutUiState by mutableStateOf(stateOf(workout))
    private lateinit var listState: LazyListState

    /** 첫 종목의 세트를 [change]로 바꾼 운동을 화면 상태로 넣는다. 숫자판은 그대로 열려 있다. */
    private fun changeFirst(change: (List<WorkoutSet>) -> List<WorkoutSet>) {
        firstSets = change(firstSets)
        state = stateOf(workout.copy(exercises = workout.exercises.map { if (it.id == first.id) it.copy(sets = firstSets) else it }))
    }

    private fun show() {
        compose.setContent {
            NextSetTheme {
                listState = rememberLazyListState()
                WorkoutScreen(
                    state = state, now = WorkoutSamples.now, listState = listState,
                    actions = WorkoutActions(
                        onDeleteLastSet = { id -> if (id == first.id) changeFirst { it.dropLast(1) } },
                        onAddSet = { id -> if (id == first.id) changeFirst { it + added } },
                    ),
                )
            }
        }
        compose.waitForIdle()
        // 숫자판 세트가 먼저 보이고, 사용자가 목록을 맨 위로 올린다.
        compose.onNodeWithTag(fieldTag(focused, NumberFieldKind.WEIGHT)).assertIsDisplayed()
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToIndex(0)
        compose.waitForIdle()
        assertEquals(0 to 0, position())
    }

    private fun position() = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset

    private fun openFirstMenu() {
        compose.onNodeWithContentDescription(app.getString(R.string.exercise_header_more, first.exercise.nameKo)).performClick()
    }

    /** 바뀐 뒤에도 보던 자리([before])에 있고, 사용자가 조금 내리면 그 자리에 머문다. */
    private fun assertStaysWhereTheUserLooks(indexBefore: Int?, before: Pair<Int, Int>) {
        compose.waitForIdle()
        assertNotEquals("숫자판 세트의 목록 자리가 바뀌어야 재현이다", indexBefore, state.listIndexOf(focused))
        assertEquals("목록이 숫자판 세트로 뛰었다", before, position())
        compose.runOnIdle { runBlocking { listState.scrollToItem(before.first + 1, 40) } }
        compose.waitForIdle()
        assertEquals("내린 자리에서 되돌아갔다", before.first + 1 to 40, position())
    }

    @Test
    fun deletingLastSetFromTheMenuDoesNotJumpToTheNumberPadSet() {
        show()
        val before = state.listIndexOf(focused)
        openFirstMenu()
        compose.onNodeWithText(app.getString(R.string.exercise_delete_last_set)).performClick()
        assertStaysWhereTheUserLooks(before, 0 to 0)
        compose.onNodeWithTag(exerciseHeaderTag(first.id)).assertIsDisplayed()
    }

    @Test
    fun addingASetAboveDoesNotJumpToTheNumberPadSet() {
        show()
        val add = hasContentDescription(app.getString(R.string.set_add_description, first.exercise.nameKo))
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(add)
        compose.waitForIdle()
        val before = state.listIndexOf(focused)
        val shown = position()
        compose.onNode(add).performClick()
        assertStaysWhereTheUserLooks(before, shown)
    }

    private companion object {
        const val ADDED_SET_ID = 10_000L
    }
}
