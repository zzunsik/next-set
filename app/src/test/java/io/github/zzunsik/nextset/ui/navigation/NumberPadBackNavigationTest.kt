package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.finishedWorkout
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.ui.history.REPORT_LIST_TAG
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.TargetField
import io.github.zzunsik.nextset.ui.routine.targetFieldTag
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.settings.FakeSettingsRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.WORKOUT_LIST_TAG
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * #159: 숫자판이 열린 채 시스템 뒤로 가기를 하면 숫자판만 닫히고 화면은 남는다. 숫자판을 쓰는 세 화면
 * (운동 중, 기록 수정, 루틴 종목 설정)을 앱의 화면 이동 그대로 확인한다. 저장소는 메모리 데이터베이스의 진짜 구현이다.
 */
@RunWith(RobolectricTestRunner::class)
class NumberPadBackNavigationTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** 메모리 데이터베이스. Compose 규칙보다 바깥이라 화면이 사라진 뒤에 닫힌다. */
    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db
    private val app get() = compose.activity

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)

    private fun show() {
        compose.setContent {
            NextSetTheme {
                NextSetNavDisplay(
                    settingsRepository = FakeSettingsRepository(),
                    licenseRepository = FakeLicenseRepository(),
                    exerciseRepository = db.exercises,
                    workoutRepository = db.workouts,
                    routineRepository = db.routines,
                    backupRepository = FakeBackupRepository(),
                )
            }
        }
        waitFor(hasTestTag(HOME_LIST_TAG))
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(matcher.description, TIMEOUT) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private val padClose get() = hasContentDescription(text(R.string.number_pad_close))

    private fun systemBack() {
        compose.runOnUiThread { app.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** 숫자판이 열린 채 뒤로 가기를 하면 숫자판만 닫히고 [screen]이 남는다. */
    private fun backClosesOnlyThePad(screen: SemanticsMatcher) {
        waitFor(padClose)
        systemBack()
        compose.waitUntil("숫자판이 닫힘", TIMEOUT) { !exists(padClose) }
        assertEquals("화면이 남아 있어야 한다", true, exists(screen))
        assertEquals("홈으로 나가지 않아야 한다", false, exists(hasTestTag(HOME_LIST_TAG)))
    }

    @Test
    fun workoutBackWithPadOpenKeepsTheWorkoutScreen() {
        runBlocking {
            val routineId = db.routines.addRoutine("테스트 루틴")
            db.routines.addRoutineExercise(routineId, BENCH, 2, Target(weight = Weight.kg(50), repsMin = 10))
        }
        show()
        val start = text(R.string.home_start_routine_description, "테스트 루틴")
        waitFor(hasContentDescription(start))
        compose.onNodeWithContentDescription(start).performClick()

        // 펼친 첫 세트의 무게를 고친다.
        val weight = hasContentDescription("테스트 벤치 1세트 무게", substring = true)
        waitFor(weight)
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(weight)
        compose.onAllNodes(weight).onFirst().performClick()
        waitFor(padClose)
        compose.onNodeWithText("6").performClick()
        compose.onNodeWithText("0").performClick()

        backClosesOnlyThePad(hasTestTag(WORKOUT_LIST_TAG))
        val workout = runBlocking { db.workouts.observeInProgressWorkout().first() }
        assertNotNull(workout)
        assertEquals(Weight.kg(60).grams, workout!!.exercises.first().sets.first().value.weight?.grams)

        // 숫자판이 닫힌 뒤의 뒤로 가기는 지금처럼 홈으로 간다. 운동은 계속된다.
        systemBack()
        waitFor(hasText(text(R.string.home_resume)))
        assertNotNull(runBlocking { db.workouts.observeInProgressWorkout().first() })
    }

    @Test
    fun historyEditBackWithPadOpenKeepsTheDetail() {
        runBlocking { db.finishedWorkout(Instant.parse("2026-03-09T09:00:00Z"), mapOf(BENCH to listOf(wr(60_000, 10)))) }
        show()
        compose.onNodeWithText(text(R.string.nav_history)).performClick()
        val row = text(R.string.history_row_detail, text(R.string.workout_duration_hours_minutes, 1, 0), 1, "600kg")
        waitFor(hasText(row))
        compose.onNodeWithText(row).performClick()

        waitFor(hasText(text(R.string.report_edit)))
        compose.onNodeWithText(text(R.string.report_edit)).performClick()
        val weight = hasContentDescription("테스트 벤치 1세트 무게", substring = true)
        waitFor(hasTestTag(REPORT_LIST_TAG))
        compose.onNodeWithTag(REPORT_LIST_TAG).performScrollToNode(weight)
        compose.onAllNodes(weight).onFirst().performClick()

        backClosesOnlyThePad(weight)
        // 수정 중인 기록 상세에 남는다.
        compose.onNodeWithText(text(R.string.report_edit_done)).assertExists()

        // 홈으로 돌아가 기록 화면의 화면 상태를 정리한다. 남겨 두면 데이터베이스를 닫은 뒤에도 읽으려 한다.
        // 기록 상세를 나가는 일은 저장소 쓰기 뒤에 끝난다. 기록 목록이 보일 때까지 기다린다.
        systemBack()
        waitFor(hasText(text(R.string.history_add_past)))
        compose.onNodeWithText(text(R.string.nav_home)).performClick()
        waitFor(hasTestTag(HOME_LIST_TAG))
    }

    @Test
    fun routineExerciseBackWithPadOpenKeepsTheSettings() {
        runBlocking {
            val routineId = db.routines.addRoutine("가슴")
            db.routines.addRoutineExercise(routineId, BENCH, 3)
        }
        show()
        compose.onNodeWithContentDescription(text(R.string.home_top_routine_more, "가슴")).performClick()
        compose.onNodeWithText(text(R.string.home_edit)).performClick()
        waitFor(hasText("테스트 벤치"))
        compose.onNodeWithText("테스트 벤치").performClick()

        val target = hasTestTag(targetFieldTag(TargetField.WEIGHT))
        waitFor(target)
        compose.onNode(target).performClick()
        compose.onNodeWithText("6").performClick()

        backClosesOnlyThePad(target)
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
