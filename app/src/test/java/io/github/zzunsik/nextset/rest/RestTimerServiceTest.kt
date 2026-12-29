package io.github.zzunsik.nextset.rest

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * 서비스가 멈춘 뒤 휴식 중 알림(id=1)이 남지 않는다(#69). 실기기에서 서비스가 끝난 뒤에도
 * `ONGOING|NO_CLEAR|FOREGROUND_SERVICE` 알림이 지워지지 않고 남았다.
 */
@RunWith(RobolectricTestRunner::class)
class RestTimerServiceTest {
    private val app = RuntimeEnvironment.getApplication() as NextSetApplication
    private val timer = app.container.restTimer
    private val manager = app.getSystemService(NotificationManager::class.java)

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    private fun ongoing() = shadowOf(manager).getNotification(RestNotifications.ONGOING_ID)

    @Test
    fun stoppedServiceNeverPostsTheOngoingNotificationAgain() {
        timer.start(workoutId = 1, setId = 10, seconds = 60)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        assertNotNull("휴식 중에는 알림이 있다", ongoing())

        timer.skip()
        idleMain()
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertNull("멈추면 알림이 지워진다", ongoing())

        // stopSelf() 뒤 onDestroy()가 오기 전에 상태가 바뀌어도(새 휴식, 알림 다시 보내기) 멈춘 서비스는 알림을 올리지 않는다.
        // 새 휴식의 알림은 새 onStartCommand()가 startForeground()로 올린다.
        timer.start(workoutId = 1, setId = 11, seconds = 60)
        timer.onNotificationsAllowed()
        idleMain()
        assertNull("멈춘 서비스가 알림을 다시 올렸다", ongoing())
        controller.destroy()
    }

    /** 운동의 마지막 세트면 휴식이 이어지지 않아 타이머가 끝 신호 직후 없어진다. 그래도 끝 소리가 다 날 때까지 서비스가 남는다(#214). */
    @Test
    fun theServiceStaysUntilTheEndSoundOfTheLastSetIsOver() {
        val setTimer = app.container.setTimer
        setTimer.start(workoutId = 1, setId = 10, seconds = 1, alertSeconds = 0)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        val service = shadowOf(controller.get())
        idleMain()

        // 신호와 완료는 실제 시간으로 도는 스레드에서 한다. 서비스가 보는 시계는 Robolectric의 시계라 따로 돌린다.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val deadline = System.nanoTime() + 10_000_000_000
        while (setTimer.state.value != null && System.nanoTime() < deadline) Thread.sleep(20)
        assertNull("타이머는 끝 신호 직후 없어진다", setTimer.state.value)
        idleMain()

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TimerTone.END.durationMillis.toLong()))
        assertFalse("끝 소리가 나는 동안 멈추지 않는다", service.isStoppedBySelf)
        assertNotNull(ongoing())

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertTrue("다 나면 멈춘다", service.isStoppedBySelf)
        assertNull(ongoing())
        controller.destroy()
    }

    /**
     * 시스템이 세는 카운트다운은 0이 되면 "−00:01"로 넘어간다. 앱이 0이 된 뒤에 고치면 그 사이에 보인다(#214).
     * 그래서 0이 되기 직전에, 카운트다운이 이미 0초를 보일 때 "0:00" 글자로 바꾼다.
     */
    @Test
    fun theRestCountdownIsReplacedJustBeforeZero() {
        timer.start(workoutId = 1, setId = 10, seconds = 60)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(58_900))
        assertEquals("카운트다운이 0초를 보이기 전에는 시스템이 센다", listOf(false, false), zeroShown())

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertEquals("접힌 알림과 펼친 알림", listOf(true, true), zeroShown())
        assertFalse("머리줄의 카운트다운도 멈춘다", ongoing().extras.getBoolean(NotificationCompat.EXTRA_SHOW_CHRONOMETER))
        assertEquals("아직 휴식 중이라 +10초와 건너뛰기가 있다", 2, ongoing().actions.size)

        timer.adjust(10)
        idleMain()
        assertEquals("늘리면 다시 센다", listOf(false, false), zeroShown())
        timer.skip()
        idleMain()
        controller.destroy()
    }

    @Test
    fun theSetTimerCountdownIsReplacedJustBeforeZero() {
        app.container.setTimer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 0)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(58_900))
        assertEquals(listOf(false, false), zeroShown())

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertEquals(listOf(true, true), zeroShown())
        app.container.setTimer.cancel()
        idleMain()
        controller.destroy()
    }

    /** 운동의 마지막 세트다. 지운 알림은 끝나기 1초 전에도, 끝난 뒤 서비스가 남아 있는 2초에도 되살아나지 않는다(#214). */
    @Test
    fun theDismissedSetTimerNotificationNeverComesBack() {
        val setTimer = app.container.setTimer
        setTimer.start(workoutId = 1, setId = 10, seconds = 2, alertSeconds = 0)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        val service = shadowOf(controller.get())
        idleMain()
        swipeOngoingAway()

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_100))
        assertNull("끝나기 1초 전", ongoing())
        assertFalse("알림을 지워도 서비스는 돈다", service.isStoppedBySelf)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(900))
        val deadline = System.nanoTime() + 10_000_000_000
        while (setTimer.state.value != null && System.nanoTime() < deadline) Thread.sleep(20)
        assertNull("타이머는 끝 신호 직후 없어진다", setTimer.state.value)
        idleMain()
        assertNull("끝난 순간", ongoing())

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_500))
        assertNull("끝난 뒤 2초 동안", ongoing())
        assertFalse("끝 소리가 나는 동안 멈추지 않는다", service.isStoppedBySelf)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertTrue(service.isStoppedBySelf)
        assertNull(ongoing())
        controller.destroy()
    }

    @Test
    fun aNewSetTimerShowsItsNotificationAfterADismissedOne() {
        val setTimer = app.container.setTimer
        setTimer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 0)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        swipeOngoingAway()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(59_100))
        assertNull("지운 타이머의 알림은 끝나기 1초 전에도 없다", ongoing())

        setTimer.start(workoutId = 1, setId = 11, seconds = 60, alertSeconds = 0)
        controller.startCommand(0, 2)
        idleMain()
        assertEquals(SET_TIMER_TITLE, ongoingTitle())
        assertEquals(listOf(false, false), zeroShown())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(59_100))
        assertEquals("새 타이머의 알림은 계속 고친다", listOf(true, true), zeroShown())
        setTimer.cancel()
        idleMain()
        controller.destroy()
    }

    /** 두 타이머는 같은 자리의 알림을 번갈아 쓴다. 세트 타이머 알림을 지운 것이 늦게 전해져도 이어진 휴식의 알림을 막지 않는다. */
    @Test
    fun dismissingTheSetTimerDoesNotHideTheRestThatFollows() {
        val setTimer = app.container.setTimer
        setTimer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 0)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        val dismissed: PendingIntent? = ongoing().deleteIntent
        swipeOngoingAway()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(59_100))
        assertNull(ongoing())

        // 세트를 완료할 때처럼 휴식을 먼저 시작하고 세트 타이머가 없어진다.
        timer.start(workoutId = 1, setId = 10, seconds = 60)
        controller.startCommand(0, 2)
        setTimer.cancel()
        dismissed?.send()
        idleMain()
        assertEquals(REST_TITLE, ongoingTitle())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(59_100))
        assertEquals("휴식 알림은 계속 고친다", listOf(true, true), zeroShown())
        timer.skip()
        idleMain()
        controller.destroy()
    }

    @Test
    fun dismissingTheRestDoesNotHideTheSetTimerThatFollows() {
        val setTimer = app.container.setTimer
        timer.start(workoutId = 1, setId = 10, seconds = 60)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        val dismissed: PendingIntent? = ongoing().deleteIntent
        swipeOngoingAway()

        // 휴식 중에 시작할 때처럼 세트 타이머를 먼저 시작하고 휴식을 끝낸다(#205).
        setTimer.start(workoutId = 1, setId = 11, seconds = 60, alertSeconds = 0)
        controller.startCommand(0, 2)
        timer.cancel()
        dismissed?.send()
        idleMain()
        assertEquals(SET_TIMER_TITLE, ongoingTitle())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(59_100))
        assertEquals("세트 타이머 알림은 계속 고친다", listOf(true, true), zeroShown())
        setTimer.cancel()
        idleMain()
        controller.destroy()
    }

    /**
     * 세트 타이머가 도는 동안 다른 세트를 완료하면 휴식 알림이 새로 뜬다. 앱이 포그라운드 서비스의 알림을 지우지 못할 수 있으므로,
     * 그 휴식이 먼저 끝나면 끝난 휴식을 남겨 두지 않고 세트 타이머로 바꾼다.
     */
    @Test
    fun theSetTimerReplacesTheRestShownAfterItsNotificationWasDismissed() {
        val setTimer = app.container.setTimer
        setTimer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 0)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        swipeOngoingAway()
        timer.start(workoutId = 1, setId = 20, seconds = 30)
        controller.startCommand(0, 2)
        idleMain()
        assertEquals(REST_TITLE, ongoingTitle())

        timer.skip()
        idleMain()
        assertEquals(SET_TIMER_TITLE, ongoingTitle())
        setTimer.cancel()
        idleMain()
        controller.destroy()
    }

    /** 세트 타이머 알림과 그 위에 뜬 휴식 알림을 둘 다 지웠다. 휴식이 끝나도 새 타이머가 시작될 때까지 알림이 없다(#226). */
    @Test
    fun dismissingTheRestShownOverTheSetTimerHidesTheSetTimerToo() {
        val setTimer = app.container.setTimer
        setTimer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 0)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        swipeOngoingAway()
        timer.start(workoutId = 1, setId = 20, seconds = 30)
        controller.startCommand(0, 2)
        idleMain()
        assertEquals("새 휴식의 알림은 뜬다", REST_TITLE, ongoingTitle())
        swipeOngoingAway()

        timer.skip()
        idleMain()
        assertNull("휴식이 끝난 뒤", ongoing())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(59_100))
        assertNull("세트 타이머가 끝나기 1초 전", ongoing())

        timer.start(workoutId = 1, setId = 21, seconds = 30)
        controller.startCommand(0, 3)
        idleMain()
        assertEquals("다음 휴식의 알림은 뜬다", REST_TITLE, ongoingTitle())
        timer.skip()
        setTimer.cancel()
        idleMain()
        controller.destroy()
    }

    /** 휴식 알림을 지운 것이 휴식이 끝난 뒤에 전해졌다. 그 자리에 새로 보이는 세트 타이머 알림은 막지 않는다(#226). */
    @Test
    fun aLateDismissalOfAFinishedRestDoesNotHideTheSetTimer() {
        val setTimer = app.container.setTimer
        setTimer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 0)
        timer.start(workoutId = 1, setId = 20, seconds = 1)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        assertEquals(REST_TITLE, ongoingTitle())
        val dismissed: PendingIntent? = ongoing().deleteIntent

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val deadline = System.nanoTime() + 10_000_000_000
        while (timer.state.value?.finished == false && System.nanoTime() < deadline) Thread.sleep(20)
        idleMain()
        assertEquals(SET_TIMER_TITLE, ongoingTitle())
        dismissed?.send()
        idleMain()

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(58_100))
        assertEquals("세트 타이머 알림은 계속 고친다", listOf(true, true), zeroShown())
        timer.skip()
        setTimer.cancel()
        idleMain()
        controller.destroy()
    }

    /** 사용자가 알림을 밀어서 지운 것을 흉내 낸다. 시스템은 알림을 지우고 삭제 인텐트를 보낸다. */
    private fun swipeOngoingAway() {
        val delete = ongoing().deleteIntent
        manager.cancel(RestNotifications.ONGOING_ID)
        delete?.send()
        idleMain()
        assertNull(ongoing())
    }

    private fun ongoingTitle() = ongoing()?.extras?.getString(NotificationCompat.EXTRA_TITLE)

    /** 접힌 알림과 펼친 알림이 카운트다운 대신 "0:00" 글자를 보이는가. */
    private fun zeroShown(): List<Boolean> = ongoing().let { listOf(it.contentView, it.bigContentView) }.map { views ->
        val root = views.apply(app, FrameLayout(app))
        val zero = root.findViewById<TextView>(R.id.timer_ended)
        val counting = root.findViewById<View>(R.id.timer_chronometer)
        assertTrue("둘 가운데 하나만 보인다", (zero.visibility == View.VISIBLE) != (counting.visibility == View.VISIBLE))
        zero.visibility == View.VISIBLE && zero.text.toString() == "0:00"
    }

    @Test
    fun cancellingTheSetTimerStopsTheServiceAtOnce() {
        val setTimer = app.container.setTimer
        setTimer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 0)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        idleMain()
        assertFalse(shadowOf(controller.get()).isStoppedBySelf)

        setTimer.cancel()
        idleMain()
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        controller.destroy()
    }

    @Test
    @SuppressLint("MissingPermission")
    fun releasingTheRestClearsALeftoverOngoingNotification() {
        // 시스템이 지우지 못하고 남긴 휴식 중 알림을 흉내 낸다. 서비스는 떠 있지 않다.
        val leftover = NotificationCompat.Builder(app, RestNotifications.CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_rest_timer)
            .setOngoing(true)
            .build()
        RestNotifications(app).ensureChannels()
        NotificationManagerCompat.from(app).notify(RestNotifications.ONGOING_ID, leftover)
        assertNotNull(ongoing())

        AndroidRestTimerEffects(app).released()

        assertNull("휴식이 없어졌는데 휴식 중 알림이 남았다", ongoing())
    }

    private companion object {
        const val REST_TITLE = "휴식 중"
        const val SET_TIMER_TITLE = "세트 타이머"
    }
}
