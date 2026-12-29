package io.github.zzunsik.nextset.rest

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.domain.rest.RestTimerRules

/**
 * 휴식 알림의 버튼(시간 늘리기, 건너뛰기, 세트 완료, 타이머 시작), "모든 세트 완료" 알림의 '운동 끝내기'(#171),
 * 사용자가 알림을 지운 것을 받는다.
 * 화면을 열지 않는다(docs/rest-timer.md "버튼(액션)": targetSdk 31 이상에서 리시버가 액티비티를 여는 것은 막힌다).
 *
 * '세트 완료', '타이머 시작', '운동 끝내기'는 저장소를 읽고 써서 [goAsync]로 끝날 때까지 리시버를 붙잡는다(LOG-22).
 */
class RestTimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as NextSetApplication).container
        val timer = container.restTimer
        when (intent.action) {
            ACTION_DECREASE -> timer.adjust(-RestTimerRules.STEP_SECONDS)
            ACTION_INCREASE -> timer.adjust(RestTimerRules.STEP_SECONDS)
            // 알림 창에서 건너뛰어도 다음 세트를 누를 곳이 남도록 같은 모양의 끝 알림을 띄운다(#171 D).
            ACTION_SKIP -> timer.skipFromNotification()
            ACTION_DISMISSED -> {
                timer.onOngoingDismissed()
                // 세트 타이머가 도는 동안 뜬 휴식 알림을 지웠다. 휴식이 끝나도 같은 자리에 세트 타이머 알림을 다시 띄우지 않는다(#226).
                // 휴식이 이미 끝났으면 늦게 도착한 것이다. 그 자리에는 세트 타이머 알림이 새로 보이므로 막지 않는다.
                if (timer.state.value?.finished == false) container.setTimer.onOngoingDismissed()
            }
            ACTION_SET_TIMER_DISMISSED -> container.setTimer.onOngoingDismissed()
            ACTION_FINISH_WORKOUT -> {
                val workoutId = intent.getLongExtra(EXTRA_WORKOUT_ID, NO_ID)
                if (workoutId == NO_ID) return
                val actions = container.notificationSetActions
                val pending = goAsync()
                container.launchInApp(onDone = pending::finish) { actions.finishWorkout(workoutId) }
            }
            ACTION_COMPLETE_SET, ACTION_START_SET_TIMER -> {
                val workoutId = intent.getLongExtra(EXTRA_WORKOUT_ID, NO_ID)
                val setId = intent.getLongExtra(EXTRA_SET_ID, NO_ID)
                if (workoutId == NO_ID || setId == NO_ID) return
                val actions = container.notificationSetActions
                val pending = goAsync()
                container.launchInApp(onDone = pending::finish) {
                    if (intent.action == ACTION_COMPLETE_SET) actions.completeSet(workoutId, setId) else actions.startSetTimer(workoutId, setId)
                }
            }
        }
    }

    companion object {
        const val ACTION_DECREASE = "io.github.zzunsik.nextset.rest.DECREASE"
        const val ACTION_INCREASE = "io.github.zzunsik.nextset.rest.INCREASE"
        const val ACTION_SKIP = "io.github.zzunsik.nextset.rest.SKIP"
        const val ACTION_DISMISSED = "io.github.zzunsik.nextset.rest.DISMISSED"
        const val ACTION_SET_TIMER_DISMISSED = "io.github.zzunsik.nextset.rest.SET_TIMER_DISMISSED"
        const val ACTION_COMPLETE_SET = "io.github.zzunsik.nextset.rest.COMPLETE_SET"
        const val ACTION_START_SET_TIMER = "io.github.zzunsik.nextset.rest.START_SET_TIMER"
        const val ACTION_FINISH_WORKOUT = "io.github.zzunsik.nextset.rest.FINISH_WORKOUT"
        const val EXTRA_WORKOUT_ID = "workout_id"
        const val EXTRA_SET_ID = "set_id"
        private const val NO_ID = -1L

        private val REQUEST_CODES = mapOf(
            ACTION_DECREASE to 1,
            ACTION_INCREASE to 2,
            ACTION_SKIP to 3,
            ACTION_DISMISSED to 4,
            ACTION_COMPLETE_SET to 5,
            ACTION_START_SET_TIMER to 6,
            ACTION_FINISH_WORKOUT to 7,
            ACTION_SET_TIMER_DISMISSED to 8,
        )

        /** 이 앱 안에서만 받는 명시적 인텐트. 내용을 바꿀 수 없다(FLAG_IMMUTABLE, docs/rest-timer.md). */
        fun pendingIntent(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODES.getValue(action),
            Intent(context, RestTimerActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** "모든 세트 완료" 알림의 '운동 끝내기'(#171 E). 그 운동만 끝낸다. */
        fun finishPendingIntent(context: Context, workoutId: Long): PendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODES.getValue(ACTION_FINISH_WORKOUT),
            Intent(context, RestTimerActionReceiver::class.java)
                .setAction(ACTION_FINISH_WORKOUT)
                .putExtra(EXTRA_WORKOUT_ID, workoutId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /**
         * 알림에 보인 세트를 다루는 버튼의 인텐트. 운동과 세트를 담아, 그 사이 다음 세트가 바뀌었으면 다른 세트를 건드리지 않는다.
         * 알림을 고칠 때마다 담은 값을 새로 바꾼다(FLAG_UPDATE_CURRENT).
         */
        fun setPendingIntent(context: Context, action: String, workoutId: Long, setId: Long): PendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODES.getValue(action),
            Intent(context, RestTimerActionReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_WORKOUT_ID, workoutId)
                .putExtra(EXTRA_SET_ID, setId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
