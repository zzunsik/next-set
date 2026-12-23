package io.github.zzunsik.nextset.ui.workout

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.PLANK
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.domain.rest.SetTimer
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 운동 중 화면의 세트 타이머(LOG-18). 타이머는 시계를 손으로 움직이는 가짜를 쓰고 저장은 진짜 저장소로 한다. */
@RunWith(RobolectricTestRunner::class)
class WorkoutSetTimerTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val store = ViewModelStore()
    private val viewModelJobs = ViewModelJobs()
    private val timer = FakeSetTimer()

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        viewModelJobs.clearAndAwait(store)
        db.close()
    }

    private fun viewModel(workoutId: Long): WorkoutViewModel {
        val factory = viewModelFactory {
            initializer {
                WorkoutViewModel(db.workouts, db.routines, workoutId, clock = { at(70) }, settingsRepository = db.settings, setTimer = timer)
            }
        }
        return viewModelJobs.track(ViewModelProvider.create(store, factory)["vm", WorkoutViewModel::class])
    }

    private fun <T> await(flow: Flow<T>, predicate: (T) -> Boolean): T = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { flow.first(predicate) } }
    }

    private fun WorkoutViewModel.awaitState(predicate: (WorkoutUiState) -> Boolean) = await(uiState) { !it.loading && predicate(it) }

    private fun plankWorkout(): Long = runBlocking {
        val routineId = db.routines.addRoutine("타이머 루틴").also {
            db.routines.addRoutineExercise(it, PLANK, 1)
            db.routines.addRoutineExercise(it, PULL_UP, 1)
        }
        db.workouts.startFromRoutine(routineId, at(60))
    }

    private fun plankSet(vm: WorkoutViewModel, seconds: Int): Long {
        val id = vm.awaitState { it.exercises.size == 2 }.exercises[0].sets[0].id
        repeat(seconds / 5) { vm.onAdjust(id, NumberFieldKind.DURATION, 1) }
        vm.awaitState { it.findSet(id)?.second?.value?.durationSeconds == seconds }
        return id
    }

    @Test
    fun startsFromTheFilledTimeWithTheSettingsAlert() {
        runBlocking { db.settings.setSetTimerAlertSeconds(15) }
        val workoutId = plankWorkout()
        val vm = viewModel(workoutId)
        val setId = plankSet(vm, 60)

        vm.onSetTimerStart(setId)

        val state = vm.awaitState { it.setTimer != null }
        assertEquals(listOf(Started(workoutId, setId, 60, 15)), timer.started)
        assertEquals(SetTimerUi(setId, endsAt = 60_000, totalMillis = 60_000), state.setTimer)
    }

    @Test
    fun doesNotStartWhenTheTimeIsEmpty() {
        val vm = viewModel(plankWorkout())
        val setId = vm.awaitState { it.exercises.size == 2 }.exercises[0].sets[0].id
        vm.onSetTimerStart(setId)
        assertEquals(emptyList<Started>(), timer.started)
    }

    @Test
    fun stoppingPutsTheElapsedTimeAndLeavesTheSetIncomplete() {
        val workoutId = plankWorkout()
        val vm = viewModel(workoutId)
        val setId = plankSet(vm, 60)
        vm.onSetTimerStart(setId)
        vm.awaitState { it.setTimer != null }
        timer.clock = 21_400

        vm.onSetTimerStop()

        val saved = await(db.workouts.observeWorkout(workoutId)) { it!!.exercises[0].sets[0].value.durationSeconds == 22 }!!
        assertEquals(22, saved.exercises[0].sets[0].value.durationSeconds)
        assertNull(saved.exercises[0].sets[0].completedAt)
        assertNull(vm.awaitState { it.setTimer == null }.setTimer)
    }

    @Test
    fun checkingTheSetDropsItsTimer() {
        val vm = viewModel(plankWorkout())
        val setId = plankSet(vm, 30)
        vm.onSetTimerStart(setId)
        vm.awaitState { it.setTimer != null }
        vm.onCheck(setId)
        assertNull(timer.state.value)
    }

    private data class Started(val workoutId: Long, val setId: Long, val seconds: Int, val alertSeconds: Int)

    private class FakeSetTimer : SetTimer {
        var clock = 0L
        val started = mutableListOf<Started>()
        private val mutable = MutableStateFlow<SetTimerState?>(null)
        override val state: StateFlow<SetTimerState?> = mutable
        override val finished: Flow<SetTimerFinished> = MutableSharedFlow()
        override fun now(): Long = clock
        override fun start(workoutId: Long, setId: Long, seconds: Int, alertSeconds: Int) {
            started += Started(workoutId, setId, seconds, alertSeconds)
            mutable.value = SetTimerState(workoutId, setId, clock + seconds * 1000L, seconds * 1000L, alertSeconds)
        }
        override fun stop(): SetTimerState? = mutable.value.also { mutable.value = null }
        override fun stopForSet(setId: Long) {
            if (mutable.value?.setId == setId) mutable.value = null
        }
        override fun cancel() {
            mutable.value = null
        }
    }
}
