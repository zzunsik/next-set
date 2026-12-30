package io.github.zzunsik.nextset.rest

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.core.content.edit
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutEffects
import io.github.zzunsik.nextset.domain.rest.PauseMemory
import io.github.zzunsik.nextset.domain.rest.WorkoutPause
import java.time.Duration
import java.time.Instant

/** 끝내기를 잊은 운동의 알람을 받는다(#255). 저장소를 읽으므로 [goAsync]로 끝날 때까지 붙잡는다. */
class ForgottenWorkoutReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMIND) return
        val container = (context.applicationContext as NextSetApplication).container
        val pending = goAsync()
        container.launchInApp(onDone = pending::finish) { container.forgottenWorkouts.onAlarm() }
    }

    companion object {
        const val ACTION_REMIND = "io.github.zzunsik.nextset.rest.REMIND_FORGOTTEN_WORKOUT"
    }
}

/**
 * 알람과 알림(docs/rest-timer.md "끝내기를 잊은 운동 알리기(#255)").
 *
 * 권한이 필요 없는 부정확한 알람을 쓴다. Doze에서도 울리게 `setAndAllowWhileIdle`이고, 정한 시각보다 늦을 수 있다.
 * 단조 시계로 예약해 사용자가 시각을 바꿔도 밀리지 않는다. 기기를 끄면 없어지고 되살리지 않는다.
 */
class AndroidForgottenWorkoutEffects(
    private val context: Context,
    private val notifications: RestNotifications = RestNotifications(context),
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) : ForgottenWorkoutEffects {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    override fun schedule(delay: Duration) =
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, elapsed() + delay.toMillis(), alarmIntent())

    override fun cancelAlarm() = alarms.cancel(alarmIntent())

    override fun postReminder(workoutId: Long) = notifications.postForgotten(workoutId)

    override fun cancelReminder() = notifications.cancelForgotten()

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, ForgottenWorkoutReceiver::class.java).setAction(ForgottenWorkoutReceiver.ACTION_REMIND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/**
 * 이미 알린 멈춤과 "계속 운동"을 고른 멈춤을 기기에 남긴다. 운동 기록이 아니라 기기 상태라 데이터베이스와 백업에 넣지 않는다
 * (docs/architecture.md "백업에 넣지 않는 것"). [RestTimerStore]와 같다.
 */
class ForgottenWorkoutStore(private val prefs: SharedPreferences) : PauseMemory {
    constructor(context: Context) : this(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    override var notified: WorkoutPause?
        get() = read(NOTIFIED)
        set(value) = write(NOTIFIED, value)

    override var continued: WorkoutPause?
        get() = read(CONTINUED)
        set(value) = write(CONTINUED, value)

    private fun read(name: String): WorkoutPause? {
        if (!prefs.contains(name + COMPLETED_AT)) return null
        return WorkoutPause(prefs.getLong(name + WORKOUT, 0), Instant.ofEpochMilli(prefs.getLong(name + COMPLETED_AT, 0)))
    }

    private fun write(name: String, pause: WorkoutPause?) = prefs.edit {
        if (pause == null) {
            remove(name + WORKOUT)
            remove(name + COMPLETED_AT)
        } else {
            putLong(name + WORKOUT, pause.workoutId)
            putLong(name + COMPLETED_AT, pause.lastCompletedAt.toEpochMilli())
        }
    }

    private companion object {
        const val FILE_NAME = "forgotten_workout"
        const val NOTIFIED = "notified"
        const val CONTINUED = "continued"
        const val WORKOUT = "_workout_id"
        const val COMPLETED_AT = "_completed_at"
    }
}
