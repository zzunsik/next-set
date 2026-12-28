package io.github.zzunsik.nextset.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 새 루틴을 만들고 홈으로 돌아오면 "내 루틴"에 바로 보인다(HOME-04, #211).
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 이름은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class HomeNewRoutineTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val app get() = compose.activity
    private val db get() = dbRule.db

    private fun show() {
        compose.setContent {
            NextSetTheme {
                NextSetNavDisplay(
                    settingsRepository = db.settings,
                    licenseRepository = FakeLicenseRepository(),
                    exerciseRepository = db.exercises,
                    workoutRepository = db.workouts,
                    routineRepository = db.routines,
                    backupRepository = FakeBackupRepository(),
                )
            }
        }
    }

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(matcher.description, TIMEOUT) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun scrollTo(matcher: SemanticsMatcher) {
        waitFor(hasTestTag(HOME_LIST_TAG))
        compose.onNodeWithTag(HOME_LIST_TAG).performScrollToNode(matcher)
    }

    /** 목록의 행. 맨 위 면에는 없는 순서 번호("01")로 가린다. */
    private fun row(number: String, name: String) = hasText(number) and hasText(name)

    private fun routines() = runBlocking { db.routines.observeRoutines().first() }

    private fun back() = compose.runOnUiThread { app.onBackPressedDispatcher.onBackPressed() }

    /** 루틴 넷과 끝낸 운동 하나. 통계 카드가 "내 루틴" 위에 놓여 목록 끝이 화면 밖으로 밀린다. */
    private fun seedRoutinesAndHistory() = runBlocking {
        val first = db.routines.addRoutine("가슴 루틴")
        db.routines.addRoutineExercise(first, BENCH, 2)
        listOf("등 루틴", "하체 루틴", "어깨 루틴").forEach { db.routines.addRoutine(it) }
        val workout = db.workouts.startFromRoutine(first, at(0))
        val set = db.workouts.observeWorkout(workout).first()!!.exercises.first().sets.first()
        db.workouts.completeSet(set.id, at(1))
        db.workouts.finishWorkout(workout, at(30))
    }

    private fun openNewRoutine() {
        scrollTo(hasText(text(R.string.routine_new)))
        compose.onNodeWithText(text(R.string.routine_new)).performClick()
        waitFor(hasText(text(R.string.routine_no_exercises)))
    }

    @Test
    fun firstRoutineIsOnTheTopCardAndInTheList() {
        show()
        waitFor(hasText(text(R.string.routine_create)))
        compose.onNodeWithText(text(R.string.routine_create)).performClick()
        waitFor(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput("전신 루틴")
        back()

        waitFor(hasText(text(R.string.home_next_label)))
        waitFor(hasContentDescription(text(R.string.home_start_routine_description, "전신 루틴")))
        assertEquals("내 루틴 제목", 1, compose.onAllNodes(hasText(text(R.string.home_other_routines))).fetchSemanticsNodes().size)
        compose.onNode(row("01", "전신 루틴")).assertIsDisplayed()
    }

    @Test
    fun returningFromANewRoutineShowsItsRow() {
        seedRoutinesAndHistory()
        show()
        waitFor(hasText(text(R.string.home_this_week)))
        openNewRoutine()
        compose.onNode(hasSetTextAction()).performTextInput("전신 루틴")
        back()

        waitFor(hasTestTag(HOME_LIST_TAG))
        settle()
        val shown = compose.onAllNodes(row("05", "전신 루틴")).fetchSemanticsNodes().size
        assertEquals("새 루틴 행이 그려져 있다", 1, shown)
        compose.onNode(row("05", "전신 루틴")).assertIsDisplayed()
    }

    @Test
    fun leavingANewRoutineBlankKeepsTheListWhereItWas() {
        seedRoutinesAndHistory()
        show()
        waitFor(hasText(text(R.string.home_this_week)))
        scrollTo(hasText(text(R.string.routine_new)))
        val before = compose.onNodeWithText(text(R.string.routine_new)).getUnclippedBoundsInRoot().top
        openNewRoutine()
        back()

        waitFor(hasTestTag(HOME_LIST_TAG))
        settle()
        assertEquals(listOf("가슴 루틴", "등 루틴", "하체 루틴", "어깨 루틴"), routines().map { it.name })
        assertEquals(before, compose.onNodeWithText(text(R.string.routine_new)).getUnclippedBoundsInRoot().top)
    }

    /** 데이터베이스를 읽고 목록이 움직일 시간을 준다. 데이터베이스는 Compose가 기다리지 않는 스레드에서 돈다. */
    private fun settle() = repeat(20) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
