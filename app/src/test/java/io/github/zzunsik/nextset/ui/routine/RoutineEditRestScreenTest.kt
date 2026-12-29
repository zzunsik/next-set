package io.github.zzunsik.nextset.ui.routine

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.Exercise
import io.github.zzunsik.nextset.domain.model.RoutineExercise
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.exercise.TestExercises.benchPress
import io.github.zzunsik.nextset.ui.exercise.TestExercises.plank
import io.github.zzunsik.nextset.ui.exercise.TestExercises.pushUp
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 루틴 편집의 펼친 행 휴식 시간 칸과 행 보조 줄의 휴식 시간(#170). */
@RunWith(RobolectricTestRunner::class)
class RoutineEditRestScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()

    private fun item(id: Long, exercise: Exercise, setCount: Int = 3, target: Target = Target.NONE) =
        RoutineExercise(id, routineId = 1, exercise = exercise, position = id.toInt() - 1, setCount = setCount, target = target)

    private val exercises = listOf(
        item(1, benchPress.copy(restSeconds = 90), setCount = 3, target = Target(weight = Weight.kg(60), repsMin = 10, repsMax = 10)),
        item(2, pushUp.copy(restSeconds = 45), setCount = 3),
        item(3, plank, setCount = 2, target = Target(durationSeconds = 60)),
    )

    private val restChanges = mutableListOf<Pair<Long, Int?>>()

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
                    onRestChange = { id, seconds -> restChanges += id to seconds },
                )
            }
        }
    }

    @Test
    fun captionShowsOnlyACustomRestTime() {
        show(RoutineEditUiState(name = "전신", exercises = exercises, loading = false))

        listOf("3세트 · 60kg × 10회 · 휴식 1:30", "3세트 · 휴식 0:45", "2세트 · 1:00").forEach { caption ->
            compose.onNodeWithTag(ROUTINE_EDIT_LIST_TAG).performScrollToNode(hasText(caption))
            compose.onNodeWithText(caption).assertIsDisplayed()
        }
        compose.onNodeWithText("2세트 · 1:00 · 휴식", substring = true).assertDoesNotExist()
    }

    @Test
    fun expandedRowShowsTheDefaultRestAndPickingSavesIt() {
        show(RoutineEditUiState(name = "전신", exercises = exercises, loading = false, expandedId = 3, defaultRestSeconds = 150))

        val defaultLabel = app.getString(R.string.routine_exercise_rest_default, "2분 30초")
        compose.onNodeWithText(defaultLabel).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.routine_exercise_rest_note)).performScrollTo().assertIsDisplayed()
        compose.assertAccessible()

        compose.onNodeWithText(defaultLabel).performClick()
        // 종목 설정과 같은 대화상자. "기본값 따름"과 정해 둔 값들.
        compose.onNodeWithText("1분 30초").performScrollTo().performClick()
        assertEquals(listOf(3L to 90), restChanges)
        compose.onNodeWithText("1분 30초").assertDoesNotExist()
    }

    @Test
    fun expandedRowShowsTheCustomRestAndCanGoBackToDefault() {
        show(RoutineEditUiState(name = "전신", exercises = exercises, loading = false, expandedId = 1))

        compose.onNodeWithText("1분 30초").performScrollTo().performClick()
        compose.onNodeWithText(app.getString(R.string.routine_exercise_rest_default, "2분")).performClick()
        assertEquals(listOf(1L to null), restChanges)
    }

    /** 종목 설정과 함께 쓰는 대화상자. 저장된 값이 무엇이든 목록은 10초 단위뿐이다(#217). */
    @Test
    fun restDialogOffersOnlyTenSecondSteps() {
        show(RoutineEditUiState(name = "전신", exercises = exercises, loading = false, expandedId = 2))

        compose.onNodeWithText("45초").performScrollTo().performClick()
        compose.onNode(hasText("45초") and hasAnyAncestor(isDialog())).assertDoesNotExist()
        compose.onNode(hasText("50초") and hasAnyAncestor(isDialog())).performScrollTo().assertIsNotSelected()
        compose.onNode(hasText("40초") and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        assertEquals(listOf(2L to 40), restChanges)
    }

    @Test
    fun storedRestIsSelectedInTheDialog() {
        val converted = exercises.map { if (it.id == 2L) it.copy(exercise = it.exercise.copy(restSeconds = 50)) else it }
        show(RoutineEditUiState(name = "전신", exercises = converted, loading = false, expandedId = 2))

        compose.onNodeWithText("50초").performScrollTo().performClick()
        compose.onNode(hasText("50초") and hasAnyAncestor(isDialog())).performScrollTo().assertIsSelected()
    }
}
