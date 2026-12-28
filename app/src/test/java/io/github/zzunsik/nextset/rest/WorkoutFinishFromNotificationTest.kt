package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.TestExercises.SQUAT
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.finishedWorkout
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.FinishResult
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.AllSetsDone
import io.github.zzunsik.nextset.domain.rest.FinishBlocker
import io.github.zzunsik.nextset.domain.rest.FinishOutcome
import io.github.zzunsik.nextset.domain.rest.FinishedWorkout
import io.github.zzunsik.nextset.domain.rest.RestTimer
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import io.github.zzunsik.nextset.domain.rest.SetCompleter
import io.github.zzunsik.nextset.domain.rest.SetTimer
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.domain.rest.WorkoutFinisher
import io.github.zzunsik.nextset.domain.rest.finishBlocker
import io.github.zzunsik.nextset.domain.rule.recordSetIdsAgainst
import java.time.Instant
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
 * 운동 끝내기의 공통 로직([WorkoutFinisher])과 알림의 "모든 세트 완료"·'운동 끝내기'·"운동 완료"(#171 E).
 * 메모리 데이터베이스와 진짜 저장소로 돌린다. 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class WorkoutFinishFromNotificationTest {
    private lateinit var db: TestDb
    private val rest = RecordingRestTimer()
    private val setTimer = RecordingSetTimer()
    private val notices = RecordingNotices()

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() = db.close()

    private val finisher get() = WorkoutFinisher(db.workouts, db.routines, clock = { at(112) })

    private val actions
        get() = NotificationSetActions(
            db.workouts, db.settings, rest, setTimer, SetCompleter(db.workouts, db.settings, rest) { at(110) },
            finisher = finisher, notices = notices,
        )

    /** 종목마다 [setCount]세트인 "가슴 루틴"을 [at] 60분에 시작하고 세트마다 값을 채운다. */
    private fun workout(vararg exercises: String, setCount: Int = 1): Long = runBlocking {
        val routineId = db.routines.addRoutine("가슴 루틴").also { id -> exercises.forEach { db.routines.addRoutineExercise(id, it, setCount) } }
        val id = db.workouts.startFromRoutine(routineId, at(60))
        db.workouts.startClock(id, at(60))
        saved(id)!!.exercises.flatMap { it.sets }.forEach { db.workouts.updateSet(it.id, wr(60_000, 10)) }
        id
    }

    private fun saved(workoutId: Long): Workout? = runBlocking { db.workouts.observeWorkout(workoutId).first() }

    private fun setIds(workoutId: Long): List<Long> =
        saved(workoutId)!!.exercises.sortedBy { it.position }.flatMap { e -> e.sets.sortedBy { it.position }.map { it.id } }

    private fun completeAll(workoutId: Long, except: Int = 0) = runBlocking {
        setIds(workoutId).dropLast(except).forEach { db.workouts.completeSet(it, at(100)) }
    }

    // ---- 끝내기 1·2번 물음 ----

    @Test
    fun blockerAsksAboutNoCompletedSetsThenIncompleteSets() {
        val workoutId = workout(BENCH, setCount = 3)
        assertEquals(FinishBlocker.NoCompletedSets, saved(workoutId)!!.finishBlocker())
        completeAll(workoutId, except = 2)
        assertEquals(FinishBlocker.IncompleteSets(2), saved(workoutId)!!.finishBlocker())
        completeAll(workoutId)
        assertNull(saved(workoutId)!!.finishBlocker())
    }

    // ---- 공통 끝내기 ----

    @Test
    fun noWorkoutMeansNothingToFinish() = runBlocking {
        assertNull(finisher.allSetsDone(999))
        assertNull(finisher.finishHere(999))
        assertNull(finisher.routinePlan(999))
        assertEquals(FinishOutcome.Done(null), finisher.finish(999, applyToRoutine = false))
    }

    @Test
    fun unfinishedSetsKeepTheWorkoutGoing() = runBlocking {
        val workoutId = workout(BENCH, setCount = 2)
        completeAll(workoutId, except = 1)

        assertNull("남은 세트가 있으면 모든 세트 완료가 아니다", finisher.allSetsDone(workoutId))
        assertNull("다 못 한 세트는 알림에서 물을 수 없어 끝내지 않는다", finisher.finishHere(workoutId))
        assertTrue(saved(workoutId)!!.isInProgress)
    }

    @Test
    fun routineChangeCannotBeFinishedFromTheNotification() = runBlocking {
        val workoutId = workout(BENCH)
        db.workouts.addExercise(workoutId, SQUAT)
        saved(workoutId)!!.exercises.flatMap { it.sets }.forEach { db.workouts.updateSet(it.id, wr(80_000, 8)) }
        completeAll(workoutId)

        assertNotNull(finisher.routinePlan(workoutId))
        val done = finisher.allSetsDone(workoutId)!!
        assertFalse("루틴 반영은 앱에서 묻는다", done.canFinishHere)
        assertNull(finisher.finishHere(workoutId))
        assertTrue(saved(workoutId)!!.isInProgress)
    }

    @Test
    fun finishingHereEndsTheWorkoutWithSummaryNumbers() = runBlocking {
        db.finishedWorkout(at(0), mapOf(BENCH to listOf(wr(50_000, 10))))
        val workoutId = workout(BENCH, PULL_UP, setCount = 2)
        completeAll(workoutId)

        assertEquals(AllSetsDone(workoutId, "가슴 루틴", minutes = 52, setCount = 4, canFinishHere = true), finisher.allSetsDone(workoutId))
        val finished = finisher.finishHere(workoutId)

        // 최고 기록 수는 요약(HIST-03)과 같은 규칙으로 센다.
        val records = saved(workoutId)!!.recordSetIdsAgainst(db.workouts.observeFinishedWorkouts().first()).size
        assertTrue("지난번보다 무거운 벤치 프레스가 있다", records > 0)
        assertEquals(FinishedWorkout(workoutId, "가슴 루틴", minutes = 52, setCount = 4, recordCount = records), finished)
        assertEquals(at(112), saved(workoutId)!!.finishedAt)
        assertTrue("기록 목록에 보인다", db.workouts.observeHistory().first().any { it.id == workoutId })
    }

    @Test
    fun finishCanApplyTheChangeToTheRoutine() = runBlocking {
        val workoutId = workout(BENCH)
        db.workouts.addExercise(workoutId, SQUAT)
        completeAll(workoutId)
        val routineId = saved(workoutId)!!.routineId!!

        assertEquals(FinishOutcome.Done(FinishResult.FINISHED), finisher.finish(workoutId, applyToRoutine = true))

        assertEquals(listOf(BENCH, SQUAT), db.routines.observeRoutine(routineId).first()!!.exercises.sortedBy { it.position }.map { it.exercise.id })
        assertFalse(saved(workoutId)!!.isInProgress)
    }

    // ---- 알림 ----

    @Test
    fun completingTheLastSetFromTheNotificationPostsAllSetsDone() = runBlocking {
        val workoutId = workout(BENCH, setCount = 2)
        val (first, last) = setIds(workoutId)
        db.workouts.completeSet(first, at(100))

        assertTrue(actions.completeSet(workoutId, last))

        assertEquals(listOf("cancel"), rest.log)
        assertEquals(listOf("allDone:$workoutId:true"), notices.log)
    }

    @Test
    fun completingANonLastSetPostsNothingExtra() = runBlocking {
        val workoutId = workout(BENCH, setCount = 2)
        assertTrue(actions.completeSet(workoutId, setIds(workoutId).first()))
        assertTrue(notices.log.isEmpty())
    }

    @Test
    fun finishActionFinishesAndPostsTheSummaryNotice() = runBlocking {
        val workoutId = workout(BENCH)
        completeAll(workoutId)

        assertTrue(actions.finishWorkout(workoutId))

        assertFalse(saved(workoutId)!!.isInProgress)
        assertEquals(listOf("cancel"), rest.log)
        assertEquals(listOf("cancel"), setTimer.log)
        assertEquals(listOf("finished:$workoutId:1"), notices.log)
    }

    @Test
    fun finishActionRefreshesTheNoticeWhenItCannotFinish() = runBlocking {
        val workoutId = workout(BENCH)
        completeAll(workoutId)
        // 알림을 띄운 뒤 앱에서 종목을 더했다. 이제 남은 세트가 있다.
        db.workouts.addExercise(workoutId, SQUAT)

        assertFalse(actions.finishWorkout(workoutId))

        assertTrue(saved(workoutId)!!.isInProgress)
        assertEquals("끝낼 수 없게 된 알림은 지운다", listOf("cancelDone"), notices.log)
    }

    @Test
    fun setTimerFinishingTheLastSetOffScreenPostsAllSetsDone() = runBlocking {
        val workoutId = workout(BENCH)
        completeAll(workoutId)
        val last = SetTimerFinished(workoutId, setIds(workoutId).last(), "벤치 프레스", isNewRecord = false, restStarted = false)

        actions.onSetTimerCompleted(last, appVisible = true)
        assertTrue("앱이 보이면 화면에서 끝낸다", notices.log.isEmpty())
        actions.onSetTimerCompleted(last.copy(restStarted = true), appVisible = false)
        assertTrue("휴식을 시작했으면 마지막 세트가 아니다", notices.log.isEmpty())

        actions.onSetTimerCompleted(last, appVisible = false)
        assertEquals(listOf("allDone:$workoutId:true"), notices.log)
    }

    @Test
    fun setAddedBetweenTheCheckAndTheFinishKeepsTheWorkoutGoing() = runBlocking {
        val workoutId = workout(BENCH)
        completeAll(workoutId)
        val exerciseId = saved(workoutId)!!.exercises.single().id
        // 확인(allSetsDone)이 끝난 뒤 저장소에 쓰기 직전에 앱에서 세트를 더했다(검증 3번).
        val gap = WriteGap(db.workouts) { db.workouts.addSet(exerciseId) }
        val finisher = WorkoutFinisher(gap, db.routines, clock = { at(112) })

        assertNull("다 못 한 세트가 생겼으면 끝내지 않는다", finisher.finishHere(workoutId))
        assertTrue(saved(workoutId)!!.isInProgress)
        assertEquals("더한 세트가 지워지지 않는다", 2, saved(workoutId)!!.exercises.single().sets.size)
    }

    @Test
    fun finishIfAllDoneChecksInsideTheWrite() = runBlocking {
        val workoutId = workout(BENCH, setCount = 2)
        assertNull("완료한 세트가 없으면 끝내지 않는다(기록을 지우지 않는다)", db.workouts.finishWorkoutIfAllDone(workoutId, at(112)))
        completeAll(workoutId, except = 1)
        assertNull(db.workouts.finishWorkoutIfAllDone(workoutId, at(112)))
        assertTrue(saved(workoutId)!!.isInProgress)
        completeAll(workoutId)
        assertEquals(FinishResult.FINISHED, db.workouts.finishWorkoutIfAllDone(workoutId, at(112)))
        assertNull("끝난 운동은 다시 끝내지 않는다", db.workouts.finishWorkoutIfAllDone(workoutId, at(113)))
        assertNull(db.workouts.finishWorkoutIfAllDone(999, at(113)))
    }

    /** 저장소에 끝내기를 쓰기 직전에 [beforeWrite]를 끼워 넣는다. 확인과 쓰기 사이에 앱이 운동을 바꾼 상황이다. */
    private class WriteGap(
        private val delegate: WorkoutRepository,
        private val beforeWrite: suspend () -> Unit,
    ) : WorkoutRepository by delegate {
        override suspend fun finishWorkout(workoutId: Long, now: Instant): FinishResult {
            beforeWrite()
            return delegate.finishWorkout(workoutId, now)
        }

        override suspend fun finishWorkoutIfAllDone(workoutId: Long, now: Instant): FinishResult? {
            beforeWrite()
            return delegate.finishWorkoutIfAllDone(workoutId, now)
        }
    }

    private class RecordingNotices : WorkoutNotices {
        val log = mutableListOf<String>()
        override fun postAllDone(done: AllSetsDone) { log += "allDone:${done.workoutId}:${done.canFinishHere}" }
        override fun postFinished(finished: FinishedWorkout) { log += "finished:${finished.workoutId}:${finished.setCount}" }
        override fun cancelDone() { log += "cancelDone" }
    }

    private class RecordingRestTimer : RestTimer {
        val log = mutableListOf<String>()
        override val state = MutableStateFlow<RestTimerState?>(null)
        override fun now() = 0L
        override fun start(workoutId: Long, setId: Long, seconds: Int) { log += "start:$setId:$seconds" }
        override fun adjust(deltaSeconds: Int) = Unit
        override fun skip() { log += "skip" }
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
        override fun start(workoutId: Long, setId: Long, seconds: Int, alertSeconds: Int) = Unit
        override fun stop(): SetTimerState? = null
        override fun stopForSet(setId: Long) { log += "stopForSet:$setId" }
        override fun cancel() { log += "cancel" }
    }
}
