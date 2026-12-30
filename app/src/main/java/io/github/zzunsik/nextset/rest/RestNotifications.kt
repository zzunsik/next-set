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
import io.github.zzunsik.nextset.domain.rest.AllSetsDone
import io.github.zzunsik.nextset.domain.rest.FinishedWorkout
import io.github.zzunsik.nextset.domain.rest.NextSetAction
import io.github.zzunsik.nextset.domain.rest.NotificationSetLabel
import io.github.zzunsik.nextset.domain.rest.NotificationNextSet
import io.github.zzunsik.nextset.domain.rest.RestNotice
import io.github.zzunsik.nextset.domain.rest.RestTimerRules
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.ui.workout.durationText

/**
 * 휴식 알림(REST-07, REST-08). 휴식 중 알림 하나와 휴식 끝 알림 하나다(docs/rest-timer.md "Live Updates").
 * 휴식 끝 알림 자리에는 알림에서 마지막 세트를 완료한 뒤의 "모든 세트 완료"도 뜬다. 알림에서 끝낸 뒤의 "운동 완료"는 따로 뜬다(#171, [FINISHED_ID]).
 *
 * 휴식 중 알림은 남은 시간을 시스템이 세는 큰 카운트다운(커스텀 뷰)으로 보여 준다. 앱은 알림을 1초마다 고치지 않는다.
 * 커스텀 뷰 때문에 승격(Live Updates)되지 않고 일반 알림으로 보인다(#155). 알림 권한이 없으면 아무것도 보이지 않는다.
 */
class RestNotifications(private val context: Context) : WorkoutNotices {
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
        manager.createNotificationChannel(
            // 앱이 신호를 내지 않는 알림이라 소리와 진동은 시스템의 기본값을 따른다(#255). 다른 채널은 조용해서 함께 쓰지 않는다.
            NotificationChannelCompat.Builder(CHANNEL_FORGOTTEN, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.forgotten_channel))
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
     * 카운트다운 대신 "0:00" 글자를 보이고 버튼을 뺀다.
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
     * 휴식이 시작되면 서비스가 휴식 중 알림으로 바꾼다. 지운 것은 휴식 중 알림과 따로 받는다(#214).
     */
    fun ongoingSetTimer(state: SetTimerState, nowElapsed: Long, nowWall: Long): Notification =
        timerBuilder(context.getString(R.string.set_timer_notification_title), null, state.remainingMillis(nowElapsed), nowElapsed, nowWall)
            .setDeleteIntent(RestTimerActionReceiver.pendingIntent(context, RestTimerActionReceiver.ACTION_SET_TIMER_DISMISSED))
            .build()

    /**
     * 휴식 중 알림의 버튼. 순서대로 놓인다. 버튼을 더할 때는 여기에 더한다.
     * 알림은 버튼을 3개까지 보여서 −10초는 앱 안의 휴식 바에만 둔다(#158 소유자 결정).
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
            val running = remainingMillis > RestTimerRules.NOTIFICATION_ZERO_LEAD_MILLIS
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

    /**
     * 커스텀 뷰. 카운트다운은 단조 시계 기준으로 끝나는 시각까지 센다. [running]이 아니면 카운트다운 대신 "0:00" 글자를 보인다.
     * `Chronometer`는 멈춰도 그리는 순간의 시각으로 글자를 정해서 0이 지나면 "−00:01"이 된다(#214). 그래서 0이 되기 직전부터
     * 글자를 쓴다([RestTimerRules.NOTIFICATION_ZERO_LEAD_MILLIS]).
     * 시스템이 이미 그린 뷰를 다시 쓸 수 있으므로 두 글자의 보임을 늘 함께 정한다.
     */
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
        setTextViewText(R.id.timer_ended, durationText(0))
        // 낭독기는 멈춘 Chronometer처럼 "0초"로 읽는다.
        setContentDescription(R.id.timer_ended, context.getString(R.string.rest_seconds, 0))
        setViewVisibility(R.id.timer_chronometer, if (running) View.VISIBLE else View.GONE)
        setViewVisibility(R.id.timer_ended, if (running) View.GONE else View.VISIBLE)
    }

    /** 휴식 중 알림을 고친다. 서비스가 이미 같은 ID로 띄워 둔 알림이다. */
    @SuppressLint("MissingPermission")
    fun updateOngoing(notification: Notification) {
        if (enabled()) manager.notify(ONGOING_ID, notification)
    }

    /**
     * 휴식 끝 알림(REST-08, #171). 승격을 요청하지 않는 일반 알림이다.
     *
     * - 제목은 방금 끝낸 세트다("벤치 프레스 2/5세트 완료 · 휴식 끝"). [completed]를 모르면 "휴식 끝"이다(A).
     * - [next]가 있으면 휴식 중 알림처럼 다음 세트를 값까지 적고 '세트 완료'(시간 종목은 '타이머 시작') 버튼을 붙인다(LOG-22).
     *   [nextIsNewExercise]면 "다음 종목 스쿼트 1/4세트 · 80kg × 8회"처럼 종목이 바뀐다고 적는다(B).
     * - 저절로 지워지지 않는다(C). 다음 세트를 완료하거나 앱을 열거나 운동을 끝내거나 버리면 앱이 지운다. 사용자가 밀어서 지울 수 있다.
     */
    fun done(
        state: RestTimerState,
        next: NotificationNextSet? = null,
        completed: NotificationSetLabel? = null,
        nextIsNewExercise: Boolean = false,
    ): Notification {
        val title = completed?.let {
            context.getString(R.string.rest_done_title_with_set, context.getString(R.string.rest_notification_set, it.exerciseName, it.setNumber, it.setCount))
        } ?: context.getString(R.string.rest_done_title)
        val line = if (next != null && nextIsNewExercise) context.getString(R.string.rest_next_exercise, nextSetText(next)) else nextSetLine(state, next)
        return doneBuilder(title, line, openAppIntent())
            .apply { setAction(next)?.let(::addAction) }
            .build()
    }

    /** 휴식 끝 알림을 띄운다. [notice]가 다른 운동의 것이면 쓰지 않는다. */
    @SuppressLint("MissingPermission")
    fun postDone(state: RestTimerState, notice: RestNotice? = null) {
        val own = notice?.takeIf { it.workoutId == state.workoutId }
        if (enabled()) manager.notify(DONE_ID, done(state, own?.next, own?.completed, own?.nextIsNewExercise == true))
    }

    /**
     * "모든 세트 완료" 알림(#171 E). 제목 "가슴 루틴 모든 세트 완료", 본문 "운동 시간 52분 · 16세트".
     * 알림에서 끝낼 수 있으면 '운동 끝내기' 버튼을 둔다. 루틴과 달라졌으면 버튼 없이, 누르면 앱의 운동 중 화면이 열려
     * 끝내기 물음(LOG-10)으로 이어진다.
     */
    fun allDone(done: AllSetsDone): Notification {
        val title = context.getString(R.string.workout_all_sets_done_title, routineTitle(done.routineName))
        val text = context.getString(R.string.workout_all_sets_done_text, workoutMinutesText(done.minutes), done.setCount)
        val open = if (done.canFinishHere) openAppIntent() else MainActivity.finishWorkoutIntent(context, done.workoutId)
        return doneBuilder(title, text, open)
            .apply {
                if (done.canFinishHere) {
                    addAction(
                        NotificationCompat.Action(
                            0,
                            context.getString(R.string.next_set_finish),
                            RestTimerActionReceiver.finishPendingIntent(context, done.workoutId),
                        ),
                    )
                }
            }
            .build()
    }

    /** "운동 완료" 알림(#171 E). 본문 "가슴 루틴 · 52분 · 16세트 · 최고 기록 2개". 누르면 그 운동의 요약(LOG-15)이 열린다. */
    fun finished(finished: FinishedWorkout): Notification {
        val base = context.getString(
            R.string.workout_finished_notification_text,
            routineTitle(finished.routineName),
            workoutMinutesText(finished.minutes),
            finished.setCount,
        )
        val text = if (finished.recordCount > 0) {
            context.getString(R.string.workout_rest_next_value, base, context.getString(R.string.report_records_count, finished.recordCount))
        } else {
            base
        }
        return doneBuilder(context.getString(R.string.workout_finished_notification_title), text, MainActivity.summaryIntent(context, finished.workoutId))
            .build()
    }

    @SuppressLint("MissingPermission")
    override fun postAllDone(done: AllSetsDone) {
        if (enabled()) manager.notify(DONE_ID, allDone(done))
    }

    @SuppressLint("MissingPermission")
    override fun postFinished(finished: FinishedWorkout) {
        // "모든 세트 완료"를 대신한다. 자리는 따로 둔다([FINISHED_ID]).
        manager.cancel(DONE_ID)
        if (enabled()) manager.notify(FINISHED_ID, finished(finished))
    }

    /**
     * 끝 알림(휴식 끝, 모든 세트 완료)과 운동 완료 알림의 공통 틀. 끝 알림은 같은 ID라 하나만 보인다. 저절로 지워지지 않고 밀어서 지울 수 있다.
     * 다른 앱을 쓰는 중에도 보이도록 중요도 높은 채널에 조용히 띄운다. 잠금 화면에도 내용을 보인다.
     */
    private fun doneBuilder(title: String, text: String?, open: PendingIntent): NotificationCompat.Builder {
        ensureChannels()
        return NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_rest_timer)
            .setContentTitle(title)
            .apply { text?.let(::setContentText) }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(open)
    }

    /** 끝내기를 잊은 운동의 알림(REST-10, #255). 누르면 그 운동의 운동 중 화면이 열리고 운동 시간을 고른다. 끝내는 버튼은 두지 않는다. */
    fun forgotten(workoutId: Long): Notification {
        ensureChannels()
        val text = context.getString(R.string.forgotten_notification_text)
        return NotificationCompat.Builder(context, CHANNEL_FORGOTTEN)
            .setSmallIcon(R.drawable.ic_rest_timer)
            .setContentTitle(context.getString(R.string.forgotten_notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(MainActivity.chooseFinishTimeIntent(context, workoutId))
            .build()
    }

    /** 같은 운동을 끝내는 알림이 둘 뜨지 않게 끝 알림(휴식 끝, 모든 세트 완료)을 대신한다. */
    @SuppressLint("MissingPermission")
    fun postForgotten(workoutId: Long) {
        manager.cancel(DONE_ID)
        if (enabled()) manager.notify(FORGOTTEN_ID, forgotten(workoutId))
    }

    fun cancelForgotten() = manager.cancel(FORGOTTEN_ID)

    /** 루틴 이름. 빈 운동이면 "빈 운동"이다. */
    private fun routineTitle(name: String?): String = name ?: context.getString(R.string.workout_empty_title)

    /** 운동 시간 "52분", "1시간 15분"(docs/DESIGN.md "숫자와 단위"). */
    private fun workoutMinutesText(minutes: Long): String = if (minutes < 60) {
        context.getString(R.string.workout_duration_minutes, minutes.toInt())
    } else {
        context.getString(R.string.workout_duration_hours_minutes, (minutes / 60).toInt(), (minutes % 60).toInt())
    }

    override fun cancelDone() = manager.cancel(DONE_ID)

    /** "운동 완료"([FINISHED_ID])를 지운다. 앱이 화면에 나올 때 부른다. */
    fun cancelFinished() = manager.cancel(FINISHED_ID)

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
        const val CHANNEL_FORGOTTEN = "forgotten_workout"
        const val ONGOING_ID = 1
        const val DONE_ID = 2

        /** "운동 완료"(#171 E). 끝 알림 자리와 따로 둔다. 운동이 끝나면 운동 화면이 휴식을 정리하며 끝 알림을 지우기 때문이다. */
        const val FINISHED_ID = 3

        /** 끝내기를 잊은 운동(#255). 앱이 보일 때 지우는 끝 알림과 자리를 나눈다. */
        const val FORGOTTEN_ID = 4
        private const val TAG = "RestTimer"
    }
}
