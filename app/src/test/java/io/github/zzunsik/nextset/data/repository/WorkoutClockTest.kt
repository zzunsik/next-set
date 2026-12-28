package io.github.zzunsik.nextset.data.repository

import io.github.zzunsik.nextset.data.db.NextSetDatabase
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.rule.isUntouched
import io.github.zzunsik.nextset.domain.rule.stats
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 운동 시간은 운동을 열 때가 아니라 시작할 때부터 흐른다(#213). 이름과 값은 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
class WorkoutClockTest {
    private lateinit var db: TestDb

    @Before
    fun setUp() = runTest { db = TestDb().seed() }

    @After
    fun tearDown() = db.close()

    private suspend fun TestDb.read(id: Long): Workout = workouts.observeWorkout(id).first()!!

    private suspend fun TestDb.openRoutine(minute: Long): Long {
        val routineId = routines.addRoutine("지어낸 루틴")
        routines.addRoutineExercise(routineId, BENCH, 2, Target(weight = Weight.kg(50), repsMin = 10))
        return workouts.startFromRoutine(routineId, at(minute))
    }

    @Test
    fun openingARoutineOrAnEmptyWorkoutDoesNotStartTheClock() = runTest {
        val fromRoutine = db.openRoutine(0)
        assertFalse(db.read(fromRoutine).isStarted)
        db.workouts.discardWorkout(fromRoutine)
        assertFalse(db.read(db.workouts.startEmpty(at(1))).isStarted)
    }

    @Test
    fun startingTheClockUsesThatMomentAndOnlyTheFirstOneCounts() = runTest {
        val id = db.openRoutine(0)
        db.workouts.startClock(id, at(5))
        db.workouts.startClock(id, at(9))
        val workout = db.read(id)
        assertTrue(workout.isStarted)
        assertEquals(at(5), workout.startedAt)
        assertFalse("시간이 흐르는 운동은 손댄 운동이다", workout.isUntouched())
    }

    @Test
    fun completingTheFirstSetStartsTheClockAndLaterSetsDoNotMoveIt() = runTest {
        val id = db.openRoutine(0)
        val (first, second) = db.read(id).exercises.single().sets
        db.workouts.completeSet(first.id, at(5))
        db.workouts.completeSet(second.id, at(8))
        assertTrue(db.read(id).isStarted)
        assertEquals(at(5), db.read(id).startedAt)
        // 완료를 모두 풀어도 시작 전으로 돌아가지 않는다.
        db.workouts.uncompleteSet(first.id)
        db.workouts.uncompleteSet(second.id)
        assertTrue(db.read(id).isStarted)
        assertEquals(at(5), db.read(id).startedAt)
    }

    @Test
    fun editingValuesDoesNotStartTheClock() = runTest {
        val id = db.openRoutine(0)
        db.workouts.updateSet(db.read(id).exercises.single().sets[0].id, wr(55_000, 8))
        db.workouts.addSet(db.read(id).exercises.single().id)
        db.workouts.updateWorkoutNote(id, "지어낸 메모")
        assertFalse(db.read(id).isStarted)
        assertFalse("고친 운동은 시작 전이어도 남는다", db.read(id).isUntouched())
    }

    /** 화면을 열고 5분 뒤 시작해 30분 운동했다. */
    @Test
    fun workoutLengthCountsFromTheStartNotFromOpening() = runTest {
        val id = db.openRoutine(0)
        db.workouts.startClock(id, at(5))
        db.workouts.completeSet(db.read(id).exercises.single().sets[0].id, at(10))
        db.workouts.finishWorkout(id, at(35))
        assertEquals(30L, db.read(id).stats().minutes)
        assertEquals(at(5), db.workouts.observeHistory().first().single().startedAt)
    }

    @Test
    fun finishedWorkoutsKeepTheirTimes() = runTest {
        val id = db.finishedWorkout(at(0), mapOf(BENCH to listOf(wr(60_000, 10))))
        db.workouts.startClock(id, at(500))
        db.workouts.completeSet(db.workouts.addSet(db.read(id).exercises.single().id), at(600))
        assertEquals(at(0), db.read(id).startedAt)
        assertEquals(at(60), db.read(id).finishedAt)
    }

    /** 운동을 연 뒤 시작하기 전 사이의 시각으로 적어 넣은 지난 운동도 이 운동보다 앞선 기록이다. */
    @Test
    fun recordsAreComparedWithTheStartNotWithOpening() = runTest {
        val id = db.openRoutine(100)
        db.finishedWorkout(at(110), mapOf(BENCH to listOf(wr(60_000, 10))))
        val (first, second) = db.read(id).exercises.single().sets
        db.workouts.updateSet(first.id, wr(60_000, 10))
        db.workouts.updateSet(second.id, wr(62_500, 10))
        assertFalse("같은 값은 새 기록이 아니다", db.workouts.completeSet(first.id, at(200)).isNewRecord)
        assertTrue("앞선 기록을 넘었다", db.workouts.completeSet(second.id, at(201)).isNewRecord)
    }

    /** 앱이 꺼졌다 켜져도 시작 전과 시작 뒤가 그대로다(LOG-13). */
    @Test
    fun theClockStateSurvivesReopeningTheDatabase() = runTest {
        val context = RuntimeEnvironment.getApplication()
        suspend fun <T> withFile(block: suspend TestDb.() -> T): T = TestDb(NextSetDatabase.build(context)).use { it.block() }
        val id = withFile { seed().openRoutine(0) }
        withFile {
            assertFalse(read(id).isStarted)
            workouts.startClock(id, at(7))
        }
        withFile {
            assertTrue(read(id).isStarted)
            assertEquals(at(7), read(id).startedAt)
        }
    }
}
