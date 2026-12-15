package io.github.zzunsik.nextset.rest

import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.github.zzunsik.nextset.MainActivity
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.rest.AllSetsDone
import io.github.zzunsik.nextset.domain.rest.FinishedWorkout
import io.github.zzunsik.nextset.domain.rest.NextSetAction
import io.github.zzunsik.nextset.domain.rest.NotificationNextSet
import io.github.zzunsik.nextset.domain.rest.NotificationSetLabel
import io.github.zzunsik.nextset.domain.rest.RestNotice
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * 휴식 끝 알림의 끝낸 세트·다음 종목(#171 A·B·C)과 "모든 세트 완료"·"운동 완료" 알림(#171 E).
 * 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class RestDoneNotificationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = RestNotifications(context)
    private val manager = context.getSystemService(android.app.NotificationManager::class.java)

    private val state = RestTimerState(workoutId = 1, setId = 10, endsAt = 100_000, totalMillis = 120_000, finished = true)

    private val benchDone = NotificationSetLabel("벤치 프레스", setNumber = 2, setCount = 5)

    private val bench3 = NotificationNextSet(
        workoutId = 1, setId = 11, exerciseName = "벤치 프레스", recordType = RecordType.WEIGHT_REPS,
        setNumber = 3, setCount = 5, value = SetValue(weight = Weight(60_000), reps = 10), action = NextSetAction.COMPLETE,
    )

    private val squat1 = bench3.copy(setId = 21, exerciseName = "스쿼트", setNumber = 1, setCount = 4, value = SetValue(weight = Weight(80_000), reps = 8))

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun Notification.titles() = actions.orEmpty().map { it.title.toString() }

    private fun Notification.openedIntent(): Intent = shadowOf(contentIntent).savedIntent

    // ---- 휴식 끝 ----

    @Test
    fun titleNamesTheSetJustFinished() {
        val done = notifications.done(state, next = bench3, completed = benchDone)
        assertEquals("벤치 프레스 2/5세트 완료 · 휴식 끝", done.title())
        assertEquals("같은 종목이면 지금처럼 적는다", "다음 벤치 프레스 3/5세트 · 60kg × 10회", done.text())
    }

    @Test
    fun nextLineSaysNextExerciseWhenTheExerciseChanges() {
        val done = notifications.done(state, next = squat1, completed = NotificationSetLabel("벤치 프레스", 5, 5), nextIsNewExercise = true)
        assertEquals("벤치 프레스 5/5세트 완료 · 휴식 끝", done.title())
        assertEquals("다음 종목 스쿼트 1/4세트 · 80kg × 8회", done.text())
        assertEquals(listOf("세트 완료"), done.titles())
    }

    @Test
    fun titleFallsBackWhenTheFinishedSetIsUnknown() {
        assertEquals("휴식 끝", notifications.done(state, next = bench3).title())
    }

    @Test
    fun doneWaitsUntilClearedInsteadOfTimingOut() {
        val done = notifications.done(state, next = bench3, completed = benchDone)
        assertEquals("저절로 지워지지 않는다", 0L, done.timeoutAfter)
        assertTrue("사용자가 밀어서 지울 수 있다", done.flags and Notification.FLAG_ONGOING_EVENT == 0)
        assertTrue(done.flags and Notification.FLAG_NO_CLEAR == 0)
    }

    @Test
    fun postDoneUsesTheNoticeOfThisRest() {
        notifications.postDone(state, RestNotice(1, benchDone, bench3, nextIsNewExercise = false))
        val posted = shadowOf(manager).getNotification(RestNotifications.DONE_ID)
        assertEquals("벤치 프레스 2/5세트 완료 · 휴식 끝", posted.title())

        notifications.postDone(state, RestNotice(2, benchDone, bench3.copy(workoutId = 2), nextIsNewExercise = false))
        assertEquals("다른 운동의 내용은 쓰지 않는다", "휴식 끝", shadowOf(manager).getNotification(RestNotifications.DONE_ID).title())
    }

    // ---- 모든 세트 완료 ----

    @Test
    fun allSetsDoneOffersFinishWhenNothingNeedsAsking() {
        val notification = notifications.allDone(AllSetsDone(1, "가슴 루틴", minutes = 52, setCount = 16, canFinishHere = true))
        assertEquals("가슴 루틴 모든 세트 완료", notification.title())
        assertEquals("운동 시간 52분 · 16세트", notification.text())
        assertEquals(listOf("운동 끝내기"), notification.titles())
        val sent = shadowOf(notification.actions[0].actionIntent).savedIntent
        assertEquals(RestTimerActionReceiver.ACTION_FINISH_WORKOUT, sent.action)
        assertEquals(1L, sent.getLongExtra(RestTimerActionReceiver.EXTRA_WORKOUT_ID, -1))
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT == 0)
        assertEquals(0L, notification.timeoutAfter)
    }

    @Test
    fun allSetsDoneOfAChangedWorkoutOpensTheAppToAsk() {
        val notification = notifications.allDone(AllSetsDone(1, "가슴 루틴", minutes = 75, setCount = 9, canFinishHere = false))
        assertEquals("운동 시간 1시간 15분 · 9세트", notification.text())
        assertTrue("루틴 반영은 알림에서 물을 수 없어 버튼이 없다", notification.titles().isEmpty())
        val opened = notification.openedIntent()
        assertEquals(MainActivity::class.java.name, opened.component?.className)
        assertEquals(MainActivity.ACTION_FINISH_WORKOUT, opened.action)
        assertEquals(1L, opened.getLongExtra(MainActivity.EXTRA_WORKOUT_ID, -1))
    }

    @Test
    fun allSetsDoneOfAnEmptyWorkoutUsesTheEmptyTitle() {
        val notification = notifications.allDone(AllSetsDone(1, null, minutes = 10, setCount = 2, canFinishHere = true))
        assertEquals("빈 운동 모든 세트 완료", notification.title())
    }

    // ---- 운동 완료 ----

    @Test
    fun finishedNoticeOpensTheSummary() {
        val notification = notifications.finished(FinishedWorkout(7, "가슴 루틴", minutes = 52, setCount = 16, recordCount = 2))
        assertEquals("운동 완료", notification.title())
        assertEquals("가슴 루틴 · 52분 · 16세트 · 최고 기록 2개", notification.text())
        assertTrue(notification.titles().isEmpty())
        val opened = notification.openedIntent()
        assertEquals(MainActivity.ACTION_OPEN_SUMMARY, opened.action)
        assertEquals(7L, opened.getLongExtra(MainActivity.EXTRA_WORKOUT_ID, -1))
    }

    @Test
    fun finishedNoticeLeavesOutRecordsWhenThereAreNone() {
        val notification = notifications.finished(FinishedWorkout(7, null, minutes = 30, setCount = 6, recordCount = 0))
        assertEquals("빈 운동 · 30분 · 6세트", notification.text())
    }

    @Test
    fun finishedNoticeReplacesAllDoneAndOutlivesRestCleanup() {
        notifications.postAllDone(AllSetsDone(1, "가슴 루틴", minutes = 52, setCount = 16, canFinishHere = true))
        assertEquals("가슴 루틴 모든 세트 완료", shadowOf(manager).getNotification(RestNotifications.DONE_ID).title())
        notifications.postFinished(FinishedWorkout(1, "가슴 루틴", minutes = 52, setCount = 16, recordCount = 0))
        assertNull("운동 완료가 모든 세트 완료를 대신한다", shadowOf(manager).getNotification(RestNotifications.DONE_ID))
        // 운동이 끝나면 운동 화면이 휴식을 정리하며 끝 알림을 지운다(onExit). "운동 완료"는 그래도 남아야 한다.
        notifications.cancelDone()
        assertEquals("운동 완료", shadowOf(manager).getNotification(RestNotifications.FINISHED_ID).title())
    }

    @Test
    fun cancelFinishedClearsOnlyTheFinishedNotice() {
        notifications.postFinished(FinishedWorkout(1, "가슴 루틴", minutes = 52, setCount = 16, recordCount = 0))
        notifications.cancelFinished()
        assertNull(shadowOf(manager).getNotification(RestNotifications.FINISHED_ID))
    }
}
