package io.github.zzunsik.nextset.ui.workout

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.SQUAT
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutEffects
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.domain.rest.WorkoutFinisher
import io.github.zzunsik.nextset.domain.rest.WorkoutPause
import io.github.zzunsik.nextset.domain.rule.stats
import io.github.zzunsik.nextset.rest.ForgottenWorkoutStore
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 끝내기를 잊은 운동의 운동 시간 고르기(LOG-23, #255). 0분에 시작해 50분에 마지막 세트를 완료하고 180분에 돌아온다.
 * 메모리 데이터베이스와 진짜 저장소로 돌린다. 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class FinishTimeTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val store = ViewModelStore()
    private val viewModelJobs = ViewModelJobs()
    private var now = at(180)

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        viewModelJobs.clearAndAwait(store)
        db.close()
    }

    private var created = 0

    private fun open(workoutId: Long): WorkoutViewModel {
        val reminder = ForgottenWorkoutReminder(db.workouts, ForgottenWorkoutStore(RuntimeEnvironment.getApplication()), NoEffects, clock = { now })
        val factory = viewModelFactory {
            initializer { WorkoutViewModel(db.workouts, db.routines, workoutId, clock = { now }, forgotten = reminder) }
        }
        val vm = viewModelJobs.track(ViewModelProvider.create(store, factory)["vm-${created++}", WorkoutViewModel::class])
        vm.await { it.exercises.isNotEmpty() }
        vm.onScreenShown()
        vm.onTick()
        return vm
    }

    private fun WorkoutViewModel.await(predicate: (WorkoutUiState) -> Boolean): WorkoutUiState = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { uiState.first { !it.loading && predicate(it) } } }
    }

    private fun WorkoutViewModel.awaitExit() = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { events.first { it is WorkoutEvent.Exit } } }
    }

    private val asking = WorkoutDialog.FinishTime(WorkoutPause(1, at(50)))

    /** 물음의 멈춤이 맞는지 보고 묻는 상태를 기다린다. */
    private fun WorkoutViewModel.awaitAsking(id: Long) = await { it.dialog == asking.copy(pause = WorkoutPause(id, at(50))) }

    private fun workout(incomplete: Int = 0, changed: Boolean = false): Long = runBlocking {
        val routineId = db.routines.addRoutine("가슴 루틴").also { db.routines.addRoutineExercise(it, BENCH, 1 + incomplete) }
        val id = db.workouts.startFromRoutine(routineId, at(0))
        db.workouts.startClock(id, at(0))
        if (changed) db.workouts.addExercise(id, SQUAT, setCount = 1)
        val sets = stored(id).exercises.flatMap { it.sets }
        sets.forEach { db.workouts.updateSet(it.id, wr(60_000, 10)) }
        sets.dropLast(incomplete).forEach { db.workouts.completeSet(it.id, at(50)) }
        id
    }

    private fun stored(id: Long) = runBlocking { db.workouts.observeWorkout(id).first()!! }

    @Test
    fun comingBackAsksForTheTimeAndTheLastSetGivesFiftyMinutes() {
        val id = workout()
        val vm = open(id)
        vm.awaitAsking(id)
        assertTrue("묻기만 하고 끝내지 않는다", stored(id).isInProgress)

        vm.onFinishTimeChosen(at(50))
        vm.awaitExit()

        assertEquals(at(50), stored(id).finishedAt)
        assertEquals(50, stored(id).stats().minutes)
    }

    @Test
    fun untilNowGivesThreeHours() {
        val id = workout()
        val vm = open(id)
        vm.awaitAsking(id)

        vm.onFinishTimeChosen(at(180))
        vm.awaitExit()

        assertEquals(180, stored(id).stats().minutes)
    }

    @Test
    fun finishingFiveMinutesAfterTheLastSetDoesNotAsk() {
        now = at(55)
        val id = workout()
        val vm = open(id)
        assertNull(vm.uiState.value.dialog)

        vm.onFinishRequest()
        vm.awaitExit()

        assertEquals(at(55), stored(id).finishedAt)
    }

    @Test
    fun theChosenTimeStaysTheSameWhileTheOtherQuestionsAreAnswered() {
        val id = workout(incomplete = 1, changed = true)
        val vm = open(id)
        vm.awaitAsking(id)

        vm.onFinishTimeChosen(at(180))
        vm.await { it.dialog == WorkoutDialog.IncompleteSets(1) }
        now = at(200)
        vm.onTick()
        vm.onIncompleteConfirm()
        vm.await { it.dialog == WorkoutDialog.RoutineChange }
        now = at(240)
        vm.onRoutineChangeAnswer(false)
        vm.awaitExit()

        assertEquals(at(180), stored(id).finishedAt)
    }

    @Test
    fun cancelingALaterQuestionKeepsTheWorkoutAndDropsTheChosenTime() {
        val id = workout(incomplete = 1)
        val vm = open(id)
        vm.awaitAsking(id)
        vm.onFinishTimeChosen(at(50))
        vm.await { it.dialog is WorkoutDialog.IncompleteSets }

        vm.dismissDialog()

        vm.await { it.dialog == null }
        assertTrue(stored(id).isInProgress)
        assertEquals(1, stored(id).exercises.flatMap { it.sets }.count { it.isCompleted })
        // 다시 끝내면 시간도 다시 묻는다.
        now = at(190)
        vm.onFinishRequest()
        vm.awaitAsking(id)
        vm.onFinishTimeChosen(at(190))
        vm.await { it.dialog is WorkoutDialog.IncompleteSets }
        vm.onIncompleteConfirm()
        vm.awaitExit()
        assertEquals(at(190), stored(id).finishedAt)
    }

    @Test
    fun closingTheQuestionOnlyClosesItUntilTheScreenIsOpenedAgain() {
        val id = workout()
        val vm = open(id)
        vm.awaitAsking(id)

        vm.dismissDialog()
        vm.onTick()
        vm.await { it.dialog == null }
        assertTrue(stored(id).isInProgress)

        vm.onScreenHidden()
        vm.onScreenShown()
        vm.onTick()
        vm.awaitAsking(id)
    }

    @Test
    fun keepGoingIsNotAskedAgainEvenInANewScreen() {
        val id = workout()
        open(id).apply { awaitAsking(id) }.onKeepGoing()

        val vm = open(id)
        assertNull(vm.await { true }.dialog)
        vm.onFinishRequest()
        vm.awaitExit()
        assertEquals("누른 시각으로 끝난다", now, stored(id).finishedAt)
    }

    @Test
    fun completingASetFromTheNotificationWithdrawsTheQuestion() {
        val id = workout(incomplete = 1)
        val vm = open(id)
        vm.awaitAsking(id)

        runBlocking { db.workouts.completeSet(stored(id).exercises.flatMap { it.sets }.last().id, now) }

        vm.await { it.dialog == null }
    }

    @Test
    fun theEndNeverComesBeforeTheStart() = runBlocking {
        val id = workout()
        val finisher = WorkoutFinisher(db.workouts, db.routines, clock = { now })
        finisher.finish(id, applyToRoutine = false, finishedAt = at(-10))
        assertEquals(at(50), stored(id).finishedAt)
    }

    private object NoEffects : ForgottenWorkoutEffects {
        override fun schedule(delay: Duration) = Unit
        override fun cancelAlarm() = Unit
        override fun postReminder(workoutId: Long) = Unit
        override fun cancelReminder() = Unit
    }
}
