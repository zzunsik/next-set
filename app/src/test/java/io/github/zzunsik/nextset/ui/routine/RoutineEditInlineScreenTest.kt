package io.github.zzunsik.nextset.ui.routine

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.domain.model.Exercise
import io.github.zzunsik.nextset.domain.model.RoutineExercise
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.component.NumberPadField
import io.github.zzunsik.nextset.ui.component.NumberPadSession
import io.github.zzunsik.nextset.ui.exercise.EXERCISE_LIST_TAG
import io.github.zzunsik.nextset.ui.exercise.TestExercises.benchPress
import io.github.zzunsik.nextset.ui.exercise.TestExercises.plank
import io.github.zzunsik.nextset.ui.exercise.TestExercises.pushUp
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.settings.FakeSettingsRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 루틴 편집의 펼친 행(#154)을 상태로 그려 본다. */
@RunWith(RobolectricTestRunner::class)
class RoutineEditInlineScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()

    private fun item(id: Long, exercise: Exercise, setCount: Int = 3, target: Target = Target.NONE) =
        RoutineExercise(id, routineId = 1, exercise = exercise, position = id.toInt() - 1, setCount = setCount, target = target)

    private val exercises = listOf(
        item(1, benchPress, setCount = 4, target = Target(weight = Weight.kg(60), repsMin = 8, repsMax = 8)),
        item(2, pushUp, setCount = 1),
        item(3, plank),
    )

    private val toggled = mutableListOf<Long>()
    private val setChanges = mutableListOf<Pair<Long, Int>>()
    private val fieldClicks = mutableListOf<Pair<Long, TargetField>>()

    private fun show(state: RoutineEditUiState) {
        compose.setContent {
            NextSetTheme {
                RoutineEditScreen(
                    state = state,
                    onBack = {},
                    onNameChange = {},
                    onAddExercise = {},
                    onOpenExercise = {},
                    onReorder = {},
                    onDelete = {},
                    onToggleExercise = { toggled += it },
                    onSetCountChange = { id, delta -> setChanges += id to delta },
                    onFieldClick = { id, field -> fieldClicks += id to field },
                )
            }
        }
    }

    @Test
    fun collapsedRowsHaveAnExpandButtonAndNoFields() {
        show(RoutineEditUiState(name = "전신", exercises = exercises, loading = false))

        compose.onNodeWithContentDescription(app.getString(R.string.routine_exercise_expand, pushUp.nameKo)).performClick()
        assertEquals(listOf(2L), toggled)
        compose.onNodeWithTag(routineTargetFieldTag(1, TargetField.WEIGHT)).assertDoesNotExist()
        compose.onNodeWithContentDescription(app.getString(R.string.routine_exercise_sets_increase)).assertDoesNotExist()
        compose.assertAccessible()
    }

    @Test
    fun expandedRowShowsSetCountAndTargetFieldsForItsRecordType() {
        show(RoutineEditUiState(name = "전신", exercises = exercises, loading = false, expandedId = 1))

        compose.onNodeWithContentDescription(app.getString(R.string.routine_exercise_collapse, benchPress.nameKo)).assertIsDisplayed()
        compose.onNodeWithContentDescription("4세트").assertIsDisplayed()
        compose.onNodeWithTag(routineTargetFieldTag(1, TargetField.WEIGHT)).assertIsDisplayed()
        compose.onNodeWithTag(routineTargetFieldTag(1, TargetField.REPS)).assertIsDisplayed()
        compose.onNodeWithTag(routineTargetFieldTag(1, TargetField.DURATION)).assertDoesNotExist()
        compose.onNodeWithContentDescription(
            app.getString(R.string.number_field_description, app.getString(R.string.routine_target_weight_label), "60"),
        ).assertIsDisplayed()
        compose.assertAccessible()

        compose.onNodeWithContentDescription(app.getString(R.string.routine_exercise_sets_increase)).performClick()
        compose.onNodeWithTag(routineTargetFieldTag(1, TargetField.REPS)).performClick()
        assertEquals(listOf(1L to 1), setChanges)
        assertEquals(listOf(1L to TargetField.REPS), fieldClicks)
    }

    @Test
    fun expandedRowWithOneSetHasDecreaseDisabled() {
        show(RoutineEditUiState(name = "전신", exercises = exercises, loading = false, expandedId = 2))

        compose.onNodeWithContentDescription(app.getString(R.string.routine_exercise_sets_decrease)).assertIsNotEnabled()
        compose.onNodeWithTag(routineTargetFieldTag(2, TargetField.REPS)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(routineTargetFieldTag(2, TargetField.WEIGHT)).assertDoesNotExist()
    }

    @Test
    fun durationRowOpensTheNumberPadBelow() {
        val target = Target.NONE
        show(
            RoutineEditUiState(
                name = "전신",
                exercises = exercises,
                loading = false,
                expandedId = 3,
                numberPad = NumberPadSession.open(
                    listOf(
                        NumberPadField(
                            TargetField.DURATION,
                            TargetField.DURATION.kind,
                            target.amountOf(TargetField.DURATION),
                        ),
                    ),
                    0,
                ),
            ),
        )
        compose.onNodeWithTag(ROUTINE_EDIT_LIST_TAG).performScrollToNode(hasTestTag(routineTargetFieldTag(3, TargetField.DURATION)))
        compose.onNodeWithTag(routineTargetFieldTag(3, TargetField.DURATION)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.number_pad_done)).assertIsDisplayed()
    }

    /** 함께 더한 다음 종목이 남아 있으면 마지막 칸에서도 숫자판 키가 "완료"가 아니라 "다음"이다. */
    @Test
    fun lastFieldShowsNextWhileAnotherAddedExerciseRemains() {
        show(
            RoutineEditUiState(
                name = "전신",
                exercises = exercises,
                loading = false,
                expandedId = 2,
                hasNextToFill = true,
                numberPad = NumberPadSession.open(listOf(NumberPadField(TargetField.REPS, TargetField.REPS.kind, null)), 0),
            ),
        )
        compose.onNodeWithText(app.getString(R.string.number_pad_next)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.number_pad_done)).assertDoesNotExist()
    }
}

/**
 * 완료 기준(#154): 새 루틴에서 종목 셋을 고른 뒤 화면을 옮기지 않고 세 종목의 세트 수와 목표를 적고, 다시 열어도 값이 남아 있다.
 * 앱의 화면 이동 그대로 한다.
 */
@RunWith(RobolectricTestRunner::class)
class RoutineEditInlineFlowTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = false)

    private val app get() = compose.activity
    private val repository = FakeRoutineRepository()

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)

    private fun key(label: String) = compose.onNodeWithText(label).performClick()

    @Test
    fun threePickedExercisesAreFilledInPlaceAndKept() {
        compose.setContent {
            NextSetTheme {
                NextSetNavDisplay(
                    settingsRepository = FakeSettingsRepository(),
                    licenseRepository = FakeLicenseRepository(),
                    exerciseRepository = repository.exercises,
                    workoutRepository = dbRule.db.workouts,
                    routineRepository = repository,
                    backupRepository = FakeBackupRepository(),
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(HOME_LIST_TAG)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text(R.string.routine_create)).performClick()
        compose.onNodeWithText(text(R.string.routine_add_exercise)).performScrollTo().performClick()
        listOf(benchPress, pushUp, plank).forEach { exercise ->
            compose.onNodeWithTag(EXERCISE_LIST_TAG).performScrollToNode(hasText(exercise.nameKo))
            compose.onNodeWithText(exercise.nameKo).performClick()
        }
        compose.onNodeWithText(text(R.string.exercise_add_selected, 3)).performClick()

        // 새로 더한 첫 종목(벤치 프레스)이 펼쳐져 있다.
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription(text(R.string.routine_exercise_collapse, benchPress.nameKo)))
                .fetchSemanticsNodes().isNotEmpty()
        }
        val ids = repository.itemsOf(repository.routines.value.single().id).map { it.id }
        compose.onNodeWithContentDescription(text(R.string.routine_exercise_sets_increase)).performClick()
        compose.onNodeWithTag(routineTargetFieldTag(ids[0], TargetField.WEIGHT)).performClick()
        key("6"); key("0"); key(text(R.string.number_pad_next)); key("8")
        // 마지막 칸이지만 다음 종목이 있어 "다음"이다.
        key(text(R.string.number_pad_next))
        key("1"); key("5"); key(text(R.string.number_pad_next))
        key("4"); key("5"); key(text(R.string.number_pad_done))
        compose.onNodeWithText(text(R.string.number_pad_done)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.routine_add_exercise)).assertIsDisplayed()

        compose.onNodeWithContentDescription(text(R.string.navigate_back)).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(HOME_LIST_TAG)).fetchSemanticsNodes().isNotEmpty() }
        val name = text(R.string.routine_new)
        compose.onNodeWithContentDescription(text(R.string.home_routine_more, name)).performClick()
        compose.onNodeWithText(text(R.string.home_edit)).performClick()

        listOf("4세트 · 60kg × 8회", "3세트 · 15회", "3세트 · 0:45").forEach { caption ->
            compose.onNodeWithTag(ROUTINE_EDIT_LIST_TAG).performScrollToNode(hasText(caption))
            compose.onNodeWithText(caption).assertIsDisplayed()
        }
        assertEquals(
            listOf(
                Target(weight = Weight.kg(60), repsMin = 8, repsMax = 8),
                Target(repsMin = 15, repsMax = 15),
                Target(durationSeconds = 45),
            ),
            repository.itemsOf(repository.routines.value.single().id).map { it.target },
        )
    }
}
