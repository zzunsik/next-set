package io.github.zzunsik.nextset.rest

import android.app.Notification
import android.content.Context
import android.view.View
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 남은 시간을 크게 보이는 알림 모양(#155). 종목과 값은 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
class RestTimerNotificationViewTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notifications = RestNotifications(context)

    private val state = RestTimerState(
        workoutId = 1,
        setId = 10,
        endsAt = 100_000,
        totalMillis = 120_000,
        nextSet = "벤치 프레스 60kg × 10",
    )

    private fun RemoteViews.inflate(): View = apply(context, FrameLayout(context))

    @Test
    fun collapsedAndExpandedViewsShowACountdownLabelAndNextSet() {
        val notification = notifications.ongoing(state, nowElapsed = 10_000, nowWall = 1_000_000)
        for (views in listOf(notification.contentView, notification.bigContentView)) {
            assertNotNull(views)
            val root = views.inflate()
            assertEquals("휴식 중", root.findViewById<TextView>(R.id.timer_label).text.toString())
            assertEquals("다음 벤치 프레스 60kg × 10", root.findViewById<TextView>(R.id.timer_detail).text.toString())
            assertEquals(View.VISIBLE, root.findViewById<TextView>(R.id.timer_detail).visibility)
            val chronometer = root.findViewById<Chronometer>(R.id.timer_chronometer)
            assertTrue("남은 시간은 거꾸로 센다", chronometer.isCountDown)
            assertEquals("단조 시계로 끝나는 시각까지 센다", 100_000L, chronometer.base)
            assertTrue("남은 시간이 제목보다 크다", chronometer.textSize > root.findViewById<TextView>(R.id.timer_label).textSize)
        }
        assertEquals(
            NotificationCompat.DecoratedCustomViewStyle::class.java.name,
            notification.extras.getString(NotificationCompat.EXTRA_COMPAT_TEMPLATE),
        )
        // 다음 세트를 저장소에서 받지 않았으면 +15초와 건너뛰기 둘이다. '세트 완료'는 다음 세트가 있을 때만 붙는다(REST-07, #158).
        assertEquals(2, notification.actions.size)
    }

    @Test
    fun expandedCountdownIsBiggerThanCollapsed() {
        val notification = notifications.ongoing(state, nowElapsed = 10_000, nowWall = 1_000_000)
        val small = notification.contentView.inflate().findViewById<Chronometer>(R.id.timer_chronometer).textSize
        val big = notification.bigContentView.inflate().findViewById<Chronometer>(R.id.timer_chronometer).textSize
        assertTrue(big > small)
    }

    @Test
    fun finishedRestStopsAtZeroWithoutButtons() {
        // 끝 신호 소리가 다 날 때까지 서비스가 떠 있는 2초 동안의 알림이다.
        val notification = notifications.ongoing(state.copy(finished = true), nowElapsed = 100_500, nowWall = 1_000_000)
        assertEquals(0, notification.actions?.size ?: 0)
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        val chronometer = notification.contentView.inflate().findViewById<Chronometer>(R.id.timer_chronometer)
        assertEquals(100_500L, chronometer.base)
    }

    @Test
    fun setTimerNotificationHasTheSameLookWithoutNextSet() {
        val set = SetTimerState(workoutId = 1, setId = 10, endsAt = 40_000, totalMillis = 45_000, alertSeconds = 10)
        val notification = notifications.ongoingSetTimer(set, nowElapsed = 10_000, nowWall = 1_000_000)
        val root = notification.bigContentView.inflate()
        assertEquals("세트 타이머", root.findViewById<TextView>(R.id.timer_label).text.toString())
        assertEquals(View.GONE, root.findViewById<TextView>(R.id.timer_detail).visibility)
        assertEquals(40_000L, root.findViewById<Chronometer>(R.id.timer_chronometer).base)
        assertNotNull(notification.contentView)
    }

    @Test
    @Config(sdk = [37])
    fun customViewMakesTheNotificationNotPromotable() {
        // docs/rest-timer.md "알림 모양": Live Updates는 커스텀 뷰가 있으면 승격하지 않는다. 남은 시간을 크게 보이는 쪽을 골랐다(#155).
        val notification = notifications.ongoing(state, nowElapsed = 10_000, nowWall = 1_000_000)
        assertTrue(NotificationCompat.isRequestPromotedOngoing(notification))
        assertFalse(notification.hasPromotableCharacteristics())
    }

    @Test
    fun serviceStaysWhileTheFinishedRestIsShown() {
        val set = SetTimerState(workoutId = 1, setId = 10, endsAt = 40_000, totalMillis = 45_000, alertSeconds = 10)
        assertTrue("휴식 중", restServiceNeeded(state, null))
        assertTrue("끝 신호 소리가 나는 동안", restServiceNeeded(state.copy(finished = true), null))
        assertTrue("세트 타이머만", restServiceNeeded(null, set))
        assertFalse("둘 다 없음", restServiceNeeded(null, null))
    }
}
