package io.github.zzunsik.nextset.rest

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import io.github.zzunsik.nextset.MainActivity
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.rest.AllSetsDone
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.domain.rest.WorkoutFinisher
import io.github.zzunsik.nextset.ui.navigation.ExternalOpen
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** 끝내기를 잊은 운동의 알람과 알림(REST-10, #255)이 안드로이드에 맞게 나가는가. 운동과 값은 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
class ForgottenWorkoutNoticeTest {
    private val app = RuntimeEnvironment.getApplication() as NextSetApplication
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val effects = AndroidForgottenWorkoutEffects(app)

    @Test
    fun schedulesOneInexactAlarmThatAlsoFiresInDoze() {
        effects.schedule(Duration.ofMinutes(5))
        effects.schedule(Duration.ofMinutes(20))

        val alarm = shadowOf(alarms).scheduledAlarms.single()
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.type)
        assertEquals(SystemClock.elapsedRealtime() + 20 * 60_000L, alarm.triggerAtMs)
        assertTrue(alarm.isAllowWhileIdle)

        effects.cancelAlarm()
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())
    }

    @Test
    fun theAlarmReceiverIsPrivate() {
        assertFalse(app.packageManager.getReceiverInfo(ComponentName(app, ForgottenWorkoutReceiver::class.java), 0).exported)
    }

    @Test
    fun theNoticeReplacesAllSetsDoneAndOpensTheWorkout() {
        val notifications = RestNotifications(app)
        notifications.postAllDone(AllSetsDone(7, "가슴 루틴", minutes = 50, setCount = 3, canFinishHere = true))

        effects.postReminder(7)

        assertNull("같은 운동을 끝내는 알림은 하나다", shadowOf(manager).getNotification(RestNotifications.DONE_ID))
        val notice = shadowOf(manager).getNotification(RestNotifications.FORGOTTEN_ID)
        assertEquals("운동을 끝내셨나요?", notice.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull("앱을 열지 않고 끝내는 버튼은 없다", notice.actions)
        val intent: Intent = shadowOf(notice.contentIntent).savedIntent
        assertEquals(ExternalOpen.ChooseFinishTime(7), MainActivity.externalOpenOf(intent))
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, manager.getNotificationChannel(RestNotifications.CHANNEL_FORGOTTEN).importance)

        effects.cancelReminder()
        assertNull(shadowOf(manager).getNotification(RestNotifications.FORGOTTEN_ID))
    }

    @Test
    fun finishingFromAStaleAllSetsDoneNoticeAsksForTheTimeInstead() = runBlocking {
        TestDb().seed().use { db ->
            val id = db.workouts.startEmpty(at(0))
            db.workouts.addExercise(id, BENCH, setCount = 1)
            val set = db.workouts.observeWorkout(id).first()!!.exercises.single().sets.single()
            db.workouts.updateSet(set.id, wr(60_000, 10))
            db.workouts.completeSet(set.id, at(50))
            var now = at(180)
            val container = app.container
            val actions = NotificationSetActions(
                db.workouts, db.settings, container.restTimer, container.setTimer,
                finisher = WorkoutFinisher(db.workouts, db.routines, clock = { now }),
                notices = RestNotifications(app),
                forgotten = ForgottenWorkoutReminder(db.workouts, ForgottenWorkoutStore(app), effects, clock = { now }),
            )

            assertFalse(actions.finishWorkout(id))
            assertTrue(db.workouts.observeWorkout(id).first()!!.isInProgress)
            assertNotNull(shadowOf(manager).getNotification(RestNotifications.FORGOTTEN_ID))

            // 20분이 안 됐으면 지금처럼 바로 끝난다.
            now = at(55)
            assertTrue(actions.finishWorkout(id))
            assertEquals(at(55), db.workouts.observeWorkout(id).first()!!.finishedAt)
        }
    }
}
