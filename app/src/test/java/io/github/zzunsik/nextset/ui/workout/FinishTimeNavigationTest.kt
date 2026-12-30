package io.github.zzunsik.nextset.ui.workout

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutEffects
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.rest.ForgottenWorkoutStore
import io.github.zzunsik.nextset.ui.navigation.ExternalOpen
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 끝내기를 잊은 운동(#255)의 화면 이동: 홈의 표시, 이어서 하기, 알림, 끝내고 새로 시작. 앱의 화면 이동을 그대로 지나간다.
 * 앱의 화면은 실제 시각을 쓰므로 운동을 지금보다 3시간 전에 시작한 것으로 만든다. 기다리지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
class FinishTimeNavigationTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db
    private val startedAt: Instant = Instant.ofEpochMilli(System.currentTimeMillis()).minus(Duration.ofMinutes(180)).minusSeconds(5)
    private var externalOpen by mutableStateOf<ExternalOpen?>(null)

    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private val title get() = hasText(text(R.string.finish_time_title))
    private val lastSet get() = text(R.string.finish_time_last_set, "50분")

    private fun show() = compose.setContent {
        NextSetTheme {
            NextSetNavDisplay(
                settingsRepository = db.settings,
                licenseRepository = FakeLicenseRepository(),
                exerciseRepository = db.exercises,
                workoutRepository = db.workouts,
                routineRepository = db.routines,
                backupRepository = FakeBackupRepository(),
                forgotten = ForgottenWorkoutReminder(db.workouts, ForgottenWorkoutStore(compose.activity), NoEffects),
                externalOpen = externalOpen,
                onExternalOpenHandled = { externalOpen = null },
            )
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(matcher.description, 5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun workout(completedAt: Instant = startedAt.plus(Duration.ofMinutes(50))): Long = runBlocking {
        val id = db.workouts.startEmpty(startedAt)
        db.workouts.startClock(id, startedAt)
        db.workouts.addExercise(id, BENCH, setCount = 1)
        val set = db.workouts.observeWorkout(id).first()!!.exercises.single().sets.single()
        db.workouts.updateSet(set.id, wr(60_000, 10))
        db.workouts.completeSet(set.id, completedAt)
        id
    }

    private fun stored(id: Long) = runBlocking { db.workouts.observeWorkout(id).first()!! }

    @Test
    fun homeShowsTheIdleTimeAndResumingAsks() {
        val id = workout()
        show()
        waitFor(hasText(text(R.string.home_resume_idle, "2시간 10분")))

        compose.onNodeWithText(text(R.string.home_resume)).performClick()
        waitFor(title)
        compose.onNodeWithText(text(R.string.finish_time_now, "3시간 0분")).assertExists()
        compose.onNodeWithText(lastSet).performClick()

        waitFor(hasText(text(R.string.action_confirm)))
        assertEquals(startedAt.plus(Duration.ofMinutes(50)), stored(id).finishedAt)
    }

    @Test
    fun homeDoesNotShowTheIdleTimeBeforeTwentyMinutes() {
        workout(completedAt = Instant.now().minus(Duration.ofMinutes(10)))
        show()
        waitFor(hasText(text(R.string.home_resume)))
        compose.onNode(hasText(text(R.string.home_resume_idle, "10분"))).assertDoesNotExist()
        compose.onNode(hasText("마지막 세트 뒤", substring = true)).assertDoesNotExist()
    }

    @Test
    fun theNoticeOpensTheWorkoutAndAsks() {
        val id = workout()
        externalOpen = ExternalOpen.ChooseFinishTime(id)
        show()
        waitFor(title)
        compose.onNodeWithText(text(R.string.finish_keep_going)).performClick()
        compose.waitForIdle()
        compose.onNode(title).assertDoesNotExist()
        waitFor(hasContentDescription(text(R.string.navigate_back)))
    }

    @Test
    fun theNoticeOfAFinishedWorkoutOpensItsSummary() {
        val id = workout()
        runBlocking { db.workouts.finishWorkout(id, startedAt.plus(Duration.ofMinutes(60))) }
        externalOpen = ExternalOpen.ChooseFinishTime(id)
        show()
        waitFor(hasText(text(R.string.workout_done_title)))
    }

    @Test
    fun theNoticeOfADeletedWorkoutOpensHome() {
        externalOpen = ExternalOpen.ChooseFinishTime(999)
        show()
        waitFor(hasText(text(R.string.home_start_empty)))
        compose.waitUntil(5_000) { externalOpen == null }
        compose.onNodeWithText(text(R.string.home_start_empty)).assertExists()
    }

    @Test
    fun finishAndStartAlsoAsksAndCancelingKeepsTheWorkout() {
        val id = workout()
        show()
        waitFor(hasText(text(R.string.home_resume)))
        compose.onAllNodesWithText(text(R.string.home_start_empty)).onFirst().performClick()
        waitFor(hasText(text(R.string.home_finish_and_start)))
        compose.onNodeWithText(text(R.string.home_finish_and_start)).performClick()
        waitFor(title)
        compose.onNodeWithText(text(R.string.action_cancel)).performClick()
        compose.waitForIdle()
        assertNull("취소하면 끝나지 않는다", stored(id).finishedAt)

        compose.onAllNodesWithText(text(R.string.home_start_empty)).onFirst().performClick()
        waitFor(hasText(text(R.string.home_finish_and_start)))
        compose.onNodeWithText(text(R.string.home_finish_and_start)).performClick()
        waitFor(title)
        compose.onNodeWithText(lastSet).performClick()
        // 새 운동의 운동 중 화면이 열린다.
        waitFor(hasText(text(R.string.workout_start)))

        assertEquals(startedAt.plus(Duration.ofMinutes(50)), stored(id).finishedAt)
        assertNotEquals(id, runBlocking { db.workouts.observeInProgressWorkout().first()!! }.id)
    }

    private object NoEffects : ForgottenWorkoutEffects {
        override fun schedule(delay: Duration) = Unit
        override fun cancelAlarm() = Unit
        override fun postReminder(workoutId: Long) = Unit
        override fun cancelReminder() = Unit
    }
}
