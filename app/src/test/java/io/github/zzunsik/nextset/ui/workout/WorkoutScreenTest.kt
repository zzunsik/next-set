package io.github.zzunsik.nextset.ui.workout

import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.*
import androidx.compose.runtime.*
import android.view.View
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.WorkoutSamples.block
import io.github.zzunsik.nextset.ui.workout.WorkoutSamples.done
import io.github.zzunsik.nextset.ui.workout.WorkoutSamples.todo
import io.github.zzunsik.nextset.ui.workout.WorkoutSamples.workout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE

/** 운동 중 화면의 그리기와 누르기. 상태는 [WorkoutSamples]의 지어낸 값이다. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class WorkoutScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private lateinit var view: View

    private fun show(state: WorkoutUiState, actions: WorkoutActions = WorkoutActions(), restActive: Boolean = false) {
        var shown by mutableStateOf(state)
        compose.setContent {
            view = LocalView.current
            NextSetTheme {
                WorkoutScreen(shown, WorkoutSamples.now, actions.copy(onSelectSet = { id ->
                    actions.onSelectSet(id)
                    shown = shown.copy(expandedSetId = if (shown.expandedSet?.second?.id == id) null else id,
                        followNextSet = false, numberPad = null)
                }), restActive = restActive)
            }
        }
    }

    private fun scrollTo(tag: String) {
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(hasTestTag(tag))
    }

    private fun selectSet(id: Long) {
        scrollTo(setRowTag(id))
        compose.onNodeWithTag(setRowTag(id)).performClick()
    }

    @Test
    fun inputFieldsFollowTheRecordType() {
        val state = WorkoutSamples.typical()
        show(state)
        val (bench, pullUp, plank) = state.exercises
        scrollTo(fieldTag(bench.sets[2].id, NumberFieldKind.WEIGHT))
        compose.onNodeWithTag(fieldTag(bench.sets[2].id, NumberFieldKind.WEIGHT)).assertIsDisplayed()
        scrollTo(fieldTag(bench.sets[2].id, NumberFieldKind.REPS))
        compose.onNodeWithTag(fieldTag(bench.sets[2].id, NumberFieldKind.REPS)).assertIsDisplayed()
        // 목표 횟수는 한 값이다. 예전 범위 값(8~12)은 하한을 보인다(#153).
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(hasText(app.getString(R.string.workout_target_reps, "8")))
        compose.onNodeWithText(app.getString(R.string.workout_target_reps, "8")).assertIsDisplayed()

        selectSet(pullUp.sets[0].id)
        scrollTo(fieldTag(pullUp.sets[0].id, NumberFieldKind.REPS))
        compose.onNodeWithTag(fieldTag(pullUp.sets[0].id, NumberFieldKind.REPS)).assertIsDisplayed()
        compose.onNodeWithTag(fieldTag(pullUp.sets[0].id, NumberFieldKind.WEIGHT)).assertDoesNotExist()

        selectSet(plank.sets[0].id)
        scrollTo(fieldTag(plank.sets[0].id, NumberFieldKind.DURATION))
        compose.onNodeWithTag(fieldTag(plank.sets[0].id, NumberFieldKind.DURATION)).assertIsDisplayed()
        compose.onNodeWithContentDescription("플랭크 1세트 시간, 1:00").assertExists()
        compose.onNodeWithTag(fieldTag(plank.sets[0].id, NumberFieldKind.REPS)).assertDoesNotExist()
    }

    @Test
    fun expandedRowShowsNumberPreviousRecordValuesAndCompletion() {
        val state = WorkoutSamples.typical()
        show(state)
        val bench = state.exercises[0]
        scrollTo(CURRENT_SET_TAG)
        compose.onNodeWithContentDescription(app.getString(R.string.workout_set_collapse, 3)).assertExists()
        compose.onNodeWithText("지난번", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("벤치 프레스 3세트 무게, 62.5").assertExists()
        scrollTo(checkTag(bench.sets[0].id))
        compose.onNodeWithTag(checkTag(bench.sets[0].id)).assertIsOn()
        scrollTo(checkTag(bench.sets[2].id))
        compose.onNodeWithTag(checkTag(bench.sets[2].id)).assertIsEnabled()
    }

    @Test
    fun nextSetExpandsAtItsOwnPositionWithThePreviousRecord() {
        show(WorkoutSamples.typical())
        scrollTo(CURRENT_SET_TAG)
        compose.onNodeWithTag(CURRENT_SET_TAG).assertIsDisplayed()
        compose.onNodeWithText("지난번", substring = true).assertDoesNotExist()
    }

    @Test
    fun focusedValueRemainsVisibleWhileTheNumberPadIsOpen() {
        val state = WorkoutSamples.typical(numberPadOn = 3L to NumberFieldKind.REPS)
        show(state)
        compose.onNodeWithTag(CURRENT_SET_TAG).assertExists()
        compose.onNodeWithTag(fieldTag(3L, NumberFieldKind.REPS)).assertIsDisplayed()
        compose.onNodeWithContentDescription(app.getString(R.string.number_pad_close)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.workout_next_exercise)).assertDoesNotExist()
    }

    @Test
    fun focusedSetFarDownTheListIsBroughtAboveTheNumberPad() {
        val blocks = Array(12) { index -> block(index.toLong() + 1, "테스트 종목 " + index,
            listOf(todo(null, index + 1)), RecordType.REPS) }
        val id = blocks.last().sets.first().id
        show(WorkoutSamples.state(workout(*blocks), numberPadOn = id to NumberFieldKind.REPS))
        compose.onNodeWithTag(fieldTag(id, NumberFieldKind.REPS)).assertIsDisplayed()
        compose.onNodeWithContentDescription(app.getString(R.string.number_pad_close)).assertIsDisplayed()
    }

    @Test
    fun nextSetWithoutValuesOffersDirectInput() {
        val clicked = mutableListOf<Pair<Long, NumberFieldKind>>()
        val pullUp = block(1, "풀업", listOf(todo(null, null)), RecordType.REPS)
        show(WorkoutSamples.state(workout(pullUp)), WorkoutActions(onFieldClick = { id, kind -> clicked += id to kind }))
        scrollTo(fieldTag(pullUp.sets[0].id, NumberFieldKind.REPS))
        compose.onNodeWithText(app.getString(R.string.next_set_enter_value), useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag(fieldTag(pullUp.sets[0].id, NumberFieldKind.REPS)).performClick()
        assertEquals(listOf(pullUp.sets[0].id to NumberFieldKind.REPS), clicked)
        compose.onNodeWithTag(checkTag(pullUp.sets[0].id)).assertIsNotEnabled()
    }

    @Test
    fun allDoneOffersToFinish() {
        var finished = 0
        val state = WorkoutSamples.allDone()
        show(state, WorkoutActions(onFinish = { finished++ }))
        state.exercises.forEach { block ->
            scrollTo(exerciseHeaderTag(block.id))
            compose.onNode(hasContentDescription(app.getString(R.string.exercise_header_all_done)) and
                hasAnyAncestor(hasTestTag(exerciseHeaderTag(block.id)))).assertExists()
        }
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(hasText(app.getString(R.string.next_set_all_done)))
        compose.onNodeWithText(app.getString(R.string.next_set_all_done)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.next_set_finish)).performClick()
        assertEquals(1, finished)
    }

    @Test
    fun emptyWorkoutAsksForAnExercise() {
        var added = 0
        show(WorkoutSamples.empty(), WorkoutActions(onAddExercise = { added++ }))
        compose.onNodeWithText(app.getString(R.string.workout_empty_title)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.workout_empty)).assertIsDisplayed()
        compose.onNodeWithText("/0").assertIsDisplayed()
        compose.onNode(SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo,
            androidx.compose.ui.semantics.ProgressBarRangeInfo(0f, 0f..1f),
        )).assertIsDisplayed()
        compose.onNodeWithTag(CURRENT_SET_TAG).assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.workout_add_exercise)).performClick()
        assertEquals(1, added)
    }

    @Test
    fun recordBadgeIsShownOnTheSetThatBeatTheRecord() {
        val state = WorkoutSamples.typical()
        show(state)
        scrollTo(setRowTag(state.exercises[0].sets[1].id))
        compose.onNodeWithContentDescription(app.getString(R.string.record_badge)).assertIsDisplayed()
    }

    @Test
    fun checkAndFieldsReportTheirSet() {
        val checked = mutableListOf<Long>()
        val clicked = mutableListOf<Pair<Long, NumberFieldKind>>()
        val state = WorkoutSamples.typical()
        show(state, WorkoutActions(onCheck = { checked += it }, onFieldClick = { id, kind -> clicked += id to kind }))
        val set = state.exercises[0].sets[2]
        scrollTo(checkTag(set.id))
        compose.onNodeWithTag(checkTag(set.id)).performClick()
        scrollTo(fieldTag(set.id, NumberFieldKind.REPS))
        compose.onNodeWithTag(fieldTag(set.id, NumberFieldKind.REPS)).performClick()
        assertEquals(listOf(set.id), checked)
        assertEquals(listOf(set.id to NumberFieldKind.REPS), clicked)
    }

    @Test
    fun selectingAnotherRowReplacesTheExpandedSetAndCanCollapseIt() {
        val state = WorkoutSamples.typical()
        show(state)
        val doneSet = state.exercises[0].sets[0]
        selectSet(doneSet.id)
        scrollTo(fieldTag(doneSet.id, NumberFieldKind.WEIGHT))
        compose.onNodeWithTag(fieldTag(doneSet.id, NumberFieldKind.WEIGHT)).assertIsDisplayed()
        compose.onNodeWithTag(fieldTag(state.nextSet!!.setId, NumberFieldKind.WEIGHT)).assertDoesNotExist()
        scrollTo(checkTag(doneSet.id))
        compose.onNodeWithText(app.getString(R.string.workout_set_uncomplete)).assertIsDisplayed()
        scrollTo(CURRENT_SET_TAG)
        compose.onNodeWithContentDescription(app.getString(R.string.workout_set_collapse, 1)).performClick()
        compose.onNodeWithTag(CURRENT_SET_TAG).assertDoesNotExist()
    }

    @Test
    fun panelStepButtonsReportTheFieldAndDirection() {
        val steps = mutableListOf<Triple<Long, NumberFieldKind, Int>>()
        val state = WorkoutSamples.typical()
        show(state, WorkoutActions(onAdjust = { id, kind, direction -> steps += Triple(id, kind, direction) }))
        val id = state.nextSet!!.setId
        scrollTo(fieldTag(id, NumberFieldKind.WEIGHT))
        compose.onNodeWithContentDescription("무게 늘리기").performClick()
        scrollTo(fieldTag(id, NumberFieldKind.REPS))
        compose.onNodeWithContentDescription("횟수 줄이기").performClick()
        assertEquals(listOf(Triple(id, NumberFieldKind.WEIGHT, 1), Triple(id, NumberFieldKind.REPS, -1)), steps)
    }

    @Test
    fun nextExerciseBarScrollsWithoutChangingTheSelectedSet() {
        val selected = mutableListOf<Long>()
        val state = WorkoutSamples.typical()
        show(state, WorkoutActions(onSelectSet = { selected += it }))
        compose.onNodeWithText(app.getString(R.string.workout_next_exercise)).performClick()
        compose.onNodeWithTag(exerciseHeaderTag(state.exercises[1].id)).assertIsDisplayed()
        assertEquals(emptyList<Long>(), selected)
    }

    @Test
    fun nextExerciseBarIsHiddenWhileResting() {
        show(WorkoutSamples.typical(), restActive = true)
        compose.onNodeWithText(app.getString(R.string.workout_next_exercise)).assertDoesNotExist()
    }

    @Test
    fun keepsTheScreenOn() {
        show(WorkoutSamples.typical())
        compose.waitForIdle()
        assertTrue("운동 중에는 화면이 저절로 꺼지지 않는다(LOG-12)", view.keepScreenOn)
    }

    @Test
    fun finishQuestionsFollowTheDesignOrder() {
        val answers = mutableListOf<String>()
        val actions = WorkoutActions(
            onDiscardConfirm = { answers += "discard" },
            onIncompleteConfirm = { answers += "finish" },
            onRoutineChangeAnswer = { answers += "apply=$it" },
            onDismissDialog = { answers += "dismiss" },
        )
        val typical = WorkoutSamples.typical()

        show(typical.copy(dialog = WorkoutDialog.IncompleteSets(5)), actions)
        compose.onNodeWithText(app.getString(R.string.finish_incomplete, 5)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.finish_keep_going)).performClick()
        assertEquals(listOf("dismiss"), answers)
    }

    @Test
    fun routineChangeQuestionHasTwoAnswers() {
        val answers = mutableListOf<Boolean>()
        show(
            WorkoutSamples.allDone().copy(dialog = WorkoutDialog.RoutineChange),
            WorkoutActions(onRoutineChangeAnswer = { answers += it }),
        )
        compose.onNodeWithText(app.getString(R.string.finish_routine_change)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.finish_this_time)).performClick()
        compose.onNodeWithText(app.getString(R.string.finish_apply_routine)).performClick()
        assertEquals(listOf(false, true), answers)
    }

    @Test
    fun noCompletedSetsOffersToDiscard() {
        var discarded = 0
        show(WorkoutSamples.empty().copy(dialog = WorkoutDialog.NoCompletedSets), WorkoutActions(onDiscardConfirm = { discarded++ }))
        compose.onNodeWithText(app.getString(R.string.finish_no_completed)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.finish_discard)).performClick()
        assertEquals(1, discarded)
    }

    @Test
    fun prefilledValuesAreDimmedButEnteredOnesAreNot() {
        // 같은 값이라도 미리 채운 칸만 `suggested`에 든다. 화면은 이 집합으로 색을 고른다.
        val bench = block(
            1, "벤치 프레스", listOf(todo(60.0, 10), todo(60.0, 12)),
            target = Target(weight = WorkoutSamples.kg(60.0), repsMin = 10),
        )
        val state = WorkoutSamples.state(workout(bench), previous = mapOf(1L to listOf(SetValue(WorkoutSamples.kg(60.0), 10))))
        assertEquals(setOf(NumberFieldKind.WEIGHT, NumberFieldKind.REPS), state.exercises[0].sets[0].suggested)
        assertEquals("12회는 직접 고친 값이다", setOf(NumberFieldKind.WEIGHT), state.exercises[0].sets[1].suggested)
        assertFalse(state.exercises[0].sets[1].completed)
        show(state)
        selectSet(state.exercises[0].sets[1].id)
        scrollTo(fieldTag(state.exercises[0].sets[1].id, NumberFieldKind.REPS))
        compose.onNodeWithContentDescription("벤치 프레스 2세트 횟수, 12").assertIsDisplayed()
        val doneRow = block(2, "덤벨 플라이", listOf(done(14.0, 12)))
        assertTrue(WorkoutSamples.state(workout(doneRow)).exercises[0].sets[0].completed)
    }

    /** 종목 머리의 휴식 시간 고르기(REST-03). 저장된 값이 무엇이든 목록은 10초 단위뿐이다(#217). */
    @Test
    fun restTimeDialogOffersOnlyTenSecondSteps() {
        val picked = mutableListOf<Pair<String, Int?>>()
        show(
            WorkoutSamples.typical().copy(dialog = WorkoutDialog.RestTime("test-bench", "벤치 프레스", restSeconds = 75)),
            WorkoutActions(onRestTimeChange = { id, seconds -> picked += id to seconds }),
        )
        fun option(label: String) = compose.onNode(hasText(label) and hasAnyAncestor(isDialog()))
        option("1분 15초").assertDoesNotExist()
        option("1분 10초").performScrollTo().performClick()
        assertEquals(listOf<Pair<String, Int?>>("test-bench" to 70), picked)
    }

    @Test
    fun restTimeDialogSelectsTheStoredValue() {
        show(
            WorkoutSamples.typical().copy(dialog = WorkoutDialog.RestTime("test-bench", "벤치 프레스", restSeconds = 80)),
            WorkoutActions(),
        )
        compose.onNode(hasText("1분 20초") and hasAnyAncestor(isDialog())).performScrollTo().assertIsSelected()
    }
}
