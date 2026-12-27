package io.github.zzunsik.nextset.ui.workout

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.PLANK
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.seconds
import io.github.zzunsik.nextset.rest.RestNotifications
import io.github.zzunsik.nextset.rest.RestTimerService
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.settings.FakeSettingsRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * 휴식 중에 운동 화면에서 세트 타이머를 시작한다(#205). 화면부터 앱의 진짜 타이머와 서비스까지 이어서 본다.
 * 저장소는 메모리 데이터베이스의 진짜 구현이다.
 */
@RunWith(RobolectricTestRunner::class)
class WorkoutSetTimerDuringRestTest {
    @get:Rule(order = 1)
    val compose = createComposeRule()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db
    private val app = RuntimeEnvironment.getApplication() as NextSetApplication
    private val restTimer = app.container.restTimer
    private val setTimer = app.container.setTimer

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(matcher.description, TIMEOUT) { exists(matcher) }

    private fun ongoingTitle(): String? = shadowOf(app.getSystemService(NotificationManager::class.java))
        .getNotification(RestNotifications.ONGOING_ID)?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    @Test
    fun startingTheSetTimerReplacesTheRestBarAndNotificationWithoutStoppingTheService() {
        val workoutId = runBlocking {
            val routineId = db.routines.addRoutine("타이머 루틴")
            db.routines.addRoutineExercise(routineId, PLANK, 1)
            db.routines.addRoutineExercise(routineId, PULL_UP, 1)
            db.workouts.startFromRoutine(routineId, at(60)).also { id ->
                val plank = db.workouts.observeWorkout(id).first()!!.exercises[0].sets[0].id
                db.workouts.updateSet(plank, seconds(60))
            }
        }
        compose.setContent {
            NextSetTheme {
                NextSetNavDisplay(
                    settingsRepository = FakeSettingsRepository(),
                    licenseRepository = FakeLicenseRepository(),
                    exerciseRepository = db.exercises,
                    workoutRepository = db.workouts,
                    routineRepository = db.routines,
                    backupRepository = FakeBackupRepository(),
                    restTimer = restTimer,
                    setTimer = setTimer,
                )
            }
        }
        waitFor(hasText(text(R.string.home_resume)))
        compose.onNodeWithText(text(R.string.home_resume)).performClick()
        waitFor(hasContentDescription(text(R.string.workout_set_collapse, 1)))
        restTimer.start(workoutId, setId = 999, seconds = 60)
        val service = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        val restBar = hasContentDescription(text(R.string.rest_skip_description))
        waitFor(restBar)
        assertEquals(text(R.string.rest_notification_title), ongoingTitle())

        val start = text(R.string.workout_set_timer_start_description, "테스트 플랭크", 1)
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(hasContentDescription(start))
        compose.onNodeWithContentDescription(start).performClick()

        compose.waitUntil("세트 타이머가 시작된다", TIMEOUT) { setTimer.state.value != null }
        compose.waitForIdle()
        assertEquals(workoutId, setTimer.state.value?.workoutId)
        assertNull("휴식이 남아 있다", restTimer.state.value)
        compose.waitUntil("휴식 바가 사라진다", TIMEOUT) { !exists(restBar) }
        compose.waitUntil("알림이 세트 타이머로 바뀐다", TIMEOUT) { ongoingTitle() == text(R.string.set_timer_notification_title) }
        assertFalse("서비스가 멈추면 안 된다", shadowOf(service.get()).isStoppedBySelf)

        setTimer.cancel()
        compose.waitForIdle()
        service.destroy()
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
