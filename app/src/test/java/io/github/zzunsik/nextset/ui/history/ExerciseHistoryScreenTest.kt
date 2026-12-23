package io.github.zzunsik.nextset.ui.history

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 종목별 기록 화면(HIST-10~HIST-13). */
@RunWith(RobolectricTestRunner::class)
class ExerciseHistoryScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private val opened = mutableListOf<Long>()
    private var edits = 0

    private fun set(state: ExerciseHistoryUiState) {
        compose.setContent {
            NextSetTheme {
                ExerciseHistoryScreen(state = state, onBack = {}, onEdit = { edits++ }, onOpenWorkout = { opened += it })
            }
        }
    }

    @Test
    fun showsTheRecordTrendAndRows() {
        set(ExerciseHistorySamples.bench)
        compose.onNodeWithText("80kg × 5").assertIsDisplayed()
        // 그래프는 낭독기에 문장 하나로 읽힌다.
        compose.onNodeWithContentDescription(
            app.getString(R.string.exercise_trend_description, 8, app.getString(R.string.exercise_trend_weight), "70kg", "77.5kg", "80kg"),
        ).assertIsDisplayed()
        compose.onNodeWithTag(EXERCISE_HISTORY_LIST_TAG).performScrollToNode(hasText(app.getString(R.string.exercise_history_count, 3)))
        compose.assertAccessible()
    }

    @Test
    fun aRowOpensItsWorkout() {
        set(ExerciseHistorySamples.bench)
        compose.onNodeWithTag(EXERCISE_HISTORY_LIST_TAG).performScrollToNode(hasText("77.5×5 · 77.5×5 · 75×6"))
        compose.onNodeWithText("77.5×5 · 77.5×5 · 75×6").performClick()
        assertEquals(listOf(3L), opened)
    }

    @Test
    fun manySetsAreShortened() {
        set(ExerciseHistorySamples.bench)
        val text = "75×6 · 75×6 · 75×5 · 70×8 · 70×8 · 70×8 · 65×10 · 65×10 · 외 2세트"
        compose.onNodeWithTag(EXERCISE_HISTORY_LIST_TAG).performScrollToNode(hasText(text))
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun onlyCustomExercisesHaveEdit() {
        set(ExerciseHistorySamples.customSingle)
        compose.onNodeWithText(app.getString(R.string.exercise_history_edit)).performClick()
        assertEquals(1, edits)
        compose.onNodeWithContentDescription(
            app.getString(R.string.exercise_trend_description_single, app.getString(R.string.exercise_trend_duration), "0:45"),
        ).assertIsDisplayed()
    }

    @Test
    fun builtinExercisesHaveNoEdit() {
        set(ExerciseHistorySamples.bench)
        compose.onNodeWithText(app.getString(R.string.exercise_history_edit)).assertDoesNotExist()
    }

    @Test
    fun withoutRecordsItSaysSo() {
        set(ExerciseHistorySamples.empty)
        compose.onNodeWithText(app.getString(R.string.exercise_history_empty)).assertIsDisplayed()
        compose.assertAccessible()
    }
}
