package io.github.zzunsik.nextset.domain.repository

import io.github.zzunsik.nextset.domain.model.FinishResult
import io.github.zzunsik.nextset.domain.model.PersonalRecord
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetCompletion
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.model.WorkoutSummary
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * 운동 기록. 입력 한 번이 쓰기 한 번이다(NF-09). 진행 중인 운동도 끝난 기록과 같은 곳에 바로 쓴다(LOG-13).
 */
interface WorkoutRepository {
    /** 진행 중인 운동. 없으면 null이다(HOME-06, LOG-13). */
    fun observeInProgressWorkout(): Flow<Workout?>

    fun observeWorkout(id: Long): Flow<Workout?>

    /** 끝난 운동을 시작 시각의 역순으로(HIST-01). */
    fun observeHistory(): Flow<List<WorkoutSummary>>

    /**
     * 끝난 운동을 종목과 세트까지 시작 시각의 역순으로(HIST-01~HIST-03). 기록 목록의 한 줄, 요약의 숫자와 최고 기록 표시를
     * 이 목록 하나로 계산한다. 지난 기록을 고친 동안 생긴 완료하지 않은 세트도 들어 있다.
     */
    fun observeFinishedWorkouts(): Flow<List<Workout>>

    /**
     * 루틴에서 운동을 연다(HOME-01). 운동 시간은 아직 흐르지 않는다([startClock]). 루틴 이름, 종목, 목표, 기록 방식을 복사하고
     * 세트 수만큼 세트를 만들어 미리 채운 값(LOG-03)을 써 둔다.
     * 진행 중인 운동이 있으면 [io.github.zzunsik.nextset.domain.model.WorkoutInProgressException].
     */
    suspend fun startFromRoutine(routineId: Long, now: Instant): Long

    /** 빈 운동을 연다(HOME-05). 운동 시간은 위와 같이 아직 흐르지 않는다. 진행 중인 운동이 있으면 위와 같은 예외다. */
    suspend fun startEmpty(now: Instant): Long

    /**
     * 운동 시간을 [now]부터 흐르게 한다(LOG-16, #213). 이미 흐르거나, 끝났거나, 없는 운동이면 아무것도 하지 않는다.
     * 운동 시작 버튼과 세트 타이머가 부른다. 첫 세트를 완료할 때는 [completeSet]이 함께 한다.
     */
    suspend fun startClock(workoutId: Long, now: Instant)

    /**
     * 지난 날짜의 운동을 끝난 기록으로 바로 만든다(HIST-06). 종목과 세트는 아래 함수로 더한다.
     * 세트는 완료([completeSet])해야 기록으로 친다.
     * [routineId]를 주면 루틴에서 시작할 때([startFromRoutine])처럼 루틴 이름, 종목, 목표, 세트 수를 복사하고 값을 미리 채운다.
     * 미리 채운 세트는 완료하지 않은 상태다.
     */
    suspend fun addPastWorkout(startedAt: Instant, finishedAt: Instant, routineId: Long? = null): Long

    /** 운동 끝에 종목을 더한다. 종목의 지금 기록 방식을 복사하고 [setCount]만큼 세트를 미리 채워 만든다. */
    suspend fun addExercise(workoutId: Long, exerciseId: String, setCount: Int = 1): Long

    suspend fun removeExercise(workoutExerciseId: Long)

    suspend fun reorderExercises(workoutId: Long, orderedIds: List<Long>)

    /** 종목 끝에 세트를 더한다(LOG-09). 값은 미리 채운다(LOG-03). */
    suspend fun addSet(workoutExerciseId: Long): Long

    suspend fun deleteSet(setId: Long)

    /**
     * 지운 세트를 [position](0부터) 자리에 되살린다(LOG-09의 "되돌리기"). 그 자리부터 뒤의 세트는 한 칸씩 밀린다.
     * 자리가 세트 수보다 크면 끝에 붙인다. 기록 방식에 쓰지 않는 값은 비운다. 새 세트의 식별자를 돌려준다.
     */
    suspend fun restoreSet(workoutExerciseId: Long, position: Int, value: SetValue, completedAt: Instant?): Long

    /** 세트 값을 저장한다. 기록 방식에 쓰지 않는 값은 비운다. */
    suspend fun updateSet(setId: Long, value: SetValue)

    /**
     * 세트를 완료한다(LOG-04). 진행 중인 운동에서 최고 기록을 넘으면 [SetCompletion.isNewRecord]가 참이다(LOG-14).
     * 지난 기록을 고칠 때는 알리지 않는다. 아직 시작하지 않은 운동이면 [now]부터 운동 시간이 흐른다([startClock]).
     */
    suspend fun completeSet(setId: Long, now: Instant): SetCompletion

    suspend fun uncompleteSet(setId: Long)

    suspend fun updateWorkoutNote(workoutId: Long, note: String?)

    suspend fun updateExerciseNote(workoutExerciseId: Long, note: String?)

    /** 지난 기록의 시각을 고친다(HIST-05). 다른 시각이면 고친 기록으로 적는다([Workout.isEdited], #236). */
    suspend fun updateWorkoutTimes(workoutId: Long, startedAt: Instant, finishedAt: Instant)

    /**
     * 운동을 끝낸다. 완료하지 않은 세트와 세트가 남지 않은 종목을 지우고 끝난 시각을 쓴다.
     * 완료한 세트가 없으면 기록을 지운다. 그 루틴이 직접 고른 루틴이면 고른 것을 푼다(HOME-03).
     */
    suspend fun finishWorkout(workoutId: Long, now: Instant): FinishResult

    /**
     * 진행 중인 운동만 [finishWorkout]처럼 끝낸다(#255). 끝난 시각은 저장된 운동을 보고 [endOf]가 정한다.
     * 확인과 끝내기를 한 트랜잭션에서 해서 그 사이 다른 곳에서 끝냈거나 버렸어도 다시 끝내지 않는다. 그때는 null이다.
     */
    suspend fun finishWorkoutIfInProgress(workoutId: Long, endOf: (Workout) -> Instant): FinishResult?

    /**
     * 모든 세트를 완료한 진행 중인 운동만 끝낸다(#171, 알림의 '운동 끝내기'). 확인과 끝내기를 한 트랜잭션에서 해서
     * 그 사이 앱에서 세트를 더해도 다 못 한 운동을 끝내지 않는다. 끝내지 않았으면(운동이 없거나 끝났거나, 세트가 없거나,
     * 완료하지 않은 세트가 있다) null이다.
     */
    suspend fun finishWorkoutIfAllDone(workoutId: Long, now: Instant): FinishResult?

    /** 진행 중인 운동을 버린다. 직접 고른 루틴은 그대로 둔다. */
    suspend fun discardWorkout(workoutId: Long)

    /**
     * 손대지 않은 진행 중인 운동([io.github.zzunsik.nextset.domain.rule.isUntouched])일 때만 버리고, 버렸는지 돌려준다.
     * 확인과 버리기를 한 트랜잭션에서 해서 그 사이에 넣은 내용을 지우지 않는다(#236). 운동이 없거나 끝났으면 아무것도 하지 않는다.
     */
    suspend fun discardWorkoutIfUntouched(workoutId: Long): Boolean

    /** 지난 기록을 지운다(HIST-05). */
    suspend fun deleteWorkout(workoutId: Long)

    /**
     * 아무것도 넣지 않은 지난 기록([io.github.zzunsik.nextset.domain.rule.isBlankRecord])일 때만 지우고, 지웠는지 돌려준다.
     * 위와 같이 확인과 지우기를 한 트랜잭션에서 한다(#236).
     */
    suspend fun deleteRecordIfBlank(workoutId: Long): Boolean

    /**
     * 직전 기록(LOG-03). [before]보다 먼저 시작해 끝난 운동 가운데 [exerciseId]를 [recordType]으로 적고
     * 완료한 세트가 있는 가장 늦은 것에서, 완료한 세트를 순번 순서로 돌려준다. 없으면 빈 목록이다.
     */
    suspend fun getPreviousSets(exerciseId: String, recordType: RecordType, before: Instant): List<SetValue>

    /** 직전 기록에서 순번 [position](0부터)의 세트. 없으면 null이다. */
    suspend fun getPreviousSet(exerciseId: String, recordType: RecordType, before: Instant, position: Int): SetValue?

    /** 종목의 지금 기록 방식으로 적은 세트 가운데 최고 기록(HIST-04). 없으면 null이다. */
    fun observePersonalRecord(exerciseId: String): Flow<PersonalRecord?>
}
