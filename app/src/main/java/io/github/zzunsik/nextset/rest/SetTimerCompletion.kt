package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.RestTimer
import io.github.zzunsik.nextset.domain.rest.SetCompleter
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import java.time.Instant

/**
 * 세트 타이머가 0이 되면 그 세트를 완료하고 휴식을 시작한다(LOG-18, REST-01).
 * 완료와 휴식 규칙은 알림의 '세트 완료'와 같은 [SetCompleter]가 한다.
 */
class SetTimerCompletion(
    workouts: WorkoutRepository,
    settings: SettingsRepository,
    restTimer: RestTimer,
    clock: () -> Instant = Instant::now,
) {
    private val completer = SetCompleter(workouts, settings, restTimer, clock)

    suspend operator fun invoke(state: SetTimerState): SetTimerFinished? =
        completer.complete(state.workoutId, state.setId)?.let { SetTimerFinished(it.workoutId, it.setId, it.exerciseName, it.isNewRecord, it.restStarted) }
}
