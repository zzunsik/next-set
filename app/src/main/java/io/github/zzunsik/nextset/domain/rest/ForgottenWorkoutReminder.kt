package io.github.zzunsik.nextset.domain.rest

import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** 마지막 세트를 완료하고 이만큼 지나면 끝내기를 잊은 것으로 본다(#255). */
val FORGOTTEN_AFTER: Duration = Duration.ofMinutes(20)

/**
 * 진행 중인 운동의 한 번의 멈춤(#255). 마지막 세트를 완료한 때부터 다음 세트를 완료할 때까지다.
 * 세트를 더 완료하거나 완료를 풀면 [lastCompletedAt]이 바뀌어 다른 멈춤이 된다.
 */
data class WorkoutPause(val workoutId: Long, val lastCompletedAt: Instant) {
    /** 알릴 시각. */
    val remindAt: Instant get() = lastCompletedAt.plus(FORGOTTEN_AFTER)
}

/** 지금의 멈춤. 끝났거나 완료한 세트가 없으면 null이다. 저장된 완료 시각으로 정하므로 앱이 꺼졌다 켜져도 같다. */
fun Workout.pause(): WorkoutPause? {
    if (!isInProgress) return null
    val last = exercises.flatMap { it.sets }.mapNotNull { it.completedAt }.maxOrNull() ?: return null
    return WorkoutPause(id, last)
}

/** 이미 알린 멈춤과 "계속 운동"을 고른 멈춤. 앱이 꺼졌다 켜져도 남아야 한다. */
interface PauseMemory {
    var notified: WorkoutPause?
    var continued: WorkoutPause?
}

/** [ForgottenWorkoutReminder]가 바깥에 시키는 일. 앱에서는 알람과 알림이고 테스트는 기록만 한다. */
interface ForgottenWorkoutEffects {
    /** [delay] 뒤에 [ForgottenWorkoutReminder.onAlarm]을 부르게 한다. 앞의 예약은 없어진다. */
    fun schedule(delay: Duration)

    fun cancelAlarm()

    /** 휴대폰 알림을 띄운다. 같은 운동의 끝 알림(휴식 끝, 모든 세트 완료)은 대신한다. */
    fun postReminder(workoutId: Long)

    fun cancelReminder()
}

/**
 * 끝내기를 잊은 운동 알리기(LOG-23, REST-10, #255). 앱에 하나다.
 *
 * 세트를 완료하고 운동을 끝내는 길은 여럿이지만(화면, 알림, 세트 타이머, 홈, 백업 가져오기) 모두 데이터베이스를 거친다.
 * 그래서 길마다 예약을 고치지 않고 [watch]가 진행 중인 운동을 따라가며 예약하고 취소한다.
 *
 * 운동을 끝내거나 고치지 않는다. 묻기만 하고, 끝내는 것은 사용자가 고른 뒤 화면이 한다.
 */
class ForgottenWorkoutReminder(
    private val workouts: WorkoutRepository,
    private val memory: PauseMemory,
    private val effects: ForgottenWorkoutEffects,
    /** 세고 있는 세트 타이머. 도는 동안은 진행 중으로 보고 알리지 않는다. */
    private val setTimer: StateFlow<SetTimerState?>? = null,
    private val clock: () -> Instant = Instant::now,
) {
    /** 알림을 띄우는 일과 화면이 "물었다"고 남기는 일을 차례로 한다. 그러지 않으면 대화상자를 보인 뒤에 알림이 올 수 있다. */
    private val lock = Any()

    /** 앱이 화면에 나온 때. 가려져 있으면 null이다. */
    private var visibleSince: Instant? = null
    private var shownWorkoutId: Long? = null

    /** [watch]가 마지막으로 본 멈춤. 앱이 보이거나 가려질 때 저장소를 다시 읽지 않고 바로 판단한다. */
    private var watched: WorkoutPause? = null

    /** 진행 중인 운동과 세트 타이머를 따라가며 예약을 맞춘다. 앱이 살아 있는 동안 돈다. */
    suspend fun watch() {
        val timing: Flow<Long?> = (setTimer ?: flowOf(null)).map { it?.workoutId }
        combine(workouts.observeInProgressWorkout().map { it?.pause() }, timing) { pause, timedId -> pause to (pause != null && timedId == pause.workoutId) }
            .distinctUntilChanged()
            .collect { (pause, timerRunning) -> update(pause, timerRunning) }
    }

    private fun update(pause: WorkoutPause?, timerRunning: Boolean): Unit = synchronized(lock) {
        watched = pause
        // 떠 있는 알림은 알린 그 멈춤의 것이다. 멈춤이 끝났으면 지운다.
        if (pause == null || memory.notified != pause) effects.cancelReminder()
        if (pause == null || timerRunning || isSettled(pause)) {
            effects.cancelAlarm()
            return
        }
        val delay = Duration.between(clock(), pause.remindAt)
        when {
            delay > Duration.ZERO -> effects.schedule(delay)
            // 이미 지났는데 앱을 보고 있다(지난 채로 앱을 열었거나, 완료를 풀었거나, 세트 타이머를 멈춤). 앱 안에서 보인다.
            // 보지 못하고 나가면 [onAppHidden]이 예약한다.
            visibleSince != null -> effects.cancelAlarm()
            // 앱을 여는 중일 수 있어 조금 기다린다. 그사이 앱이 보이면 [onAppVisible]이 예약을 없앤다.
            else -> effects.schedule(OVERDUE_DELAY)
        }
    }

    /** 알람이 울렸다. 그사이 바뀌었을 수 있어 저장된 운동으로 다시 본다. */
    suspend fun onAlarm() {
        val pause = currentPause() ?: return
        val posted = synchronized(lock) {
            when {
                isSettled(pause) || isTimerRunning(pause.workoutId) -> false
                // 벽시계를 뒤로 돌렸다. 남은 만큼 다시 기다린다.
                clock() < pause.remindAt -> {
                    effects.schedule(Duration.between(clock(), pause.remindAt))
                    false
                }
                // 운동 중 화면을 보고 있으면 그 화면이 대화상자로 묻는다([onAsked]). 메모를 적는 중이라 아직 묻지 못했으면 나갈 때 다시 예약한다.
                shownWorkoutId == pause.workoutId -> false
                // 이미 지난 채로 앱을 열었다. 앱 안에서 보이고, 보지 못하고 나가면 [onAppHidden]이 다시 예약한다.
                visibleSince?.let { it >= pause.remindAt } == true -> false
                else -> {
                    post(pause)
                    true
                }
            }
        }
        // 읽고 띄우는 사이에 운동이 끝났거나 세트를 완료했으면 [update]가 지운 뒤에 띄운 것이다. 도로 지운다.
        if (posted && currentPause() != pause) effects.cancelReminder()
    }

    /**
     * "모든 세트 완료" 알림의 '운동 끝내기'를 20분이 지나 눌렀다. 알림에서는 시간을 고를 수 없으므로 끝내지 않고 이 알림으로 바꾼다.
     * 바꿨으면 참이다.
     */
    suspend fun remindInsteadOfFinishing(workoutId: Long): Boolean {
        val workout = workouts.observeWorkout(workoutId).first() ?: return false
        if (!shouldAsk(workout)) return false
        val pause = workout.pause() ?: return false
        synchronized(lock) { post(pause) }
        return true
    }

    /**
     * 앱이 화면에 나왔다. 이미 20분이 지났으면 앱을 보는 동안에는 휴대폰 알림을 새로 띄우지 않는다. 홈의 이어서 하기 면([onIdleShown])이나
     * 운동 중 화면([onAsked])이 보여야 알린 것이다. 떠 있는 알림은 둔다. 운동 중 화면에서 묻거나 운동이 끝나면 지운다.
     *
     * 액티비티가 부른 순서가 그대로 남도록 여기와 [onAppHidden]은 기다리지 않는다. 저장소는 [watch]가 읽는다.
     */
    fun onAppVisible(): Unit = synchronized(lock) {
        visibleSince = clock()
        if (overduePause() != null) effects.cancelAlarm()
    }

    /** 앱이 가려졌다. 20분이 지났는데 홈도 운동 중 화면도 보지 않고 나갔으면 휴대폰 알림을 예약한다. 화면을 돌리는 중일 수 있어 조금 기다린다. */
    fun onAppHidden(): Unit = synchronized(lock) {
        visibleSince = null
        if (overduePause() != null) effects.schedule(OVERDUE_DELAY)
    }

    /** 홈의 이어서 하기 면에 [pause] 뒤로 지난 시간이 보인다. 휴대폰 알림은 필요 없다. 떠 있는 알림은 둔다. */
    fun onIdleShown(pause: WorkoutPause): Unit = synchronized(lock) {
        if (clock() >= pause.remindAt && !isSettled(pause)) settle(pause)
    }

    /** 20분이 지났는데 아직 알리지 않은 멈춤. */
    private fun overduePause(): WorkoutPause? =
        watched?.takeIf { clock() >= it.remindAt && !isSettled(it) && !isTimerRunning(it.workoutId) }

    /** 운동 중 화면이 보인다. */
    fun onWorkoutShown(workoutId: Long): Unit = synchronized(lock) { shownWorkoutId = workoutId }

    fun onWorkoutHidden(workoutId: Long): Unit = synchronized(lock) { if (shownWorkoutId == workoutId) shownWorkoutId = null }

    /** 끝낼 때 운동 시간을 물어야 하는가. 20분이 지났고, "계속 운동"을 고르지 않았고, 세트 타이머가 돌지 않는다. */
    fun shouldAsk(workout: Workout): Boolean {
        val pause = workout.pause() ?: return false
        return clock() >= pause.remindAt && memory.continued != pause && !isTimerRunning(workout.id)
    }

    /** 마지막 세트를 완료한 시각. 완료한 세트가 없거나 세트 타이머가 돌면 null이다. 홈의 이어서 하기 면이 [FORGOTTEN_AFTER]가 지났을 때 보인다. */
    fun idleSince(workout: Workout): Instant? = workout.pause()?.takeUnless { isTimerRunning(workout.id) }?.lastCompletedAt

    /** 운동 중 화면이 대화상자로 물었다. 휴대폰 알림은 필요 없다. */
    fun onAsked(pause: WorkoutPause): Unit = synchronized(lock) {
        settle(pause)
        effects.cancelReminder()
    }

    /** "계속 운동"을 골랐다. 다음 세트를 완료하고 다시 20분이 지날 때까지 묻지 않는다. */
    fun onContinue(pause: WorkoutPause): Unit = synchronized(lock) {
        memory.continued = pause
        effects.cancelAlarm()
        effects.cancelReminder()
    }

    private fun isSettled(pause: WorkoutPause) = memory.notified == pause || memory.continued == pause

    /** [pause]를 알린 것으로 남긴다. 화면이 늦게 따라와 앞의 멈춤을 보였으면 그사이 새로 건 예약은 두어야 한다. */
    private fun settle(pause: WorkoutPause) {
        memory.notified = pause
        if (watched == null || watched == pause) effects.cancelAlarm()
    }

    /** 먼저 남기고 띄운다. 띄운 직후 프로세스가 죽어도 같은 멈춤을 두 번 알리지 않는다. */
    private fun post(pause: WorkoutPause) {
        settle(pause)
        effects.postReminder(pause.workoutId)
    }

    private fun isTimerRunning(workoutId: Long) = setTimer?.value?.workoutId == workoutId

    private suspend fun currentPause(): WorkoutPause? = workouts.observeInProgressWorkout().first()?.pause()

    private companion object {
        val OVERDUE_DELAY: Duration = Duration.ofSeconds(5)
    }
}
