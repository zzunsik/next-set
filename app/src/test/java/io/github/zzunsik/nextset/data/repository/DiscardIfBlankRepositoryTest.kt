package io.github.zzunsik.nextset.data.repository

import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.model.Workout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 저장소가 손대지 않은 운동과 빈 기록만 버린다(#236). 하나라도 넣은 것이 있으면 남긴다. 이름과 값은 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
class DiscardIfBlankRepositoryTest {
    private lateinit var db: TestDb
    private var filled = 0L
    private var withoutValues = 0L

    @Before
    fun setUp() = runTest {
        db = TestDb().seed()
        filled = db.routines.addRoutine("지어낸 루틴")
        db.routines.addRoutineExercise(filled, BENCH, 2, Target(weight = Weight.kg(50), repsMin = 10))
        withoutValues = db.routines.addRoutine("값 없는 루틴")
        db.routines.addRoutineExercise(withoutValues, PULL_UP, 1)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun read(id: Long): Workout? = db.workouts.observeWorkout(id).first()

    /** 만든 뒤 [edit]을 하고 버리기를 부른다. 돌려준 값과 실제로 남았는지가 맞는지도 본다. */
    private suspend fun discarded(id: Long, discard: suspend (Long) -> Boolean, edit: suspend (Workout) -> Unit): Boolean {
        edit(read(id)!!)
        val before = read(id)
        val result = discard(id)
        assertEquals("버리지 않았으면 그대로다", if (result) null else before, read(id))
        if (!result) db.workouts.deleteWorkout(id)
        return result
    }

    private suspend fun recordDiscarded(routineId: Long? = null, edit: suspend (Workout) -> Unit = {}) =
        discarded(db.workouts.addPastWorkout(at(0), at(60), routineId), db.workouts::deleteRecordIfBlank, edit)

    private suspend fun workoutDiscarded(routineId: Long = filled, edit: suspend (Workout) -> Unit = {}) =
        discarded(db.workouts.startFromRoutine(routineId, at(0)), db.workouts::discardWorkoutIfUntouched, edit)

    @Test
    fun blankRecordsAreDeleted() = runTest {
        assertEquals(true, recordDiscarded())
        assertEquals("루틴에서 만들었지만 채운 값이 없다", true, recordDiscarded(withoutValues))
        assertEquals("같은 시각을 다시 쓴 것은 고친 것이 아니다", true, recordDiscarded { db.workouts.updateWorkoutTimes(it.id, at(0), at(60)) })
    }

    @Test
    fun recordsWithAnyInputAreKept() = runTest {
        assertEquals("메모", false, recordDiscarded { db.workouts.updateWorkoutNote(it.id, "지어낸 메모") })
        assertEquals("날짜", false, recordDiscarded { db.workouts.updateWorkoutTimes(it.id, at(-1440), at(-1380)) })
        assertEquals("운동 시간", false, recordDiscarded { db.workouts.updateWorkoutTimes(it.id, at(0), at(61)) })
        assertEquals("종목", false, recordDiscarded { db.workouts.addExercise(it.id, BENCH, setCount = 0) })
        assertEquals("완료하지 않은 세트의 값", false, recordDiscarded(filled) { db.workouts.updateSet(it.exercises[0].sets[0].id, wr(55_000, 10)) })
        assertEquals("완료한 세트", false, recordDiscarded(filled) { db.workouts.completeSet(it.exercises[0].sets[0].id, at(60)) })
        assertEquals("종목 메모", false, recordDiscarded(withoutValues) { db.workouts.updateExerciseNote(it.exercises[0].id, "지어낸 메모") })
    }

    @Test
    fun onlyUntouchedWorkoutsAreDiscarded() = runTest {
        assertEquals("미리 채운 값 그대로다", true, workoutDiscarded())
        assertEquals("운동 시작", false, workoutDiscarded { db.workouts.startClock(it.id, at(1)) })
        assertEquals("세트 값", false, workoutDiscarded { db.workouts.updateSet(it.exercises[0].sets[0].id, wr(55_000, 10)) })
        assertEquals("메모", false, workoutDiscarded { db.workouts.updateWorkoutNote(it.id, "지어낸 메모") })
    }

    /** 진행 중인 운동과 끝난 기록을 서로 바꿔 부르거나 없는 운동을 불러도 지우지 않는다. */
    @Test
    fun theOtherKindIsNeverDeleted() = runTest {
        val record = db.workouts.addPastWorkout(at(0), at(60))
        val workout = db.workouts.startEmpty(at(120))
        assertEquals(false, db.workouts.discardWorkoutIfUntouched(record))
        assertEquals(false, db.workouts.deleteRecordIfBlank(workout))
        assertEquals(false, db.workouts.deleteRecordIfBlank(999))
        assertEquals(listOf(record, workout), listOf(read(record)?.id, read(workout)?.id))
    }
}
