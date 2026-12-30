package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.RestTimer
import io.github.zzunsik.nextset.domain.rest.SetCompleter
import io.github.zzunsik.nextset.domain.rest.SetTimer
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.AllSetsDone
import io.github.zzunsik.nextset.domain.rest.FinishedWorkout
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.domain.rest.WorkoutFinisher
import java.time.Instant
import kotlinx.coroutines.flow.first

/**
 * 알림의 '세트 완료'와 '타이머 시작'(LOG-22), "모든 세트 완료" 알림의 '운동 끝내기'(#171). 알림에 보인 그 세트(운동)만 다룬다.
 * 그 사이 앱에서 완료했거나 지웠거나 운동을 끝냈으면 아무것도 하지 않는다. 알림은 값을 고칠 수 없어 저장된 값 그대로다.
 */
class NotificationSetActions(
    private val workouts: WorkoutRepository,
    private val settings: SettingsRepository,
    private val restTimer: RestTimer,
    private val setTimer: SetTimer,
    private val completer: SetCompleter = SetCompleter(workouts, settings, restTimer),
    private val finisher: WorkoutFinisher? = null,
    private val notices: WorkoutNotices = WorkoutNotices.NONE,
    private val clock: () -> Instant = Instant::now,
    /** 끝내기를 잊은 운동 알리기(#255). */
    private val forgotten: ForgottenWorkoutReminder? = null,
) {
    /**
     * 세트를 완료하고 휴식을 잇는다. 완료했으면 참이다.
     * 운동의 마지막 세트면 휴식을 끝내고 "모든 세트 완료" 알림을 남긴다(#171 E). 알림 창에서 운동 끝내기까지 하게 하려는 것이다.
     */
    suspend fun completeSet(workoutId: Long, setId: Long): Boolean {
        // 세던 세트 타이머가 이 세트였으면 버린다. 화면에서 직접 완료할 때와 같다.
        setTimer.stopForSet(setId)
        val completed = completer.complete(workoutId, setId, requireFilled = true) ?: return false
        if (!completed.restStarted) postAllDone(workoutId)
        return true
    }

    /**
     * 세트 타이머가 세트를 완료했다(#171 E). 앱이 화면에 없을 때 운동의 마지막 세트였으면(휴식을 시작하지 않았으면)
     * "모든 세트 완료" 알림을 띄워 알림 창에서 운동 끝내기까지 하게 한다. 앱이 보이면 화면에서 끝낸다.
     */
    suspend fun onSetTimerCompleted(done: SetTimerFinished, appVisible: Boolean) {
        if (!done.restStarted && !appVisible) postAllDone(done.workoutId)
    }

    /** 모든 세트를 끝냈으면 "모든 세트 완료" 알림을 띄운다(#171 E). 세트 타이머가 화면 밖에서 마지막 세트를 완료했을 때도 부른다. */
    suspend fun postAllDone(workoutId: Long) {
        finisher?.allSetsDone(workoutId)?.let(notices::postAllDone)
    }

    /**
     * 알림의 '운동 끝내기'(#171 E). 끝냈으면 휴식과 세트 타이머를 정리하고 "운동 완료" 알림으로 바꾼 뒤 참이다.
     * 그 사이 앱에서 세트를 더했거나 루틴과 달라졌으면 끝내지 않고 알림을 지금 상태로 고친다. 모든 세트 완료가 아니게 됐으면 지운다.
     * 마지막 세트 뒤 20분이 지났으면 끝내지 않고 앱에서 운동 시간을 고르게 하는 알림으로 바꾼다(#255).
     */
    suspend fun finishWorkout(workoutId: Long): Boolean {
        val finisher = finisher ?: return false
        if (forgotten?.remindInsteadOfFinishing(workoutId) == true) return false
        val finished = finisher.finishHere(workoutId)
        if (finished == null) {
            finisher.allSetsDone(workoutId)?.let(notices::postAllDone) ?: notices.cancelDone()
            return false
        }
        // 운동 중 화면에서 끝낼 때와 같이 정리한다. "운동 완료"는 끝 알림과 자리가 달라 휴식을 정리해도 지워지지 않는다.
        restTimer.cancel()
        setTimer.cancel()
        notices.postFinished(finished)
        return true
    }

    /**
     * 시간 종목의 세트 타이머를 입력 칸의 시간으로 시작한다(LOG-18). 시작했으면 참이다.
     * 휴식 중이면 휴식을 끝내고 휴식 끝 알림도 지운다. 세트를 시작했으니 휴식은 끝났고, 알림 자리에 세트 타이머가 보이게 하려는 것이다.
     */
    suspend fun startSetTimer(workoutId: Long, setId: Long): Boolean {
        val workout = workouts.observeWorkout(workoutId).first()?.takeIf { it.isInProgress } ?: return false
        val exercise = workout.exercises.firstOrNull { item -> item.sets.any { it.id == setId } } ?: return false
        val set = exercise.sets.first { it.id == setId }
        if (exercise.recordType != RecordType.DURATION || set.isCompleted) return false
        val seconds = set.value.durationSeconds?.takeIf { it > 0 } ?: return false
        // 알림 시점은 시작하는 순간의 설정 값이다(SET-04).
        val alert = settings.observeSettings().first().setTimerAlertSeconds
        // 세트 타이머를 먼저 시작한다. 휴식을 먼저 끝내면 서비스가 둘 다 없다고 보고 멈출 수 있다.
        setTimer.start(workoutId, setId, seconds, alert)
        restTimer.cancel()
        // 세트를 시작했으니 운동도 시작했다(#213). 이미 흐르고 있으면 그대로다.
        workouts.startClock(workoutId, clock())
        return true
    }
}

/** 운동 끝내기에 관한 알림(#171 E). 앱에서는 [RestNotifications]이고 테스트는 기록만 한다. */
interface WorkoutNotices {
    fun postAllDone(done: AllSetsDone)

    fun postFinished(finished: FinishedWorkout)

    fun cancelDone()

    companion object {
        val NONE = object : WorkoutNotices {
            override fun postAllDone(done: AllSetsDone) = Unit
            override fun postFinished(finished: FinishedWorkout) = Unit
            override fun cancelDone() = Unit
        }
    }
}
