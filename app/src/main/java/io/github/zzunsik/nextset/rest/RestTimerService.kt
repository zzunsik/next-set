package io.github.zzunsik.nextset.rest

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.domain.rest.NotificationNextSet
import io.github.zzunsik.nextset.domain.rest.RestTimerRules
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 휴식과 세트 타이머가 도는 동안만 떠 있는 포그라운드 서비스(종류 `specialUse`, docs/rest-timer.md "구현 방식", "세트 타이머").
 *
 * 앱이 화면에 없어도 프로세스가 살아 있게 하고(REST-06, LOG-18), 화면이 꺼져도 CPU가 돌도록 부분 wake lock을 잡고,
 * 휴식 중 알림을 띄운다(REST-07). 휴식이 없고 세트 타이머만 돌면 세트 타이머의 남은 시간을 같은 자리에 띄운다.
 * 신호는 [RestTimerController]와 [SetTimerController]가 낸다. 둘 다 끝나거나 없어지면 스스로 멈춘다. 끝 신호의 소리가 나는 동안은 남는다.
 * 시스템이 다시 만들지 않는다(START_NOT_STICKY). 다시 만든 서비스가 소리를 낼 권한을 받는지 문서로 확인하지 못했기 때문이다.
 *
 * 멈추기로 한 뒤에는 휴식 중 알림을 다시 올리지 않는다. 상태를 보던 작업을 먼저 끊고, 포그라운드를 내린 뒤 알림을 직접 지운다(#69).
 */
class RestTimerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private lateinit var wakeLock: PowerManager.WakeLock

    /** 가장 최근에 받은 시작 요청. 멈출 때 이보다 새 요청이 와 있으면 서비스는 이어서 돈다. */
    private var lastStartId = 0

    /** [stop]을 불렀고 새 시작 요청이 오지 않았다. 이 동안에는 알림을 고치지 않는다. */
    private var stopped = false

    /** 마지막으로 올린 휴식 중 알림의 내용. 같은 알림을 곧바로 한 번 더 보내지 않으려고 둔다. */
    private var shown: Shown? = null

    private val controller get() = (application as NextSetApplication).container.restTimer
    private val setTimer get() = (application as NextSetApplication).container.setTimer
    private val nextSet get() = (application as NextSetApplication).container.restNextSet
    private val notifications by lazy { RestNotifications(this) }

    override fun onCreate() {
        super.onCreate()
        running = true
        Log.d(TAG, "서비스 시작")
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        stopped = false
        // startForegroundService() 뒤 5초 안에 불러야 한다. 휴식과 세트 타이머가 이미 끝났어도 부른 뒤 멈춘다.
        val now = Shown(controller.state.value, setTimer.state.value, nextSet.value, controller.notificationRefreshes.value)
        ServiceCompat.startForeground(this, RestNotifications.ONGOING_ID, ongoing(now), restServiceType(Build.VERSION.SDK_INT))
        mutableForeground.value = true
        shown = now
        // 방금 알림이 다시 보였다. 휴식이 지운 세트 타이머 위에 떴다가 먼저 끝나도, 끝난 휴식 대신 세트 타이머를 보인다.
        setTimer.onOngoingShown()
        if (job == null) {
            job = scope.launch {
                combine(controller.state, setTimer.state, nextSet, controller.notificationRefreshes, ::Shown).collectLatest { current ->
                    if (stopped) return@collectLatest
                    if (!restServiceNeeded(current.rest, current.set)) {
                        awaitBothTimersGone()
                        // 새 타이머가 시작되면 collectLatest가 이 기다림을 버린다.
                        shown?.set?.takeIf { SystemClock.elapsedRealtime() >= it.endsAt }?.let { waitForEndSound(it, current) }
                        stop()
                        return@collectLatest
                    }
                    // 놓지 못하는 경우에 대비해 제한 시간을 둔다. 휴식의 남은 시간은 10분, 세트 타이머는 세트 시간을 넘지 않는다.
                    if (!wakeLock.isHeld) Log.d(TAG, "wake lock 잡음")
                    wakeLock.acquire(maxOf(RestTimerRules.MAX_REMAINING_MILLIS, current.set?.totalMillis ?: 0) + WAKE_LOCK_MARGIN_MILLIS)
                    // 방금 startForeground()로 올린 알림과 같으면 곧바로 한 번 더 보내지 않는다. 그 사이 바뀌었으면(알림 버튼으로
                    // 다시 띄운 서비스에 다음 세트가 늦게 도착함, #158) 고친다.
                    if (current != shown && !dismissed(current)) notifications.updateOngoing(ongoing(current))
                    shown = current
                    showZeroInTime(current)
                }
            }
        }
        return START_NOT_STICKY
    }

    /**
     * 한 타이머가 다른 타이머로 이어질 때, 묶어 받은 상태에는 앞 타이머가 없어진 것만 먼저 보이고 새 타이머가 아직 없을 수 있다.
     * 메인 스레드가 알림을 올리느라 바쁜 사이 둘이 함께 바뀌면 그렇다. 그대로 멈추면 포그라운드가 잠깐 내려갔다 돌아온다(#206).
     * 지금 상태를 직접 보고 하나라도 있으면 기다린다. 곧 새 상태가 도착해 collectLatest가 이 기다림을 버린다.
     * 도착하기 전에 새 타이머도 없어지면 새 상태는 오지 않으므로 되풀이해 본다.
     */
    private suspend fun awaitBothTimersGone() {
        while (restServiceNeeded(controller.state.value, setTimer.state.value)) delay(STATE_RECHECK_MILLIS)
    }

    /** 0이 되기 직전에 알림을 한 번 더 올려 카운트다운을 "0:00" 글자로 바꾼다(#214). 그 전에 타이머가 바뀌면 collectLatest가 버린다. */
    private suspend fun showZeroInTime(current: Shown) {
        val endsAt = (if (current.showsSet) current.set?.endsAt else current.rest?.takeUnless { it.finished }?.endsAt) ?: return
        val wait = endsAt - RestTimerRules.NOTIFICATION_ZERO_LEAD_MILLIS - SystemClock.elapsedRealtime()
        // 이미 지났으면 방금 올린 알림이 "0:00"이다.
        if (wait <= 0) return
        delay(wait)
        if (!dismissed(current)) notifications.updateOngoing(ongoing(current))
    }

    /**
     * 0이 되어 끝난 세트 타이머의 끝 소리(1.3초)가 다 날 때까지 기다린다. 운동의 마지막 세트면 휴식이 이어지지 않아
     * 타이머가 끝 신호 직후 없어진다. 바로 멈추면 Android 17이 나고 있던 소리를 묵음으로 바꿀 수 있다(docs/rest-timer.md "서비스를 2초 더 둔다").
     * 그동안 알림은 휴식이 끝났을 때처럼 0에 멈춘다. 사용자가 지웠으면 다시 올리지 않는다.
     */
    private suspend fun waitForEndSound(ended: SetTimerState, current: Shown) {
        val zero = current.copy(set = ended.copy(finished = true))
        if (!dismissed(zero)) notifications.updateOngoing(ongoing(zero))
        delay(RestTimerRules.FINISHED_DISPLAY_MILLIS)
    }

    /** 사용자가 [shown]이 보일 타이머의 알림을 지웠는가. 휴식과 세트 타이머가 자리를 번갈아 쓰므로 타이머마다 따로 본다(#214). */
    private fun dismissed(shown: Shown): Boolean = if (shown.showsSet) setTimer.ongoingDismissed else controller.ongoingDismissed

    /** 휴식 중 알림의 내용. [refresh]는 알림을 다시 보내라는 요청의 차례다. */
    private data class Shown(val rest: RestTimerState?, val set: SetTimerState?, val next: NotificationNextSet?, val refresh: Int) {
        /** 휴식 중이 아니라 세트 타이머의 남은 시간을 보인다. */
        val showsSet: Boolean get() = (rest == null || rest.finished) && set != null
    }

    /** 휴식 중이면 휴식 중 알림, 아니면 세트 타이머 알림이다. 다음 세트는 휴식 중인 운동의 것만 보인다(LOG-22). */
    private fun ongoing(shown: Shown): Notification {
        val elapsed = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        return if (shown.showsSet && shown.set != null) {
            notifications.ongoingSetTimer(shown.set, elapsed, wall)
        } else {
            notifications.ongoing(shown.rest, elapsed, wall, shown.next?.takeIf { it.workoutId == shown.rest?.workoutId })
        }
    }

    private fun stop() {
        if (stopped) return
        stopped = true
        mutableForeground.value = false
        // 알림을 고치던 작업부터 끊는다. 포그라운드를 내린 뒤 도착한 갱신이 알림을 되살리지 못하게 한다.
        job?.cancel()
        job = null
        if (wakeLock.isHeld) wakeLock.release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // 시스템이 지우는 것과 별도로 앱도 지운다. 실기기에서 서비스가 끝난 뒤 알림이 남았다(#69).
        notifications.cancelOngoing()
        val stopping = stopSelfResult(lastStartId)
        Log.d(TAG, "서비스 멈춤 요청(멈춤 ${if (stopping) "확정" else "취소: 새 시작 요청이 있음"})")
    }

    override fun onDestroy() {
        running = false
        mutableForeground.value = false
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        notifications.cancelOngoing()
        // 시스템이 포그라운드 알림을 지우는 일은 비동기다. 잠시 뒤에도 휴식이 없는데 알림이 남아 있으면 지운다(#69).
        val app = application as NextSetApplication
        Handler(Looper.getMainLooper()).postDelayed({
            val rest = app.container.restTimer.state.value
            if (!running && (rest == null || rest.finished) && app.container.setTimer.state.value == null) {
                RestNotifications(app).clearLeftoverOngoing()
            }
        }, LEFTOVER_CHECK_DELAY_MILLIS)
        Log.d(TAG, "서비스 끝")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "RestTimer"
        private const val WAKE_LOCK_TAG = "NextSet:RestTimer"
        private const val WAKE_LOCK_MARGIN_MILLIS = 60_000L
        private const val STATE_RECHECK_MILLIS = 100L
        private const val LEFTOVER_CHECK_DELAY_MILLIS = 1_000L

        /** 서비스가 떠 있는가. 프로세스가 죽었다 살아난 뒤 다시 띄울지 정한다. */
        @Volatile
        var running: Boolean = false
            private set

        private val mutableForeground = MutableStateFlow(false)

        /** 서비스가 포그라운드인가. 앱이 화면에 없을 때 소리를 내도 되는지 본다(#206). */
        val foreground: StateFlow<Boolean> = mutableForeground.asStateFlow()
    }
}

/**
 * 서비스가 떠 있어야 하는가. 휴식이 있거나 세트 타이머가 있으면 그렇다.
 *
 * 휴식이 끝나 "0:00"을 보이는 동안([RestTimerState.finished], 2초)에도 떠 있는다. 끝 신호 소리(1.3초)가 다 날 때까지
 * 포그라운드 서비스가 있어야 한다. Android 17은 포그라운드 서비스가 없는 앱의 백그라운드 소리를 알림 없이 묵음으로 만든다(#155,
 * docs/rest-timer.md "서비스를 2초 더 둔다"). 세트 타이머가 0이 되어 세트를 완료하는 동안(finished)에도 떠 있고, 이어서 휴식이 시작된다.
 * 마지막 세트라 휴식이 없으면 서비스가 끝 소리를 기다렸다 멈춘다([RestTimerService.waitForEndSound]).
 */
fun restServiceNeeded(rest: RestTimerState?, set: SetTimerState?): Boolean = rest != null || set != null

/**
 * `startForeground()`에 넘길 서비스 종류. API 34 이상만 `specialUse`이고 그 아래는 0이다.
 * API 29~33에서 허용되는 종류 목록에 `specialUse`가 없다(docs/rest-timer.md "시작 조건").
 */
fun restServiceType(sdkInt: Int): Int =
    if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
