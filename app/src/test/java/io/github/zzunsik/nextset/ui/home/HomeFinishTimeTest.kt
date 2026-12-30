package io.github.zzunsik.nextset.ui.home

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.FinishResult
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutEffects
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.rest.ForgottenWorkoutStore
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 홈의 "끝내고 새로 시작" 물음이 떠 있는 동안 운동이 다른 곳(알림에서 연 운동 중 화면)에서 바뀔 때(LOG-23, #255).
 * 0분에 시작해 50분에 두 세트 가운데 하나를 완료하고 180분에 홈을 연다. 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class HomeFinishTimeTest {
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

    private fun home(workouts: WorkoutRepository = db.workouts): HomeViewModel {
        val reminder = ForgottenWorkoutReminder(db.workouts, ForgottenWorkoutStore(RuntimeEnvironment.getApplication()), NoEffects, clock = { now })
        val factory = viewModelFactory {
            initializer { HomeViewModel(workouts, db.routines, db.settings, "새 루틴", clock = { now }, forgotten = reminder) }
        }
        return viewModelJobs.track(ViewModelProvider.create(store, factory)[HomeViewModel::class]).also { vm -> vm.await { it.inProgress != null } }
    }

    private fun HomeViewModel.await(predicate: (HomeUiState) -> Boolean): HomeUiState = runBlocking {
        withContext(Dispatchers.Default) { withTimeoutOrNull(5_000) { uiState.first { !it.loading && predicate(it) } } }
            ?: throw AssertionError("기다린 상태가 되지 않았다. 떠 있는 대화상자: ${uiState.value.dialog}")
    }

    /** 잠깐 기다려도 새 운동을 열지 않았으면 null이다. */
    private fun HomeViewModel.openedOrNull(): Long? = runBlocking {
        withContext(Dispatchers.Default) { withTimeoutOrNull(300) { openWorkout.first() } }
    }

    private fun workout(): Long = runBlocking {
        val id = db.workouts.startEmpty(at(0))
        db.workouts.startClock(id, at(0))
        db.workouts.addExercise(id, BENCH, setCount = 2)
        setIds(id).forEach { db.workouts.updateSet(it, wr(60_000, 10)) }
        db.workouts.completeSet(setIds(id).first(), at(50))
        id
    }

    private fun stored(id: Long) = runBlocking { db.workouts.observeWorkout(id).first()!! }

    private fun setIds(id: Long) = stored(id).exercises.flatMap { it.sets }.map { it.id }

    private fun inProgressId() = runBlocking { db.workouts.observeInProgressWorkout().first()?.id }

    private fun HomeViewModel.askInProgress() {
        onStartEmpty()
        await { it.dialog is HomeDialog.InProgress }
    }

    private fun HomeViewModel.askFinishTime() {
        askInProgress()
        onPromptFinishAndStart()
        await { it.dialog is HomeDialog.FinishTime }
    }

    @Test
    fun finishingElsewhereClosesTheTimeQuestion() {
        val id = workout()
        val vm = home()
        vm.askFinishTime()

        runBlocking { db.workouts.finishWorkout(id, at(50)) }
        vm.await { it.inProgress == null }

        vm.await { it.dialog == null }
        vm.onFinishTimeChosen(at(180))
        assertNull("새 운동이 저절로 시작되지 않는다", vm.openedOrNull())
        assertNull(inProgressId())
        assertEquals(at(50), stored(id).finishedAt)
    }

    @Test
    fun discardingElsewhereClosesTheTimeQuestion() {
        val id = workout()
        val vm = home()
        vm.askFinishTime()

        runBlocking { db.workouts.discardWorkout(id) }

        vm.await { it.dialog == null }
        assertNull(vm.openedOrNull())
        assertNull(inProgressId())
    }

    @Test
    fun completingAnotherSetClosesTheTimeQuestion() {
        val id = workout()
        val vm = home()
        vm.askFinishTime()

        runBlocking { db.workouts.completeSet(setIds(id).last(), at(185)) }

        vm.await { it.dialog == null }
        assertEquals("운동은 그대로 진행 중이다", id, inProgressId())
        assertNull(vm.openedOrNull())
    }

    @Test
    fun finishingElsewhereClosesTheInProgressQuestion() {
        val id = workout()
        val vm = home()
        vm.askInProgress()

        runBlocking { db.workouts.finishWorkout(id, at(50)) }

        vm.await { it.dialog == null }
        assertNull(vm.openedOrNull())
        assertEquals(at(50), stored(id).finishedAt)
    }

    @Test
    fun afterAStaleQuestionClosesStartingWorksAgain() {
        val id = workout()
        val vm = home()
        vm.askFinishTime()
        runBlocking { db.workouts.finishWorkout(id, at(50)) }
        vm.await { it.dialog == null && it.inProgress == null }

        vm.onStartEmpty()

        val opened = runBlocking { withContext(Dispatchers.Default) { withTimeout(5_000) { vm.openWorkout.first() } } }
        assertNotEquals(id, opened)
        assertEquals(opened, inProgressId())
    }

    /** 고른 답을 저장하기 직전에 [beforeWrite]를 끼워 넣는다. 화면의 확인과 저장 사이에 다른 곳에서 운동이 바뀐 상황이다. */
    private class WriteGap(private val real: WorkoutRepository, private val beforeWrite: suspend () -> Unit) : WorkoutRepository by real {
        override suspend fun finishWorkoutIfInProgress(workoutId: Long, endOf: (Workout) -> Instant): FinishResult? {
            beforeWrite()
            return real.finishWorkoutIfInProgress(workoutId, endOf)
        }
    }

    @Test
    fun finishedElsewhereJustBeforeSavingIsNotFinishedAgain() {
        val id = workout()
        val vm = home(WriteGap(db.workouts) { db.workouts.finishWorkout(id, at(50)) })
        vm.askFinishTime()

        vm.onFinishTimeChosen(at(180))

        assertNull("새 운동이 저절로 시작되지 않는다", vm.openedOrNull())
        assertNull(inProgressId())
        assertEquals("먼저 끝낸 시각이 남는다", at(50), stored(id).finishedAt)
    }

    @Test
    fun finishedElsewhereJustBeforeFinishAndStartIsNotFinishedAgain() {
        now = at(55)
        val id = workout()
        val vm = home(WriteGap(db.workouts) { db.workouts.finishWorkout(id, at(52)) })
        vm.askInProgress()

        vm.onPromptFinishAndStart()

        assertNull(vm.openedOrNull())
        assertNull(inProgressId())
        assertEquals(at(52), stored(id).finishedAt)
    }

    @Test
    fun theEndIsNotBeforeASetCompletedJustBeforeSaving() {
        val id = workout()
        val vm = home(WriteGap(db.workouts) { db.workouts.completeSet(setIds(id).last(), at(185)) })
        vm.askFinishTime()

        vm.onFinishTimeChosen(at(50))

        runBlocking { withContext(Dispatchers.Default) { withTimeout(5_000) { vm.openWorkout.first() } } }
        assertEquals(at(185), stored(id).finishedAt)
    }

    @Test
    fun finishAndStartWithinTwentyMinutesDoesNotAsk() {
        now = at(55)
        val id = workout()
        val vm = home()
        vm.askInProgress()

        vm.onPromptFinishAndStart()

        val opened = runBlocking { withContext(Dispatchers.Default) { withTimeout(5_000) { vm.openWorkout.first() } } }
        assertEquals(opened, inProgressId())
        assertEquals(at(55), stored(id).finishedAt)
    }

    private object NoEffects : ForgottenWorkoutEffects {
        override fun schedule(delay: Duration) = Unit
        override fun cancelAlarm() = Unit
        override fun postReminder(workoutId: Long) = Unit
        override fun cancelReminder() = Unit
    }
}
