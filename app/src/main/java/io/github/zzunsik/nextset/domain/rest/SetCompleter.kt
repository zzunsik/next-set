package io.github.zzunsik.nextset.domain.rest

import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rule.isFilled
import io.github.zzunsik.nextset.domain.rule.nextSet
import io.github.zzunsik.nextset.domain.rule.restSecondsFor
import java.time.Instant
import kotlinx.coroutines.flow.first

/**
 * 화면 없이 세트를 완료하고 휴식을 잇는다. 세트 타이머(LOG-18)와 알림의 '세트 완료'(LOG-22)가 같이 쓴다.
 *
 * 화면이 없어도 돌아야 하므로 화면 상태가 아니라 저장소에서 읽는다. 휴식 규칙은 화면에서 완료할 때와 같다:
 * 완료하지 않은 다른 세트가 있으면 종목의 휴식 시간(없으면 기본값)으로 시작하고, 없으면(운동의 마지막 세트) 휴식을 끝낸다.
 * 최고 기록 판정은 저장소가 완료하면서 한다(LOG-14).
 */
class SetCompleter(
    private val workouts: WorkoutRepository,
    private val settings: SettingsRepository,
    private val restTimer: RestTimer,
    private val clock: () -> Instant = Instant::now,
) {
    /**
     * [setId]를 지금 든 값 그대로 완료한다. 운동이 없거나 끝났거나, 세트가 없거나 이미 완료했으면 아무것도 하지 않고 null이다.
     * [requireFilled]이면 값이 빈 세트도 완료하지 않는다. 알림은 값을 고칠 수 없어서다(LOG-22).
     */
    suspend fun complete(workoutId: Long, setId: Long, requireFilled: Boolean = false): CompletedSet? {
        val workout = workouts.observeWorkout(workoutId).first()?.takeIf { it.isInProgress } ?: return null
        val exercise = workout.exercises.firstOrNull { item -> item.sets.any { it.id == setId } } ?: return null
        val set = exercise.sets.first { it.id == setId }
        if (set.isCompleted) return null
        if (requireFilled && !set.value.isFilled(exercise.recordType)) return null
        val completion = workouts.completeSet(setId, clock())
        val othersLeft = workout.exercises.any { item -> item.sets.any { !it.isCompleted && it.id != setId } }
        if (othersLeft) {
            val defaultRest = settings.observeSettings().first().defaultRestSeconds
            restTimer.start(workoutId, setId, restSecondsFor(exercise.exercise.restSeconds, defaultRest))
        } else {
            restTimer.cancel()
        }
        return CompletedSet(workoutId, setId, exercise.exercise.nameKo, completion.isNewRecord, restStarted = othersLeft)
    }
}

/** [SetCompleter.complete]의 결과. [restStarted]가 거짓이면 운동의 마지막 세트라 휴식을 끝냈다. */
data class CompletedSet(
    val workoutId: Long,
    val setId: Long,
    val exerciseName: String,
    val isNewRecord: Boolean,
    val restStarted: Boolean,
)

/** 알림 버튼이 다음 세트에 하는 일(LOG-22). */
enum class NextSetAction {
    /** 미리 채운 값 그대로 완료한다. */
    COMPLETE,

    /** 시간 종목이라 입력 칸의 시간으로 세트 타이머를 시작한다(LOG-18). */
    START_TIMER,
}

/**
 * 알림에 적고 알림 버튼이 다룰 다음 세트(LOG-22). 값은 저장된 값 그대로다.
 * [action]이 null이면 버튼을 내지 않는다(값이 비었거나 시간 종목의 시간이 0이다).
 */
data class NotificationNextSet(
    val workoutId: Long,
    val setId: Long,
    val exerciseName: String,
    val recordType: RecordType,
    /** 1부터 센다. */
    val setNumber: Int,
    val setCount: Int,
    val value: SetValue,
    val action: NextSetAction?,
)

/** 진행 중인 운동의 다음 세트(LOG-06)를 알림에 쓸 꼴로. 끝났거나 남은 세트가 없으면 null이다. */
fun Workout.notificationNextSet(): NotificationNextSet? {
    if (!isInProgress) return null
    val ref = nextSet() ?: return null
    val sets = ref.exercise.sets.sortedBy { it.position }
    val action = when {
        ref.exercise.recordType == RecordType.DURATION ->
            NextSetAction.START_TIMER.takeIf { (ref.set.value.durationSeconds ?: 0) > 0 }
        ref.set.value.isFilled(ref.exercise.recordType) -> NextSetAction.COMPLETE
        else -> null
    }
    return NotificationNextSet(
        workoutId = id,
        setId = ref.set.id,
        exerciseName = ref.exercise.exercise.nameKo,
        recordType = ref.exercise.recordType,
        setNumber = sets.indexOfFirst { it.id == ref.set.id } + 1,
        setCount = sets.size,
        value = ref.set.value,
        action = action,
    )
}
