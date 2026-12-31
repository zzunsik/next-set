package io.github.zzunsik.nextset.ui.workout

import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import io.github.zzunsik.nextset.ui.navigation.HomeKey
import io.github.zzunsik.nextset.ui.navigation.NavResults
import io.github.zzunsik.nextset.ui.navigation.WorkoutKey
import io.github.zzunsik.nextset.ui.navigation.pickedExercisesKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** [UntouchedRecords]가 운동을 버릴 때 꺼내지 않은 고른 종목을 지키는지(#251). 메모리 데이터베이스와 진짜 저장소로 돌린다. */
@RunWith(RobolectricTestRunner::class)
class UntouchedRecordsPickedTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val results = NavResults()
    private val stack = mutableListOf<NavKey>(HomeKey)
    private var timerWorkoutId: Long? = null
    private val records by lazy { UntouchedRecords(db.workouts) { it == timerWorkoutId } }

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() = db.close()

    private fun picked(workoutId: Long) = pickedExercisesKey(workoutPickerResultName(workoutId))

    private fun startEmpty(): Long = runBlocking { db.workouts.startEmpty(at(0)) }

    private fun workout(id: Long): Workout? = runBlocking { db.workouts.observeWorkout(id).first() }

    private fun exerciseIds(id: Long) = workout(id)?.exercises?.map { it.exercise.id }

    private fun <T> waiting(block: suspend () -> T): T = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { block() } }
    }

    private fun discardFromHome(id: Long) = waiting { records.discardUntouchedWorkout(id, results) { stack } }

    /** 홈이 버리기를 시작한 뒤 [change]가 일어나고, 그다음에 버릴 차례가 온다. */
    private fun discardFromHomeWhile(id: Long, change: () -> Unit) {
        val gate = CompletableDeferred<Unit>()
        records.writes.enqueue { gate.await() }
        runBlocking {
            // 바로 시작해 줄에 세운다. 앞의 저장이 막고 있어 아직 버리지 않는다.
            val discarding = async(start = CoroutineStart.UNDISPATCHED) { records.discardUntouchedWorkout(id, results) { stack } }
            change()
            gate.complete(Unit)
            withContext(Dispatchers.Default) { withTimeout(5_000) { discarding.await() } }
        }
    }

    @Test
    fun untouchedWorkoutIsDiscarded() {
        val id = startEmpty()
        discardFromHome(id)
        assertEquals(null, workout(id))
    }

    @Test
    fun workoutWithPickedExercisesIsKept() {
        val id = startEmpty()
        results.put(picked(id), listOf(BENCH))
        discardFromHome(id)
        assertEquals(id, workout(id)?.id)
    }

    @Test
    fun workoutIsKeptWhenExercisesArePickedJustBeforeTheDiscard() {
        val id = startEmpty()
        discardFromHomeWhile(id) { results.put(picked(id), listOf(BENCH)) }
        assertEquals(id, workout(id)?.id)
    }

    @Test
    fun workoutReopenedJustBeforeTheDiscardIsKept() {
        val id = startEmpty()
        discardFromHomeWhile(id) { stack += WorkoutKey(id) }
        assertEquals(id, workout(id)?.id)
    }

    @Test
    fun workoutWithARunningTimerIsKept() {
        val id = startEmpty()
        timerWorkoutId = id
        discardFromHome(id)
        assertEquals(id, workout(id)?.id)
    }

    /** 고른 종목이 여럿이면 고른 순서대로 들어간다. */
    @Test
    fun pickedExercisesAreSavedInOrderWhenTheScreenIsRemoved() {
        val id = startEmpty()
        results.put(picked(id), listOf(PULL_UP, BENCH))
        records.onRemoved(listOf(WorkoutKey(id)), results) { stack }
        discardFromHome(id)
        assertEquals(listOf(PULL_UP, BENCH), exerciseIds(id))
        assertFalse("저장한 값은 남지 않는다", results.has(picked(id)))
    }

    /** 알림에서 운동을 끝낸 뒤 고른 종목이 남았다. 끝난 기록을 고치지 않는다. */
    @Test
    fun pickedExercisesAreNotAddedToAFinishedWorkout() {
        val id = startEmpty()
        runBlocking {
            db.workouts.addExercise(id, BENCH)
            db.workouts.completeSet(workout(id)!!.exercises.single().sets.single().id, at(5))
            db.workouts.finishWorkout(id, at(10))
        }
        results.put(picked(id), listOf(PULL_UP))
        records.onRemoved(listOf(WorkoutKey(id)), results) { stack }
        waiting { records.writes.awaitWritten() }
        assertEquals(listOf(BENCH), exerciseIds(id))
        assertFalse(results.has(picked(id)))
    }
}
