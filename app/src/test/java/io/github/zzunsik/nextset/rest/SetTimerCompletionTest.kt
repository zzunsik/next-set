package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.PLANK
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.seconds
import io.github.zzunsik.nextset.domain.rest.RestTimer
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 세트 타이머가 0이 되면 세트를 완료하고 휴식을 시작한다(LOG-18, REST-01). 메모리 데이터베이스와 진짜 저장소로 돌린다. */
@RunWith(RobolectricTestRunner::class)
class SetTimerCompletionTest {
    private lateinit var db: TestDb
    private val rest = RecordingRestTimer()

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() = db.close()

    private fun workout(vararg exercises: String): Long = runBlocking {
        val routineId = db.routines.addRoutine("타이머 루틴").also { id -> exercises.forEach { db.routines.addRoutineExercise(id, it, 1) } }
        db.workouts.startFromRoutine(routineId, at(60))
    }

    private fun firstSet(workoutId: Long): Long = runBlocking {
        val set = db.workouts.observeWorkout(workoutId).first()!!.exercises[0].sets[0]
        db.workouts.updateSet(set.id, seconds(60))
        set.id
    }

    private fun complete(workoutId: Long, setId: Long) = runBlocking {
        SetTimerCompletion(db.workouts, db.settings, rest) { at(70) }(SetTimerState(workoutId, setId, 60_000, 60_000, 10, finished = true))
    }

    @Test
    fun completesTheSetAndStartsTheRestWhenOtherSetsRemain() {
        runBlocking { db.settings.setDefaultRestSeconds(90) }
        val workoutId = workout(PLANK, PULL_UP)
        val setId = firstSet(workoutId)

        val result = complete(workoutId, setId)

        assertNotNull(result)
        val saved = runBlocking { db.workouts.observeWorkout(workoutId).first()!! }
        assertNotNull(saved.exercises[0].sets[0].completedAt)
        assertEquals(listOf("start:$setId:90"), rest.log)
    }

    @Test
    fun endsTheRestWhenItWasTheLastSet() {
        val workoutId = workout(PLANK)
        val setId = firstSet(workoutId)

        complete(workoutId, setId)

        assertEquals(listOf("cancel"), rest.log)
    }

    @Test
    fun doesNothingForAnAlreadyCompletedSet() {
        val workoutId = workout(PLANK, PULL_UP)
        val setId = firstSet(workoutId)
        runBlocking { db.workouts.completeSet(setId, at(65)) }

        assertNull(complete(workoutId, setId))
        assertTrue(rest.log.isEmpty())
    }

    private class RecordingRestTimer : RestTimer {
        val log = mutableListOf<String>()
        override val state: StateFlow<RestTimerState?> = MutableStateFlow(null)
        override fun now() = 0L
        override fun start(workoutId: Long, setId: Long, seconds: Int) { log += "start:$setId:$seconds" }
        override fun adjust(deltaSeconds: Int) = Unit
        override fun skip() = Unit
        override fun stopForSet(setId: Long) = Unit
        override fun cancel() { log += "cancel" }
        override fun setNextSet(text: String?) = Unit
        override fun onNotificationsAllowed() = Unit
    }
}
