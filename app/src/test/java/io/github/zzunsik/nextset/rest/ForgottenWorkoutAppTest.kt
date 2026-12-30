package io.github.zzunsik.nextset.rest

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.activity.ComponentDialog
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.zzunsik.nextset.MainActivity
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.BodyPart
import io.github.zzunsik.nextset.domain.model.Equipment
import io.github.zzunsik.nextset.domain.model.ExerciseDraft
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/**
 * 끝내기를 잊은 운동 알리기(REST-10, #255)가 앱에 이어져 있는가. 앱의 진짜 컨테이너, 액티비티, 리시버로 돌린다.
 * 앱은 실제 시각을 쓰므로 완료 시각을 옛날로 저장한다. 기다리지 않는다. 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class ForgottenWorkoutAppTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app = RuntimeEnvironment.getApplication() as NextSetApplication
    private val workouts = app.container.workoutRepository
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))

    /** [minutesAgo]분 전에 마지막 세트를 완료한 진행 중인 운동. */
    private fun workout(minutesAgo: Long): Long = runBlocking {
        val completedAt = Instant.now().minusSeconds(minutesAgo * 60)
        val exerciseId = app.container.exerciseRepository.addCustomExercise(
            ExerciseDraft(nameKo = "지어낸 프레스", bodyPart = BodyPart.CHEST, equipment = Equipment.BARBELL, recordType = RecordType.WEIGHT_REPS),
        )
        val id = workouts.startEmpty(completedAt.minusSeconds(3_000))
        workouts.addExercise(id, exerciseId, setCount = 1)
        val set = workouts.observeWorkout(id).first()!!.exercises.single().sets.single()
        workouts.updateSet(set.id, SetValue(weight = Weight(40_000), reps = 8))
        workouts.completeSet(set.id, completedAt)
        id
    }

    private fun scheduled() = alarms.scheduledAlarms.any { alarm ->
        shadowOf(alarm.operation).savedIntent.action == ForgottenWorkoutReceiver.ACTION_REMIND
    }

    private fun reminder() = notifications.getNotification(RestNotifications.FORGOTTEN_ID)

    private fun until(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError(message)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    /** 뒤에서 도는 일이 끝날 만큼 기다린다. "일어나지 않는다"를 볼 때 쓴다. */
    private fun settle() {
        repeat(30) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun fireAlarm() =
        app.sendBroadcast(Intent(app, ForgottenWorkoutReceiver::class.java).setAction(ForgottenWorkoutReceiver.ACTION_REMIND))

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(matcher.description, 5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)

    private fun openSettings() {
        waitFor(hasText(text(R.string.nav_settings)))
        compose.onNodeWithText(text(R.string.nav_settings)).performClick()
        waitFor(hasText(text(R.string.settings_manage_exercises)))
    }

    private fun moveTo(state: Lifecycle.State) = compose.activityRule.scenario.moveToState(state)

    @Test
    fun completingASetSchedulesTheAlarmAndTheAlarmPostsTheNotice() {
        openSettings()
        moveTo(Lifecycle.State.CREATED)
        val id = workout(minutesAgo = 5)
        until("세트를 완료하면 예약한다") { scheduled() }

        runBlocking {
            val set = workouts.observeWorkout(id).first()!!.exercises.single().sets.single()
            workouts.completeSet(set.id, Instant.now().minusSeconds(30 * 60))
        }
        fireAlarm()

        until("알람이 울리면 알린다") { reminder() != null }
    }

    @Test
    fun comingBackToSettingsDoesNotCountAsReminded() {
        openSettings()
        moveTo(Lifecycle.State.CREATED)
        workout(minutesAgo = 30)
        until("앱 밖에서는 예약한다") { scheduled() }

        moveTo(Lifecycle.State.RESUMED)
        until("앱을 보는 동안에는 예약을 없앤다") { !scheduled() }
        settle()
        assertNull(reminder())

        moveTo(Lifecycle.State.CREATED)
        until("알리지 못한 채 앱을 나가면 다시 예약한다") { scheduled() }
        fireAlarm()
        until("알린다") { reminder() != null }

        // 한 번만 알린다.
        app.getSystemService(NotificationManager::class.java).cancel(RestNotifications.FORGOTTEN_ID)
        moveTo(Lifecycle.State.RESUMED)
        moveTo(Lifecycle.State.CREATED)
        settle()
        assertTrue("알린 멈춤은 다시 예약하지 않는다", !scheduled())
        fireAlarm()
        settle()
        assertNull(reminder())
    }

    @Test
    fun seeingTheIdleTimeOnHomeCountsAsReminded() {
        waitFor(hasText(text(R.string.home_start_empty)))
        moveTo(Lifecycle.State.CREATED)
        workout(minutesAgo = 30)
        until("앱 밖에서는 예약한다") { scheduled() }

        moveTo(Lifecycle.State.RESUMED)
        waitFor(hasText("마지막 세트 뒤 30분 지남"))
        compose.waitForIdle()
        moveTo(Lifecycle.State.CREATED)
        settle()

        assertEquals("홈이 보였으므로 다시 알리지 않는다", false, scheduled())
        fireAlarm()
        settle()
        assertNull(reminder())
    }

    @Test
    fun rotatingDoesNotBringBackAClosedQuestion() {
        workout(minutesAgo = 30)
        waitFor(hasText(text(R.string.home_resume)))
        compose.onNodeWithText(text(R.string.home_resume)).performClick()
        val title = hasText(text(R.string.finish_time_title))
        waitFor(title)
        compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("물음이 닫힌다", 5_000) { compose.onAllNodes(title).fetchSemanticsNodes().isEmpty() }

        compose.activityRule.scenario.recreate()
        waitFor(hasContentDescription(text(R.string.navigate_back)))
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()

        compose.onNode(title).assertDoesNotExist()
        assertNotNull(runBlocking { workouts.observeInProgressWorkout().first() })
    }

    // ---- 운동 중 화면에서 알림을 눌렀을 때 ----

    private val title get() = hasText(text(R.string.finish_time_title))

    /** 알림을 누른 것과 같다. 떠 있는 액티비티가 알림의 인텐트를 `onNewIntent`로 받는다. */
    private fun tapNotice(id: Long) {
        val intent = shadowOf(MainActivity.chooseFinishTimeIntent(app, id)).savedIntent
        compose.runOnUiThread {
            val launched = compose.activity.intent
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(compose.activity, intent)
            // ActivityScenario는 띄울 때의 인텐트로 액티비티를 알아본다. 되돌리지 않으면 테스트가 끝날 때 닫히기를 끝없이 기다린다.
            compose.activity.intent = launched
        }
    }

    private fun openWorkout() {
        waitFor(hasText(text(R.string.home_resume)))
        compose.onNodeWithText(text(R.string.home_resume)).performClick()
        waitFor(hasContentDescription(text(R.string.workout_more)))
    }

    private fun openNote() {
        compose.onNodeWithContentDescription(text(R.string.workout_more)).performClick()
        compose.onNodeWithText(text(R.string.workout_note)).performClick()
        waitFor(hasSetTextAction())
    }

    @Test
    fun tappingTheNoticeOverAnOpenNoteAsksRightAwayAndKeepsTheNote() {
        val id = workout(minutesAgo = 5)
        openWorkout()
        openNote()
        compose.onNode(hasSetTextAction()).performTextInput("어깨 조심")
        // 보고 있는 사이 20분이 지났다. 메모가 열려 있어 아직 묻지 않는다.
        runBlocking {
            val set = workouts.observeWorkout(id).first()!!.exercises.single().sets.single()
            workouts.completeSet(set.id, Instant.now().minusSeconds(30 * 60))
        }
        settle()
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        compose.onNode(title).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertExists()

        tapNotice(id)

        waitFor(title)
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        until("메모는 저장돼 있다") { runBlocking { workouts.observeWorkout(id).first()!!.note } == "어깨 조심" }
    }

    @Test
    fun tappingTheNoticeAsksAgainAfterTheQuestionWasClosed() {
        val id = workout(minutesAgo = 30)
        openWorkout()
        waitFor(title)
        compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("물음이 닫힌다", 5_000) { compose.onAllNodes(title).fetchSemanticsNodes().isEmpty() }

        tapNotice(id)
        waitFor(title)

        // 처리한 요청이 남아 화면을 돌릴 때 다시 묻지 않는다.
        compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("물음이 닫힌다", 5_000) { compose.onAllNodes(title).fetchSemanticsNodes().isEmpty() }
        compose.activityRule.scenario.recreate()
        waitFor(hasContentDescription(text(R.string.navigate_back)))
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        compose.onNode(title).assertDoesNotExist()
    }

    @Test
    fun tappingTheNoticeAfterKeepGoingDoesNotAsk() {
        val id = workout(minutesAgo = 30)
        openWorkout()
        waitFor(title)
        compose.onNodeWithText(text(R.string.finish_keep_going)).performClick()
        openNote()

        tapNotice(id)
        settle()
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()

        compose.onNode(title).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertExists()
    }
}
