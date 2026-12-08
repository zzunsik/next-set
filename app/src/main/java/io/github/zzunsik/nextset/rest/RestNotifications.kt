package io.github.zzunsik.nextset.rest

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.zzunsik.nextset.MainActivity
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.rest.NextSetAction
import io.github.zzunsik.nextset.domain.rest.NotificationNextSet
import io.github.zzunsik.nextset.domain.rest.RestTimerRules
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.ui.workout.durationText

/**
 * 휴식 알림(REST-07, REST-08). 휴식 중 알림 하나와 휴식 끝 알림 하나다(docs/rest-timer.md "Live Updates").
 *
 * 휴식 중 알림은 남은 시간을 시스템이 세는 큰 카운트다운(커스텀 뷰)으로 보여 준다. 앱은 알림을 1초마다 고치지 않는다.
 * 커스텀 뷰 때문에 승격(Live Updates)되지 않고 일반 알림으로 보인다(#155). 알림 권한이 없으면 아무것도 보이지 않는다.
 */
class RestNotifications(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /** 채널을 만든다. 이미 있으면 그대로다. */
    fun ensureChannels() {
        manager.createNotificationChannel(
            // 신호는 앱이 직접 내므로 휴식 중 채널은 조용해야 한다.
            NotificationChannelCompat.Builder(CHANNEL_ONGOING, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.rest_channel_ongoing))
                .setShowBadge(false)
                .build(),
        )
        manager.createNotificationChannel(
            // 끝 알림은 다른 앱을 쓰는 중에도 보이도록 화면 위에 잠깐 띄운다. 소리와 진동은 앱이 낸 끝 신호로 갈음한다.
            NotificationChannelCompat.Builder(CHANNEL_DONE, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.rest_channel_done))
                .setSound(null, null)
                .setVibrationEnabled(false)
                .setShowBadge(false)
                .build(),
        )
    }

    /** 알림을 보일 수 있는가(권한과 앱 알림 설정). */
    fun enabled(): Boolean = manager.areNotificationsEnabled()

    /**
     * 휴식 중 알림. [nowElapsed]와 [nowWall]은 같은 순간의 단조 시계와 벽시계다.
     *
     * 남은 시간은 커스텀 뷰의 큰 카운트다운(`Chronometer`)으로 접힌·펼친 알림 모두에 보이고, 다음 세트는 그 아래 줄이다(#155).
     * 시스템이 세므로 앱은 알림을 1초마다 고치지 않는다. 휴식이 끝나 "0:00"을 보이는 동안([RestTimerState.finished])은
     * 카운트다운을 0에 멈추고 버튼을 뺀다.
     *
     * [next]는 저장소에서 읽은 다음 세트다(LOG-22). 있으면 다음 세트 줄을 "다음 벤치 프레스 3/5세트 · 60kg × 10회"처럼 값까지 적고
     * '세트 완료'(시간 종목은 '타이머 시작') 버튼을 붙인다. 없으면 화면이 알려 준 글([RestTimerState.nextSet])만 적고 그 버튼은 없다.
     */
    fun ongoing(state: RestTimerState?, nowElapsed: Long, nowWall: Long, next: NotificationNextSet? = null): Notification {
        val title = context.getString(R.string.rest_notification_title)
        val detail = nextSetLine(state, next)
        val remaining = state?.takeUnless { it.finished }?.remainingMillis(nowElapsed)
        val builder = timerBuilder(title, detail, if (state == null) null else remaining ?: 0L, nowElapsed, nowWall)
            .setDeleteIntent(RestTimerActionReceiver.pendingIntent(context, RestTimerActionReceiver.ACTION_DISMISSED))
        if (state != null && !state.finished) restActions(next).forEach(builder::addAction)
        return builder.build()
    }

    /**
     * 세트 타이머가 도는 동안의 알림(LOG-18). 휴식 중 알림과 같은 자리(같은 ID와 채널), 같은 모양이고 남은 시간만 보인다.
     * 휴식이 시작되면 서비스가 휴식 중 알림으로 바꾼다.
     */
    fun ongoingSetTimer(state: SetTimerState, nowElapsed: Long, nowWall: Long): Notification =
        timerBuilder(context.getString(R.string.set_timer_notification_title), null, state.remainingMillis(nowElapsed), nowElapsed, nowWall)
            .build()

    /**
     * 휴식 중 알림의 버튼. 순서대로 놓인다. 버튼을 더할 때는 여기에 더한다.
     * 알림은 버튼을 3개까지 보여서 −15초는 앱 안의 휴식 바에만 둔다(#158 소유자 결정).
     */
    private fun restActions(next: NotificationNextSet?): List<NotificationCompat.Action> = listOfNotNull(
        NotificationCompat.Action(0, context.getString(R.string.rest_increase, RestTimerRules.STEP_SECONDS), action(RestTimerActionReceiver.ACTION_INCREASE)),
        NotificationCompat.Action(0, context.getString(R.string.rest_skip), action(RestTimerActionReceiver.ACTION_SKIP)),
        setAction(next),
    )

    /** 다음 세트 버튼. 값이 비었거나 시간이 0이라 할 수 없으면 null이다(LOG-22). */
    private fun setAction(next: NotificationNextSet?): NotificationCompat.Action? = when (next?.action) {
        NextSetAction.COMPLETE -> NotificationCompat.Action(
            0,
            context.getString(R.string.workout_set_complete),
            RestTimerActionReceiver.setPendingIntent(context, RestTimerActionReceiver.ACTION_COMPLETE_SET, next.workoutId, next.setId),
        )
        NextSetAction.START_TIMER -> NotificationCompat.Action(
            0,
            context.getString(R.string.workout_set_timer_start),
            RestTimerActionReceiver.setPendingIntent(context, RestTimerActionReceiver.ACTION_START_SET_TIMER, next.workoutId, next.setId),
        )
        null -> null
    }

    /** 다음 세트 줄. [next]가 있으면 값까지 적고, 없으면 화면이 알려 준 글이다. 둘 다 없으면 null이다. */
    private fun nextSetLine(state: RestTimerState?, next: NotificationNextSet?): String? {
        val text = next?.let(::nextSetText) ?: state?.nextSet ?: return null
        return context.getString(R.string.rest_next_set, text)
    }

    /** "벤치 프레스 3/5세트 · 60kg × 10회". 값이 없으면 "벤치 프레스 3/5세트"다. */
    private fun nextSetText(next: NotificationNextSet): String {
        val label = context.getString(R.string.rest_notification_set, next.exerciseName, next.setNumber, next.setCount)
        val value = setValueText(next.recordType, next.value) ?: return label
        return context.getString(R.string.workout_rest_next_value, label, value)
    }

    /** 세트 값을 단위까지("60kg × 10회", "12회", "1:00"). 값이 하나도 없으면 null이다. */
    private fun setValueText(type: RecordType, value: SetValue): String? = when (type) {
        RecordType.WEIGHT_REPS -> when {
            value.weight != null && value.reps != null ->
                context.getString(R.string.set_value_weight_reps_full, value.weight.toKgText(), value.reps.toString())
            value.weight != null -> value.weight.toKgText() + context.getString(R.string.unit_kg)
            value.reps != null -> context.getString(R.string.set_value_reps, value.reps.toString())
            else -> null
        }
        RecordType.REPS -> value.reps?.let { context.getString(R.string.set_value_reps, it.toString()) }
        RecordType.DURATION -> value.durationSeconds?.let(::durationText)
    }

    /**
     * 휴식 중 알림과 세트 타이머 알림의 공통 틀. [remainingMillis]가 null이면 남은 시간을 보이지 않는다.
     *
     * 커스텀 뷰가 있으면 Android의 Live Updates 승격 조건("`RemoteViews` 없음")에 맞지 않아 승격되지 않는다.
     * 남은 시간이 잘 보이는 것을 승격(상태바 칩)보다 앞에 두었다(#155, docs/rest-timer.md "알림 모양").
     * 승격 요청과 제목·본문·머리줄의 카운트다운은 그대로 둔다. 커스텀 뷰를 그리지 않는 곳(일부 잠금 화면, 연결한 시계 등)에서는
     * 표준 알림처럼 보이게 하려는 것이다(추론).
     */
    private fun timerBuilder(
        title: String,
        detail: String?,
        remainingMillis: Long?,
        nowElapsed: Long,
        nowWall: Long,
    ): NotificationCompat.Builder {
        ensureChannels()
        val builder = NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_rest_timer)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent())
            .setRequestPromotedOngoing(true)
        detail?.let(builder::setContentText)
        if (remainingMillis != null) {
            val running = remainingMillis > 0
            builder
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(timerViews(R.layout.notification_timer, title, detail, remainingMillis, nowElapsed, running))
                .setCustomBigContentView(timerViews(R.layout.notification_timer_big, title, detail, remainingMillis, nowElapsed, running))
            if (running) {
                builder
                    .setWhen(nowWall + remainingMillis)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
            } else {
                builder.setShowWhen(false)
            }
        }
        return builder
    }

    /** 커스텀 뷰. 카운트다운은 단조 시계 기준으로 끝나는 시각까지 센다. [running]이 아니면 0에 멈춘다. */
    private fun timerViews(
        layout: Int,
        label: String,
        detail: String?,
        remainingMillis: Long,
        nowElapsed: Long,
        running: Boolean,
    ): RemoteViews = RemoteViews(context.packageName, layout).apply {
        setTextViewText(R.id.timer_label, label)
        if (detail == null) {
            setViewVisibility(R.id.timer_detail, View.GONE)
        } else {
            setTextViewText(R.id.timer_detail, detail)
        }
        setChronometer(R.id.timer_chronometer, nowElapsed + remainingMillis.coerceAtLeast(0), null, running)
        setChronometerCountDown(R.id.timer_chronometer, true)
    }

    /** 휴식 중 알림을 고친다. 서비스가 이미 같은 ID로 띄워 둔 알림이다. */
    @SuppressLint("MissingPermission")
    fun updateOngoing(notification: Notification) {
        if (enabled()) manager.notify(ONGOING_ID, notification)
    }

    /**
     * 휴식 끝 알림. 승격을 요청하지 않는 일반 알림이고 [DONE_TIMEOUT_MILLIS] 뒤 저절로 지워진다.
     * [next]가 있으면 휴식 중 알림처럼 다음 세트를 값까지 적고 '세트 완료'(시간 종목은 '타이머 시작') 버튼을 붙인다(LOG-22).
     */
    fun done(state: RestTimerState, next: NotificationNextSet? = null): Notification {
        ensureChannels()
        return NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_rest_timer)
            .setContentTitle(context.getString(R.string.rest_done_title))
            .apply { nextSetLine(state, next)?.let(::setContentText) }
            .apply { setAction(next)?.let(::addAction) }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setAutoCancel(true)
            .setTimeoutAfter(DONE_TIMEOUT_MILLIS)
            .setContentIntent(openAppIntent())
            .build()
    }

    @SuppressLint("MissingPermission")
    fun postDone(state: RestTimerState, next: NotificationNextSet? = null) {
        if (enabled()) manager.notify(DONE_ID, done(state, next))
    }

    fun cancelDone() = manager.cancel(DONE_ID)

    /** 휴식 중 알림을 지운다. 서비스가 포그라운드인 동안에는 지워지지 않을 수 있다. */
    fun cancelOngoing() = manager.cancel(ONGOING_ID)

    /**
     * 휴식이 없고 서비스도 포그라운드가 아닌데 휴식 중 알림이 남아 있으면 지운다(#69).
     *
     * 실기기에서 서비스가 끝난 뒤 `FOREGROUND_SERVICE` 표시가 붙은 휴식 중 알림이 남았고 사용자가 지울 수 없었다.
     * 앱이 지우라고 해도 그 표시가 붙은 알림은 지워지지 않을 수 있다(추론). 그래서 표시가 남은 알림은 같은 ID의 일반 알림으로
     * 바꾼 다음 지운다. 서비스가 포그라운드가 아니므로 바꾼 알림에는 그 표시가 붙지 않는다(추론).
     * 남아 있던 알림의 표시는 기기에서 원인을 볼 수 있게 로그에 남긴다(adb logcat -s RestTimer).
     */
    @SuppressLint("MissingPermission")
    fun clearLeftoverOngoing() {
        val leftover = activeOngoing()
        if (leftover != null) Log.w(TAG, "휴식이 없는데 휴식 중 알림이 남았다 flags=0x${Integer.toHexString(leftover.notification.flags)}")
        if (leftover != null && leftover.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0 && enabled()) {
            manager.notify(
                ONGOING_ID,
                NotificationCompat.Builder(context, CHANNEL_ONGOING)
                    .setSmallIcon(R.drawable.ic_rest_timer)
                    .setContentTitle(context.getString(R.string.rest_notification_title))
                    .setSilent(true)
                    .build(),
            )
        }
        manager.cancel(ONGOING_ID)
    }

    /** 이 앱이 올려 둔 휴식 중 알림. 읽지 못하면 null이다. */
    private fun activeOngoing(): StatusBarNotification? = try {
        manager.activeNotifications.firstOrNull { it.id == ONGOING_ID && it.tag == null }
    } catch (_: RuntimeException) {
        null
    }

    private fun action(name: String) = RestTimerActionReceiver.pendingIntent(context, name)

    /** 알림을 누르면 앱을 연다. 앱이 이미 떠 있으면 그 화면으로 돌아간다. */
    private fun openAppIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val CHANNEL_ONGOING = "rest_timer"
        const val CHANNEL_DONE = "rest_done"
        const val ONGOING_ID = 1
        const val DONE_ID = 2
        private const val TAG = "RestTimer"

        /** 끝 알림이 저절로 지워지기까지. 다음 세트를 하러 돌아올 만한 시간이다(이 PR의 판단). */
        const val DONE_TIMEOUT_MILLIS = 5 * 60 * 1000L
    }
}
