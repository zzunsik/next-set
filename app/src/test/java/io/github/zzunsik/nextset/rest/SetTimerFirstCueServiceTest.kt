package io.github.zzunsik.nextset.rest

import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import androidx.core.app.NotificationCompat
import io.github.zzunsik.nextset.NextSetApplication
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowNotificationManager

/**
 * 앱이 화면에 없을 때의 첫 신호는 서비스가 포그라운드가 된 뒤에 난다(#206). Android 17은 그 전의 소리를 묵음으로 만든다.
 * 신호는 실제 시간으로 도는 스레드에서 나고, 낸 것은 로그로 본다.
 */
@RunWith(RobolectricTestRunner::class)
class SetTimerFirstCueServiceTest {
    private val app = RuntimeEnvironment.getApplication() as NextSetApplication
    private val rest = app.container.restTimer
    private val setTimer = app.container.setTimer

    @After
    fun tearDown() {
        HookedNotificationManager.onNotify = null
    }

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    private fun cues() = ShadowLog.getLogsForTag("RestTimer").count { it.msg.startsWith("세트 타이머 신호") }

    private fun waitForCue(): Boolean {
        val deadline = System.nanoTime() + 5_000_000_000
        while (cues() == 0 && System.nanoTime() < deadline) Thread.sleep(10)
        return cues() > 0
    }

    @Test
    fun theFirstCueWaitsForTheForegroundService() {
        setTimer.start(workoutId = 1, setId = 10, seconds = 3, alertSeconds = 0)
        val endsAt = setTimer.state.value!!.endsAt
        Thread.sleep(250)
        assertEquals("서비스가 뜨기 전에 첫 신호가 났다", 0, cues())

        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        assertTrue("서비스가 뜨면 첫 신호가 난다", waitForCue())
        assertEquals("끝나는 시각은 그대로다", endsAt, setTimer.state.value!!.endsAt)
        setTimer.cancel()
        idleMain()
        controller.destroy()
    }

    @Test
    fun theFirstCueComesEvenIfTheServiceNeverStarts() {
        setTimer.start(workoutId = 1, setId = 10, seconds = 3, alertSeconds = 0)
        assertTrue(waitForCue())
        setTimer.cancel()
    }

    /**
     * 휴식 상태가 바뀐 것을 서비스가 처리하는 도중 알림의 '타이머 시작'이 세트 타이머를 시작하고 휴식을 끝낸다. 서비스는
     * 휴식이 없어진 것을 세트 타이머가 생긴 것보다 먼저 볼 수 있다. 그래도 포그라운드를 내리지 않는다.
     */
    @Test
    @Config(shadows = [HookedNotificationManager::class])
    fun theServiceStaysForegroundWhenOneTimerReplacesTheOther() {
        rest.start(workoutId = 1, setId = 10, seconds = 60)
        val controller = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        val service = shadowOf(controller.get())
        idleMain()
        HookedNotificationManager.onNotify = {
            HookedNotificationManager.onNotify = null
            thread {
                setTimer.start(workoutId = 1, setId = 11, seconds = 60, alertSeconds = 0)
                rest.cancel()
            }.join()
        }
        rest.adjust(10)
        idleMain()

        assertFalse("세트 타이머가 도는데 서비스가 멈췄다", service.isStoppedBySelf)
        assertFalse("포그라운드를 내렸다", service.isForegroundStopped)
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(RestNotifications.ONGOING_ID)
        assertEquals("세트 타이머", shown.extras.getString(NotificationCompat.EXTRA_TITLE))

        setTimer.cancel()
        idleMain()
        assertTrue("둘 다 없으면 멈춘다", service.isStoppedBySelf)
        controller.destroy()
    }

    /** 알림을 올리는 동안 끼어들 일을 넣는다. */
    @Implements(NotificationManager::class)
    class HookedNotificationManager : ShadowNotificationManager() {
        @Implementation
        override fun notify(tag: String?, id: Int, notification: Notification?) {
            onNotify?.invoke()
            super.notify(tag, id, notification)
        }

        companion object {
            @Volatile
            var onNotify: (() -> Unit)? = null
        }
    }
}
