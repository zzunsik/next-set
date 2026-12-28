package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PLANK
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.finishedWorkout
import io.github.zzunsik.nextset.data.repository.reps
import io.github.zzunsik.nextset.data.repository.seconds
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.rest.NextSetAction
import io.github.zzunsik.nextset.domain.rest.RestTimer
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import io.github.zzunsik.nextset.domain.rest.SetCompleter
import io.github.zzunsik.nextset.domain.rest.SetTimer
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.domain.rest.notificationNextSet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 알림의 '세트 완료'와 '타이머 시작'(LOG-22), 그리고 세트 타이머와 같이 쓰는 완료 로직([SetCompleter]).
 * 메모리 데이터베이스와 진짜 저장소로 돌린다. 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationSetCompletionTest {
    private lateinit var db: TestDb
    private val rest = RecordingRestTimer()
    private val setTimer = RecordingSetTimer()

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() = db.close()

    private val actions get() = NotificationSetActions(db.workouts, db.settings, rest, setTimer, SetCompleter(db.workouts, db.settings, rest) { at(70) }, clock = { at(70) })

    /** 종목마다 [setCount]세트인 운동을 시작한다. */
    private fun workout(vararg exercises: String, setCount: Int = 1): Long = runBlocking {
        val routineId = db.routines.addRoutine("알림 루틴").also { id -> exercises.forEach { db.routines.addRoutineExercise(id, it, setCount) } }
        db.workouts.startFromRoutine(routineId, at(60))
    }

    private fun saved(workoutId: Long): Workout = runBlocking { db.workouts.observeWorkout(workoutId).first()!! }

    private fun setIds(workoutId: Long, exercise: Int = 0): List<Long> = saved(workoutId).exercises[exercise].sets.sortedBy { it.position }.map { it.id }

    private fun fill(setId: Long, value: SetValue) = runBlocking { db.workouts.updateSet(setId, value) }

    // ---- 세트 완료 ----

    @Test
    fun completingTheNextSetStartsItsRestAndMovesTheNextSetOn() {
        runBlocking { db.settings.setDefaultRestSeconds(90) }
        val workoutId = workout(BENCH, setCount = 3)
        val (first, second) = setIds(workoutId)
        fill(first, wr(60_000, 10))

        assertTrue(runBlocking { actions.completeSet(workoutId, first) })

        assertNotNull(saved(workoutId).exercises[0].sets.first { it.id == first }.completedAt)
        assertEquals(listOf("start:$first:90"), rest.log)
        assertEquals("알림이 다음 세트로 바뀐다", second, saved(workoutId).notificationNextSet()?.setId)
    }

    @Test
    fun completingTheLastSetEndsTheRestInsteadOfStartingOne() {
        val workoutId = workout(BENCH)
        val only = setIds(workoutId).single()
        fill(only, wr(60_000, 10))

        assertTrue(runBlocking { actions.completeSet(workoutId, only) })

        assertEquals(listOf("cancel"), rest.log)
        assertNull("남은 세트가 없으면 버튼을 내지 않는다", saved(workoutId).notificationNextSet())
    }

    @Test
    fun completionReportsANewPersonalRecord() {
        runBlocking { db.finishedWorkout(at(0), mapOf(BENCH to listOf(wr(60_000, 10)))) }
        val workoutId = workout(BENCH, setCount = 2)
        val (first, second) = setIds(workoutId)
        fill(first, wr(60_000, 10))
        fill(second, wr(62_500, 10))
        val completer = SetCompleter(db.workouts, db.settings, rest) { at(70) }

        val same = runBlocking { completer.complete(workoutId, first, requireFilled = true) }
        val heavier = runBlocking { completer.complete(workoutId, second, requireFilled = true) }

        assertFalse("직전 최고 기록과 같으면 새 기록이 아니다", same!!.isNewRecord)
        assertTrue(same.restStarted)
        assertTrue("최고 기록을 넘으면 새 기록이다", heavier!!.isNewRecord)
        assertFalse("마지막 세트라 휴식을 시작하지 않는다", heavier.restStarted)
    }

    @Test
    fun doesNothingWhenTheWorkoutIsGoneOrFinished() {
        val workoutId = workout(BENCH, setCount = 2)
        val (first, second) = setIds(workoutId)
        fill(first, wr(60_000, 10))
        fill(second, wr(60_000, 10))

        assertFalse("없는 운동", runBlocking { actions.completeSet(workoutId + 100, first) })

        runBlocking {
            db.workouts.completeSet(first, at(65))
            db.workouts.finishWorkout(workoutId, at(66))
        }
        assertFalse("끝난 운동", runBlocking { actions.completeSet(workoutId, second) })
        assertNull(saved(workoutId).notificationNextSet())

        val discarded = workout(PULL_UP)
        val discardedSet = setIds(discarded).single()
        fill(discardedSet, reps(12))
        runBlocking { db.workouts.discardWorkout(discarded) }
        assertFalse("버린 운동", runBlocking { actions.completeSet(discarded, discardedSet) })
        assertTrue(rest.log.isEmpty())
    }

    @Test
    fun doesNotCompleteAnAlreadyCompletedOrEmptySet() {
        val workoutId = workout(BENCH, setCount = 2)
        val (first, second) = setIds(workoutId)
        fill(first, wr(60_000, 10))
        fill(second, SetValue(weight = null, reps = 10))
        runBlocking { db.workouts.completeSet(first, at(65)) }

        assertFalse("이미 완료한 세트", runBlocking { actions.completeSet(workoutId, first) })
        assertFalse("값이 빈 세트는 알림에서 완료하지 않는다", runBlocking { actions.completeSet(workoutId, second) })
        assertNull(saved(workoutId).exercises[0].sets.first { it.id == second }.completedAt)
        assertTrue(rest.log.isEmpty())
    }

    // ---- 알림에 보일 다음 세트 ----

    @Test
    fun nextSetCarriesItsValueAndPosition() {
        val workoutId = workout(BENCH, setCount = 5)
        val ids = setIds(workoutId)
        ids.forEach { fill(it, wr(60_000, 10)) }
        runBlocking { ids.take(2).forEach { db.workouts.completeSet(it, at(65)) } }

        val next = saved(workoutId).notificationNextSet()!!

        assertEquals(ids[2], next.setId)
        assertEquals("테스트 벤치", next.exerciseName)
        assertEquals(RecordType.WEIGHT_REPS, next.recordType)
        assertEquals(3, next.setNumber)
        assertEquals(5, next.setCount)
        assertEquals(wr(60_000, 10), next.value)
        assertEquals(NextSetAction.COMPLETE, next.action)
    }

    @Test
    fun nextSetHasNoButtonWhenItsValueIsEmpty() {
        val workoutId = workout(PULL_UP)
        fill(setIds(workoutId).single(), SetValue.EMPTY)

        val next = saved(workoutId).notificationNextSet()!!

        assertNull(next.action)
        fill(next.setId, reps(12))
        assertEquals(NextSetAction.COMPLETE, saved(workoutId).notificationNextSet()!!.action)
    }

    // ---- 시간 종목 ----

    @Test
    fun durationSetOffersTheTimerInsteadOfCompletion() {
        val workoutId = workout(PLANK)
        val setId = setIds(workoutId).single()
        fill(setId, seconds(0))
        assertNull("시간이 0이면 타이머를 시작할 수 없다", saved(workoutId).notificationNextSet()!!.action)

        fill(setId, seconds(45))
        assertEquals(NextSetAction.START_TIMER, saved(workoutId).notificationNextSet()!!.action)
    }

    @Test
    fun startingTheTimerFromTheNotificationEndsTheRest() {
        runBlocking { db.settings.setSetTimerAlertSeconds(10) }
        val workoutId = workout(BENCH, PLANK)
        val bench = setIds(workoutId).single()
        val plank = setIds(workoutId, exercise = 1).single()
        fill(plank, seconds(45))
        rest.state.value = RestTimerState(workoutId, bench, endsAt = 60_000, totalMillis = 60_000)

        assertTrue(runBlocking { actions.startSetTimer(workoutId, plank) })

        assertEquals(listOf("start:$plank:45:10"), setTimer.log)
        assertEquals("세트 타이머를 먼저 시작하고 휴식과 끝 알림을 정리한다", listOf("cancel"), rest.log)
        assertNull("타이머는 세트를 완료하지 않는다. 0이 되면 세트 타이머가 완료한다", saved(workoutId).exercises[1].sets[0].completedAt)
    }

    /** 알림에서 세트를 완료하거나 타이머를 시작해도 그때부터 운동 시간이 흐른다(#213). */
    @Test
    fun actingFromTheNotificationStartsTheWorkoutClock() {
        val completed = workout(BENCH, setCount = 2)
        fill(setIds(completed).first(), wr(60_000, 10))
        runBlocking { actions.completeSet(completed, setIds(completed).first()) }
        assertEquals(true to at(70), saved(completed).let { it.isStarted to it.startedAt })
        runBlocking { db.workouts.discardWorkout(completed) }

        val timed = workout(PLANK)
        val plank = setIds(timed).single()
        assertFalse("시간이 비어 시작하지 않는다", runBlocking { actions.startSetTimer(timed, plank) })
        assertFalse(saved(timed).isStarted)
        fill(plank, seconds(45))
        assertTrue(runBlocking { actions.startSetTimer(timed, plank) })
        assertEquals(true to at(70), saved(timed).let { it.isStarted to it.startedAt })
    }

    @Test
    fun timerDoesNotStartForOtherSets() {
        val workoutId = workout(BENCH, PLANK, setCount = 1)
        val bench = setIds(workoutId).single()
        val plank = setIds(workoutId, exercise = 1).single()
        fill(bench, wr(60_000, 10))
        fill(plank, seconds(45))

        assertFalse("시간 종목이 아니다", runBlocking { actions.startSetTimer(workoutId, bench) })
        runBlocking { db.workouts.completeSet(plank, at(65)) }
        assertFalse("이미 완료했다", runBlocking { actions.startSetTimer(workoutId, plank) })
        assertFalse("운동이 없다", runBlocking { actions.startSetTimer(workoutId + 100, plank) })
        assertTrue(setTimer.log.isEmpty())
    }

    private class RecordingRestTimer : RestTimer {
        val log = mutableListOf<String>()
        override val state = MutableStateFlow<RestTimerState?>(null)
        override fun now() = 0L
        override fun start(workoutId: Long, setId: Long, seconds: Int) { log += "start:$setId:$seconds" }
        override fun adjust(deltaSeconds: Int) = Unit
        override fun skip() { log += "skip"; state.value = null }
        override fun stopForSet(setId: Long) = Unit
        override fun cancel() { log += "cancel" }
        override fun setNextSet(text: String?) = Unit
        override fun onNotificationsAllowed() = Unit
    }

    private class RecordingSetTimer : SetTimer {
        val log = mutableListOf<String>()
        override val state: StateFlow<SetTimerState?> = MutableStateFlow(null)
        override val finished: Flow<SetTimerFinished> = emptyFlow()
        override fun now() = 0L
        override fun start(workoutId: Long, setId: Long, seconds: Int, alertSeconds: Int) { log += "start:$setId:$seconds:$alertSeconds" }
        override fun stop(): SetTimerState? = null
        override fun stopForSet(setId: Long) = Unit
        override fun cancel() = Unit
    }
}
