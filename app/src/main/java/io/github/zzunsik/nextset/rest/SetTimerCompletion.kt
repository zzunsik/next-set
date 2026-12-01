package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.RestTimer
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.domain.rule.restSecondsFor
import java.time.Instant
import kotlinx.coroutines.flow.first

/**
 * 세트 타이머가 0이 되면 그 세트를 완료하고 휴식을 시작한다(LOG-18, REST-01).
 * 화면이 없어도 돌아야 하므로 화면 상태가 아니라 저장소에서 읽는다. 휴식 규칙은 화면에서 완료할 때와 같다:
 * 완료하지 않은 다른 세트가 있으면 종목의 휴식 시간(없으면 기본값)으로 시작하고, 없으면 휴식을 끝낸다.
 */
class SetTimerCompletion(
    private val workouts: WorkoutRepository,
    private val settings: SettingsRepository,
    private val restTimer: RestTimer,
    private val clock: () -> Instant = Instant::now,
) {
    suspend operator fun invoke(state: SetTimerState): SetTimerFinished? {
        val workout = workouts.observeWorkout(state.workoutId).first()?.takeIf { it.isInProgress } ?: return null
        val exercise = workout.exercises.firstOrNull { item -> item.sets.any { it.id == state.setId } } ?: return null
        val set = exercise.sets.first { it.id == state.setId }
        if (set.isCompleted) return null
        val completion = workouts.completeSet(state.setId, clock())
        val othersLeft = workout.exercises.any { item -> item.sets.any { !it.isCompleted && it.id != state.setId } }
        if (othersLeft) {
            val defaultRest = settings.observeSettings().first().defaultRestSeconds
            restTimer.start(state.workoutId, state.setId, restSecondsFor(exercise.exercise.restSeconds, defaultRest))
        } else {
            restTimer.cancel()
        }
        return SetTimerFinished(state.workoutId, state.setId, exercise.exercise.nameKo, completion.isNewRecord)
    }
}
