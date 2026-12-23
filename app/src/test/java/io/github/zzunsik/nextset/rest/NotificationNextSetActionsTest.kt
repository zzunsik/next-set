package io.github.zzunsik.nextset.rest

import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.rest.NextSetAction
import io.github.zzunsik.nextset.domain.rest.NotificationNextSet
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** 알림의 다음 세트 줄과 '세트 완료'·'타이머 시작' 버튼(LOG-22). 종목과 값은 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
class NotificationNextSetActionsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = RestNotifications(context)

    private val state = RestTimerState(workoutId = 1, setId = 10, endsAt = 100_000, totalMillis = 120_000, nextSet = "3세트 · 60kg × 10")

    private val bench = NotificationNextSet(
        workoutId = 1,
        setId = 11,
        exerciseName = "벤치 프레스",
        recordType = RecordType.WEIGHT_REPS,
        setNumber = 3,
        setCount = 5,
        value = SetValue(weight = Weight(60_000), reps = 10),
        action = NextSetAction.COMPLETE,
    )

    private val plank = bench.copy(
        setId = 21,
        exerciseName = "플랭크",
        recordType = RecordType.DURATION,
        setNumber = 1,
        setCount = 3,
        value = SetValue(durationSeconds = 60),
        action = NextSetAction.START_TIMER,
    )

    private fun Notification.titles() = actions.orEmpty().map { it.title.toString() }

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    private fun Notification.Action.sentIntent(): Intent = shadowOf(actionIntent).savedIntent

    @Test
    fun ongoingOffersIncreaseSkipAndCompleteWithTheValueToBeCompleted() {
        val notification = notifications.ongoing(state, nowElapsed = 10_000, nowWall = 1_000_000, next = bench)

        assertEquals("다음 벤치 프레스 3/5세트 · 60kg × 10회", notification.text())
        assertEquals("−15초는 앱 안의 휴식 바에만 있다", listOf("+15초", "건너뛰기", "세트 완료"), notification.titles())
        val complete = notification.actions.last().sentIntent()
        assertEquals(RestTimerActionReceiver.ACTION_COMPLETE_SET, complete.action)
        assertEquals(1L, complete.getLongExtra(RestTimerActionReceiver.EXTRA_WORKOUT_ID, -1))
        assertEquals("알림에 보인 그 세트를 완료한다", 11L, complete.getLongExtra(RestTimerActionReceiver.EXTRA_SET_ID, -1))
    }

    @Test
    fun durationSetOffersTheTimer() {
        val notification = notifications.ongoing(state, nowElapsed = 10_000, nowWall = 1_000_000, next = plank)

        assertEquals("다음 플랭크 1/3세트 · 1:00", notification.text())
        assertEquals(listOf("+15초", "건너뛰기", "타이머 시작"), notification.titles())
        assertEquals(RestTimerActionReceiver.ACTION_START_SET_TIMER, notification.actions.last().sentIntent().action)
    }

    @Test
    fun noSetButtonWhenTheSetCannotBeDoneFromTheNotification() {
        val empty = bench.copy(value = SetValue.EMPTY, action = null)
        val notification = notifications.ongoing(state, nowElapsed = 10_000, nowWall = 1_000_000, next = empty)

        assertEquals("값이 없으면 종목과 세트만 적는다", "다음 벤치 프레스 3/5세트", notification.text())
        assertEquals(listOf("+15초", "건너뛰기"), notification.titles())
    }

    @Test
    fun finishedRestShowsNoButtons() {
        val notification = notifications.ongoing(state.copy(finished = true), nowElapsed = 10_000, nowWall = 1_000_000, next = bench)

        assertTrue(notification.titles().isEmpty())
    }

    @Test
    fun doneNotificationOffersTheSetButton() {
        val done = notifications.done(state.copy(finished = true), next = bench)

        assertEquals("다음 벤치 프레스 3/5세트 · 60kg × 10회", done.text())
        assertEquals(listOf("세트 완료"), done.titles())
        assertEquals(listOf("타이머 시작"), notifications.done(state.copy(finished = true), next = plank).titles())
        assertTrue("다음 세트가 없으면 버튼이 없다", notifications.done(state.copy(finished = true)).titles().isEmpty())
    }
}
