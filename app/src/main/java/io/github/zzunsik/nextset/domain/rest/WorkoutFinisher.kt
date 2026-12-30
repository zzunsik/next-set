package io.github.zzunsik.nextset.domain.rest

import io.github.zzunsik.nextset.domain.model.FinishResult
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rule.RoutineUpdatePlan
import io.github.zzunsik.nextset.domain.rule.planRoutineUpdate
import io.github.zzunsik.nextset.domain.rule.recordSetIdsAgainst
import io.github.zzunsik.nextset.domain.rule.stats
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

/** 끝내기 전에 물어야 하는 것(docs/DESIGN.md "끝내기의 순서" 1·2번). 루틴 반영(3번)은 저장소를 읽어야 해서 따로 본다. */
sealed interface FinishBlocker {
    /** 완료한 세트가 없다. 버릴지 묻는다. */
    data object NoCompletedSets : FinishBlocker

    /** 완료하지 않은 세트가 [count]개 있다. 기록에 남지 않는다고 알린다. */
    data class IncompleteSets(val count: Int) : FinishBlocker
}

/** 끝내기 1·2번 물음. 물을 것이 없으면 null이다. */
fun Workout.finishBlocker(): FinishBlocker? {
    val sets = exercises.flatMap { it.sets }
    val completed = sets.count { it.isCompleted }
    return when {
        completed == 0 -> FinishBlocker.NoCompletedSets
        completed < sets.size -> FinishBlocker.IncompleteSets(sets.size - completed)
        else -> null
    }
}

/**
 * 모든 세트를 끝낸 진행 중인 운동(#171 E). "모든 세트 완료" 알림에 쓴다.
 * [canFinishHere]가 거짓이면 루틴과 달라져(LOG-10) 알림에서 끝낼 수 없다. 앱에서 물어야 한다.
 */
data class AllSetsDone(
    val workoutId: Long,
    val routineName: String?,
    /** 시작부터 지금까지의 분. */
    val minutes: Long,
    val setCount: Int,
    val canFinishHere: Boolean,
)

/** 알림에서 끝낸 운동(#171 E). "운동 완료" 알림에 쓴다. 숫자는 요약(LOG-15)과 같은 규칙이다. */
data class FinishedWorkout(
    val workoutId: Long,
    val routineName: String?,
    val minutes: Long,
    val setCount: Int,
    val recordCount: Int,
)

/** 고른 끝낸 시각 [chosen]을 시작 시각이나 마지막 세트를 완료한 시각보다 앞서지 않게 맞춘다(#255). */
private fun Workout.endNotBefore(chosen: Instant): Instant = listOfNotNull(chosen, startedAt, pause()?.lastCompletedAt).max()

/** [WorkoutFinisher.finish]의 결과. */
sealed interface FinishOutcome {
    /** 끝냈다. 완료한 세트가 없었으면 [FinishResult.DISCARDED_EMPTY]다. 운동이 없거나 이미 끝나 있었으면 [result]가 null이다. */
    data class Done(val result: FinishResult?) : FinishOutcome

    /** 루틴에 반영하지 못해 끝내지 않았다(#80). 운동은 진행 중인 채 남는다. */
    data object RoutineUpdateFailed : FinishOutcome
}

/**
 * 운동 끝내기(LOG-10, LOG-15). 운동 중 화면, 홈의 "끝내고 새로 시작", 알림의 '운동 끝내기'(#171 E)가 같이 쓴다.
 * 화면이 없어도 돌아야 하므로 저장소에서 읽고 쓴다([SetCompleter]와 같다).
 */
class WorkoutFinisher(
    private val workouts: WorkoutRepository,
    private val routines: RoutineRepository,
    private val clock: () -> Instant = Instant::now,
    /** 루틴 반영이 실패했을 때. 로그를 남기는 데 쓴다. */
    private val onRoutineUpdateError: (Exception) -> Unit = {},
) {
    /** 루틴과 달라진 내용. 운동이 없거나, 빈 운동이거나, 루틴이 지워졌거나, 달라진 것이 없으면 null이다. */
    suspend fun routinePlan(workoutId: Long): RoutineUpdatePlan? = workout(workoutId)?.let { routinePlan(it) }

    private suspend fun routinePlan(workout: Workout): RoutineUpdatePlan? {
        val routineId = workout.routineId ?: return null
        val routine = routines.observeRoutine(routineId).first() ?: return null
        return planRoutineUpdate(workout, routine)
    }

    /**
     * 운동을 끝낸다. [applyToRoutine]이면 먼저 루틴에 반영한다(LOG-10).
     * 반영이 실패하면 끝내지 않고 [FinishOutcome.RoutineUpdateFailed]다(#80). 반영은 한 트랜잭션이라(#72) 루틴은 반영 전 그대로이고
     * 운동도 진행 중인 채 저장돼 있어 기록을 잃지 않는다. 취소는 그대로 넘긴다.
     *
     * [finishedAt]은 사용자가 고른 끝낸 시각이다(#255). 없으면 지금이다. 시작 시각이나 마지막 세트를 완료한 시각보다 앞서지 않게 맞춘다.
     * 그 사이 다른 곳에서 끝냈거나 버린 운동이면 아무것도 고치지 않는다.
     */
    suspend fun finish(workoutId: Long, applyToRoutine: Boolean, finishedAt: Instant? = null): FinishOutcome {
        if (applyToRoutine && workout(workoutId)?.isInProgress == true) {
            try {
                routinePlan(workoutId)?.let { routines.applyRoutineUpdate(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onRoutineUpdateError(e)
                return FinishOutcome.RoutineUpdateFailed
            }
        }
        return FinishOutcome.Done(
            workouts.finishWorkoutIfInProgress(workoutId) { workout -> finishedAt?.let(workout::endNotBefore) ?: clock() },
        )
    }

    /**
     * 모든 세트를 끝낸 진행 중인 운동이면 그 내용, 아니면 null이다(운동이 없거나 끝났거나, 세트가 없거나, 남은 세트가 있다).
     * 루틴과 달라졌으면 [AllSetsDone.canFinishHere]가 거짓이다.
     */
    suspend fun allSetsDone(workoutId: Long): AllSetsDone? {
        val workout = workout(workoutId)?.takeIf { it.isInProgress } ?: return null
        val sets = workout.exercises.flatMap { it.sets }
        if (sets.isEmpty() || workout.finishBlocker() != null) return null
        return AllSetsDone(
            workoutId = workoutId,
            routineName = workout.routineName,
            minutes = Duration.between(workout.startedAt, clock()).toMinutes().coerceAtLeast(0),
            setCount = sets.size,
            canFinishHere = routinePlan(workout) == null,
        )
    }

    /**
     * 알림에서 끝낸다(#171 E). 모든 세트를 끝냈고 루틴과 같을 때만 끝내고, 아니면 아무것도 하지 않고 null이다.
     * 다 못 한 세트(끝내기 2번)와 루틴 반영(3번)은 알림에서 물을 수 없어서다. 끝낸 뒤의 숫자는 요약(LOG-15)과 같은 규칙으로 센다.
     * 남은 세트는 끝내는 트랜잭션 안에서 다시 확인한다([WorkoutRepository.finishWorkoutIfAllDone]). 루틴과 같은지는 그 앞에서 본다.
     * 그 사이 종목이나 세트를 더하면 남은 세트가 생겨 트랜잭션 안의 확인에 걸린다. 지우거나 종목 순서를 바꿔 루틴과 달라지는 경우는 이 확인 밖이다(드물다).
     */
    suspend fun finishHere(workoutId: Long): FinishedWorkout? {
        if (allSetsDone(workoutId)?.canFinishHere != true) return null
        // 확인과 쓰기 사이에 앱에서 세트를 더했을 수 있다. 남은 세트는 저장소가 쓰는 트랜잭션 안에서 다시 본다.
        if (workouts.finishWorkoutIfAllDone(workoutId, clock()) != FinishResult.FINISHED) return null
        val finished = workout(workoutId) ?: return null
        val stats = finished.stats()
        return FinishedWorkout(
            workoutId = workoutId,
            routineName = finished.routineName,
            minutes = stats.minutes,
            setCount = stats.setCount,
            recordCount = finished.recordSetIdsAgainst(workouts.observeFinishedWorkouts().first()).size,
        )
    }

    private suspend fun workout(workoutId: Long): Workout? = workouts.observeWorkout(workoutId).first()
}
