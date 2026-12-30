package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.data.backup.backup
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutEffects
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.domain.rest.WorkoutPause
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 끝내기를 잊은 운동 알리기(REST-10, #255). 메모리 데이터베이스와 진짜 저장소로 돌리고 알람과 알림은 기록만 한다.
 * 시각은 주입한 시계로 본다. 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class ForgottenWorkoutReminderTest {
    private lateinit var db: TestDb
    private val effects = RecordingEffects()
    private val setTimer = MutableStateFlow<SetTimerState?>(null)
    private val scope = CoroutineScope(Dispatchers.Default)

    @Volatile
    private var now: Instant = at(0)

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        db.close()
    }

    /** 부를 때마다 새 프로세스와 같다. 남긴 것은 기기에 저장한 값뿐이다. */
    private fun reminder() =
        ForgottenWorkoutReminder(db.workouts, ForgottenWorkoutStore(RuntimeEnvironment.getApplication()), effects, setTimer, clock = { now })

    private fun watching() = reminder().also { scope.launch { it.watch() } }

    private fun <T> db(block: suspend TestDb.() -> T): T = runBlocking { db.block() }

    /** 벤치 세 세트를 0분에 시작한다. */
    private fun start(): Long = db {
        val id = workouts.startEmpty(at(0))
        workouts.addExercise(id, BENCH, setCount = 3)
        workouts.startClock(id, at(0))
        workouts.observeWorkout(id).first()!!.exercises.single().sets.forEach { workouts.updateSet(it.id, wr(60_000, 10)) }
        id
    }

    private fun setIds(id: Long) = db { workouts.observeWorkout(id).first()!!.exercises.single().sets.map { it.id } }

    private fun complete(setId: Long, minute: Long) {
        now = at(minute)
        db { workouts.completeSet(setId, now) }
    }

    private fun await(message: String, condition: () -> Boolean) = runBlocking {
        try {
            withTimeout(5_000) { while (!condition()) delay(5) }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("$message: $effects", e)
        }
    }

    private fun awaitScheduled(minutes: Long) =
        await("${minutes}분 뒤로 예약한다") { effects.scheduled == Duration.ofMinutes(minutes) }

    @Test
    fun twentyMinutesAfterTheLastSetItRemindsOnce() {
        val id = start()
        val reminder = watching()
        complete(setIds(id).first(), 10)
        awaitScheduled(20)

        now = at(30)
        runBlocking { repeat(3) { reminder.onAlarm() } }

        assertEquals(listOf(id), effects.posted)
        assertTrue("운동은 그대로 진행 중이다", db { workouts.observeWorkout(id).first()!! }.isInProgress)
    }

    @Test
    fun theSamePauseIsNotRemindedAgainAfterARestart() {
        val id = start()
        complete(setIds(id).first(), 10)
        now = at(30)
        runBlocking { reminder().onAlarm() }
        now = at(300)

        runBlocking { reminder().onAlarm() }

        assertEquals(listOf(id), effects.posted)
    }

    @Test
    fun completingTheNextSetStartsANewPause() {
        val id = start()
        val reminder = watching()
        complete(setIds(id)[0], 10)
        awaitScheduled(20)
        now = at(30)
        runBlocking { reminder.onAlarm() }
        val canceled = effects.canceledReminders

        complete(setIds(id)[1], 40)

        await("앞 알림을 지운다") { effects.canceledReminders > canceled }
        awaitScheduled(20)
        now = at(59)
        runBlocking { reminder.onAlarm() }
        assertEquals("20분이 안 됐으면 알리지 않는다", 1, effects.posted.size)
        assertEquals("남은 만큼 다시 기다린다", Duration.ofMinutes(1), effects.scheduled)
        now = at(60)
        runBlocking { reminder.onAlarm() }
        assertEquals(listOf(id, id), effects.posted)
    }

    @Test
    fun uncompletingFallsBackToTheRemainingSets() {
        val id = start()
        watching()
        complete(setIds(id)[0], 10)
        complete(setIds(id)[1], 15)
        awaitScheduled(20)

        db { workouts.uncompleteSet(setIds(id)[1]) }
        awaitScheduled(15)

        db { workouts.uncompleteSet(setIds(id)[0]) }
        await("완료한 세트가 없으면 예약이 없다") { effects.scheduled == null }
    }

    @Test
    fun aWorkoutWithoutCompletedSetsIsNeverReminded() {
        start()
        now = at(300)
        runBlocking { reminder().onAlarm() }
        assertTrue(effects.posted.isEmpty())
    }

    private fun endingClearsEverything(end: suspend TestDb.(Long) -> Unit) {
        val id = start()
        val reminder = watching()
        complete(setIds(id).first(), 10)
        awaitScheduled(20)
        val canceled = effects.canceledReminders

        db { end(id) }

        await("예약을 없앤다") { effects.scheduled == null }
        await("알림을 지운다") { effects.canceledReminders > canceled }
        now = at(30)
        runBlocking { reminder.onAlarm() }
        assertTrue("늦게 온 알람은 알리지 않는다", effects.posted.isEmpty())
    }

    @Test
    fun finishingClearsTheAlarmAndTheNotice() = endingClearsEverything { workouts.finishWorkout(it, at(15)) }

    @Test
    fun discardingClearsTheAlarmAndTheNotice() = endingClearsEverything { workouts.discardWorkout(it) }

    @Test
    fun importingABackupClearsTheAlarmAndTheNotice() {
        val empty = db { backup().exportText(at(0)) }
        endingClearsEverything { backup().replaceAll(backup().check(empty)) }
    }

    @Test
    fun keepGoingIsRememberedAfterARestartUntilTheNextSet() {
        val id = start()
        complete(setIds(id)[0], 10)
        now = at(30)
        val workout = db { workouts.observeWorkout(id).first()!! }
        assertTrue(reminder().shouldAsk(workout))
        reminder().onContinue(WorkoutPause(id, at(10)))

        now = at(200)
        assertFalse(reminder().shouldAsk(workout))
        runBlocking { reminder().onAlarm() }
        assertTrue(effects.posted.isEmpty())

        complete(setIds(id)[1], 210)
        now = at(230)
        assertTrue(reminder().shouldAsk(db { workouts.observeWorkout(id).first()!! }))
        runBlocking { reminder().onAlarm() }
        assertEquals(listOf(id), effects.posted)
    }

    @Test
    fun aRunningSetTimerCountsAsProgress() {
        val id = start()
        val reminder = watching()
        complete(setIds(id)[0], 10)
        awaitScheduled(20)

        setTimer.value = SetTimerState(id, setIds(id)[1], endsAt = 0, totalMillis = 60_000, alertSeconds = null)
        await("도는 동안 예약이 없다") { effects.scheduled == null }
        now = at(30)
        runBlocking { reminder.onAlarm() }
        assertTrue(effects.posted.isEmpty())
        assertFalse(reminder.shouldAsk(db { workouts.observeWorkout(id).first()!! }))

        setTimer.value = null
        await("멈추면 다시 예약한다") { effects.scheduled != null }
        runBlocking { reminder.onAlarm() }
        assertEquals(listOf(id), effects.posted)
    }

    @Test
    fun theWorkoutScreenAsksInsteadOfTheNotice() {
        val id = start()
        complete(setIds(id)[0], 10)
        now = at(30)
        val reminder = reminder()
        reminder.onWorkoutShown(id)

        runBlocking { reminder.onAlarm() }

        assertTrue(effects.posted.isEmpty())
    }

    @Test
    fun openingTheAppLateDoesNotPostANewNotice() {
        val id = start()
        complete(setIds(id)[0], 10)
        now = at(200)
        val reminder = reminder()
        runBlocking {
            reminder.onAppVisible()
            reminder.onAlarm()
        }
        assertTrue(effects.posted.isEmpty())
        assertTrue("화면에서는 묻는다", reminder.shouldAsk(db { workouts.observeWorkout(id).first()!! }))
    }

    private fun stored(id: Long) = db { workouts.observeWorkout(id).first()!! }

    /** 180분에 이미 지난 멈춤을 [watch]가 본 뒤다. 앱은 가려져 있다. */
    private fun overdue(): Pair<Long, ForgottenWorkoutReminder> {
        val id = start()
        complete(setIds(id)[0], 10)
        now = at(180)
        val reminder = watching()
        await("앱 밖이면 곧 알린다") { effects.scheduled == Duration.ofSeconds(5) }
        return id to reminder
    }

    @Test
    fun leavingWithoutSeeingItSchedulesTheNoticeAgain() {
        val (id, reminder) = overdue()

        reminder.onAppVisible()
        assertEquals("앱을 보는 동안에는 띄우지 않는다", null, effects.scheduled)

        reminder.onAppHidden()
        assertEquals(Duration.ofSeconds(5), effects.scheduled)
        runBlocking { repeat(2) { reminder.onAlarm() } }
        assertEquals(listOf(id), effects.posted)

        reminder.onAppVisible()
        reminder.onAppHidden()
        assertEquals("한 번 알렸으면 다시 예약하지 않는다", null, effects.scheduled)
    }

    @Test
    fun aPauseThatBecomesOverdueInTheAppIsNotedOnlyWhenSeen() {
        val id = start()
        val reminder = watching()
        reminder.onAppVisible()
        complete(setIds(id)[0], 10)
        complete(setIds(id)[1], 40)
        awaitScheduled(20)

        // 완료를 풀어 남은 세트의 완료 시각이 20분보다 앞이 됐다.
        db { workouts.uncompleteSet(setIds(id)[1]) }
        await("앱을 보는 동안에는 띄우지 않는다") { effects.scheduled == null }
        reminder.onAppHidden()

        assertEquals("보지 못하고 나가면 알린다", Duration.ofSeconds(5), effects.scheduled)
    }

    @Test
    fun seeingTheIdleTimeOnHomeIsEnough() {
        val (id, reminder) = overdue()
        reminder.onAppVisible()

        reminder.onIdleShown(WorkoutPause(id, at(10)))
        reminder.onAppHidden()

        assertEquals(null, effects.scheduled)
        runBlocking { reminder.onAlarm() }
        assertTrue(effects.posted.isEmpty())
    }

    @Test
    fun homeBeforeTwentyMinutesDoesNotCountAsReminded() {
        val id = start()
        val reminder = watching()
        complete(setIds(id)[0], 10)
        awaitScheduled(20)
        reminder.onAppVisible()
        reminder.onIdleShown(WorkoutPause(id, at(10)))

        now = at(30)
        runBlocking { reminder.onAlarm() }

        assertEquals("앱의 다른 화면을 보는 중에 20분이 되면 알린다", listOf(id), effects.posted)
    }

    @Test
    fun aWorkoutScreenThatNeverAskedDoesNotCountAsReminded() {
        val (id, reminder) = overdue()
        reminder.onAppVisible()
        // 메모를 적는 중이라 아직 묻지 못했다.
        reminder.onWorkoutShown(id)
        runBlocking { reminder.onAlarm() }
        assertTrue(effects.posted.isEmpty())

        reminder.onWorkoutHidden(id)
        reminder.onAppHidden()
        runBlocking { reminder.onAlarm() }

        assertEquals(listOf(id), effects.posted)
    }

    @Test
    fun hidingTheAppIsNotOverwrittenByALateRead() {
        val id = start()
        complete(setIds(id)[0], 10)
        now = at(180)
        val gate = CompletableDeferred<Unit>()
        val slow = object : WorkoutRepository by db.workouts {
            override fun observeInProgressWorkout(): Flow<Workout?> = flow {
                gate.await()
                emitAll(db.workouts.observeInProgressWorkout())
            }
        }
        val reminder = ForgottenWorkoutReminder(slow, ForgottenWorkoutStore(RuntimeEnvironment.getApplication()), effects, setTimer, clock = { now })
        scope.launch { reminder.watch() }

        // 저장소를 다 읽기 전에 앱을 열었다가 나갔다.
        reminder.onAppVisible()
        reminder.onAppHidden()
        gate.complete(Unit)

        await("가려진 앱으로 보고 예약한다") { effects.scheduled == Duration.ofSeconds(5) }
    }

    @Test
    fun anOldQuestionDoesNotCancelTheAlarmOfTheNextPause() {
        val id = start()
        val reminder = watching()
        complete(setIds(id)[0], 10)
        awaitScheduled(20)
        val before = effects.schedules
        complete(setIds(id)[1], 40)
        await("다음 멈춤을 예약한다") { effects.schedules > before }

        // 늦게 따라온 화면이 앞의 멈춤을 보였다.
        reminder.onIdleShown(WorkoutPause(id, at(10)))

        assertEquals(Duration.ofMinutes(20), effects.scheduled)
    }

    @Test
    fun askingAndKeepGoingClearThePostedNotice() {
        val id = start()
        complete(setIds(id)[0], 10)
        now = at(30)
        val reminder = reminder()
        runBlocking { reminder.onAlarm() }
        assertEquals(0, effects.canceledReminders)

        reminder.onAsked(WorkoutPause(id, at(10)))
        assertEquals("화면이 물으면 지운다", 1, effects.canceledReminders)
        reminder.onContinue(WorkoutPause(id, at(10)))
        assertEquals("계속 운동을 골라도 지운다", 2, effects.canceledReminders)
    }

    @Test
    fun theNoticeIsWithdrawnWhenTheWorkoutFinishesWhilePosting() {
        val id = start()
        complete(setIds(id)[0], 10)
        now = at(30)
        effects.whilePosting = { runBlocking { db.workouts.finishWorkout(id, now) } }

        runBlocking { reminder().onAlarm() }

        assertEquals(listOf(id), effects.posted)
        assertEquals("띄우는 사이 끝난 운동의 알림은 도로 지운다", 1, effects.canceledReminders)
        assertFalse(stored(id).isInProgress)
    }

    private class RecordingEffects : ForgottenWorkoutEffects {
        val posted = CopyOnWriteArrayList<Long>()

        @Volatile
        var scheduled: Duration? = null

        @Volatile
        var canceledReminders = 0

        /** 예약한 횟수. */
        @Volatile
        var schedules = 0

        override fun schedule(delay: Duration) {
            scheduled = delay
            schedules++
        }

        override fun cancelAlarm() { scheduled = null }
        var whilePosting: () -> Unit = {}

        override fun postReminder(workoutId: Long) {
            posted += workoutId
            whilePosting()
        }
        override fun cancelReminder() { canceledReminders++ }
        override fun toString() = "scheduled=$scheduled posted=$posted canceled=$canceledReminders"
    }
}
