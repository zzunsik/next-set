package io.github.zzunsik.nextset.ui.workout

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.PLANK
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.RestTimerEngine
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import io.github.zzunsik.nextset.domain.rest.SetTimer
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import io.github.zzunsik.nextset.domain.rest.SetTimerEngine
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.rest.RestTimerController
import io.github.zzunsik.nextset.rest.RestTimerEffects
import io.github.zzunsik.nextset.rest.SetTimerCompletion
import io.github.zzunsik.nextset.rest.SetTimerController
import io.github.zzunsik.nextset.rest.SetTimerEffects
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 운동 중 화면의 세트 타이머(LOG-18). 타이머는 시계를 손으로 움직이는 가짜를 쓰고 저장은 진짜 저장소로 한다. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class WorkoutSetTimerTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val store = ViewModelStore()
    private val viewModelJobs = ViewModelJobs()
    private val timer = FakeSetTimer()

    /** 휴식 타이머는 진짜 컨트롤러다. 시간은 [restTime]의 가상 시간이고 바깥 일은 기록만 한다. */
    private val restTime = TestScope()
    private val restEffects = FakeRestEffects()
    private val rest = RestTimerController(RestTimerEngine { restTime.testScheduler.currentTime }, restTime.backgroundScope, restEffects)

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        viewModelJobs.clearAndAwait(store)
        restTime.backgroundScope.cancel()
        db.close()
    }

    private fun viewModel(workoutId: Long, setTimer: SetTimer = timer): WorkoutViewModel {
        val factory = viewModelFactory {
            initializer {
                WorkoutViewModel(
                    db.workouts, db.routines, workoutId, clock = { at(70) }, settingsRepository = db.settings,
                    setTimer = setTimer, restTimer = rest,
                )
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

    // ---- 운동 시간(#213) ----

    @Test
    fun startingTheSetTimerStartsTheWorkoutClock() {
        val workoutId = plankWorkout()
        val vm = viewModel(workoutId)
        val setId = vm.awaitState { it.exercises.size == 2 }.exercises[0].sets[0].id
        vm.onSetTimerStart(setId)
        plankSet(vm, 60)
        assertFalse("칸이 비어 타이머가 시작되지 않았고 값만 고쳤다", vm.uiState.value.started)

        vm.onSetTimerStart(setId)

        assertEquals(at(70), vm.awaitState { it.started }.startedAt)
        // 도중에 멈춰도 운동 시간은 계속 흐른다.
        vm.awaitState { it.setTimer != null }
        vm.onSetTimerStop()
        assertTrue(vm.awaitState { it.setTimer == null }.started)
    }

    // ---- 휴식 중에 시작(#205) ----

    /** [seconds]초 휴식을 시작한다. 앞 휴식의 끝 알림이 남아 있는 것으로 둔다. */
    private fun startRest(workoutId: Long, setId: Long, seconds: Int = 30) {
        rest.start(workoutId, setId, seconds)
        restTime.runCurrent()
        restEffects.doneShown.value = true
    }

    /** 시작은 설정을 읽은 뒤에 일어난다. 잠시 기다려도 휴식이 남아 있으면 실패한다. */
    private fun assertRestEnds() {
        runBlocking { withContext(Dispatchers.Default) { withTimeoutOrNull(5_000) { rest.state.first { it == null } } } }
        assertNull("세트 타이머를 시작했는데 휴식이 남아 있다", rest.state.value)
    }

    @Test
    fun startingDuringARestEndsTheRestWithoutItsSignals() {
        val workoutId = plankWorkout()
        val vm = viewModel(workoutId)
        val setId = plankSet(vm, 60)
        startRest(workoutId, setId = 999)
        var restWhenStarted: RestTimerState? = null
        timer.onStart = { restWhenStarted = rest.state.value }

        vm.onSetTimerStart(setId)

        assertRestEnds()
        assertNotNull("세트 타이머를 먼저 시작해야 서비스가 멈추지 않는다", restWhenStarted)
        await(restEffects.doneShown) { !it }
        restTime.advanceTimeBy(60_000)
        assertEquals("끝낸 휴식은 신호를 내지 않는다", emptyList<RestCue>(), restEffects.signals)
        assertFalse("휴식 끝 알림도 띄우지 않는다", restEffects.doneShown.value)
        assertEquals(setId, timer.state.value?.setId)
    }

    @Test
    fun startingEndsARestLeftByAnotherWorkout() {
        val workoutId = plankWorkout()
        val vm = viewModel(workoutId)
        val setId = plankSet(vm, 60)
        startRest(workoutId + 100, setId = 999)

        vm.onSetTimerStart(setId)

        assertRestEnds()
        assertEquals(setId, timer.state.value?.setId)
    }

    @Test
    fun theRestKeepsRunningWhenTheSetTimerCannotStart() {
        val workoutId = plankWorkout()
        val vm = viewModel(workoutId)
        val setId = vm.awaitState { it.exercises.size == 2 }.exercises[0].sets[0].id
        startRest(workoutId, setId = 999)

        vm.onSetTimerStart(setId)
        assertEquals("칸이 비었다", 999L, rest.state.value?.setId)

        plankSet(vm, 60)
        runBlocking { db.workouts.completeSet(setId, at(65)) }
        vm.awaitState { it.findSet(setId)!!.second.completed }
        vm.onSetTimerStart(setId)
        assertEquals("이미 완료했다", 999L, rest.state.value?.setId)

        assertEquals(emptyList<Started>(), timer.started)
        restTime.advanceTimeBy(30_001)
        assertEquals("휴식은 끝까지 센다", RestCue.END, restEffects.signals.last())
    }

    @Test
    fun stoppingTheSetTimerDoesNotBringTheRestBack() {
        val workoutId = plankWorkout()
        val vm = viewModel(workoutId)
        val setId = plankSet(vm, 60)
        startRest(workoutId, setId = 999)
        vm.onSetTimerStart(setId)
        assertRestEnds()
        timer.clock = 10_000

        vm.onSetTimerStop()

        vm.awaitState { it.setTimer == null && it.findSet(setId)!!.second.value.durationSeconds == 10 }
        assertNull(rest.state.value)
    }

    @Test
    fun reachingZeroCompletesTheSetAndStartsItsRest() {
        runBlocking { db.settings.setDefaultRestSeconds(90) }
        val workoutId = plankWorkout()
        val setTimer = SetTimerController(
            SetTimerEngine { restTime.testScheduler.currentTime }, restTime.backgroundScope, NoSetTimerEffects,
            complete = SetTimerCompletion(db.workouts, db.settings, rest) { at(70) }::invoke,
        )
        val vm = viewModel(workoutId, setTimer)
        val setId = plankSet(vm, 20)
        startRest(workoutId, setId = 999)
        vm.onSetTimerStart(setId)
        assertRestEnds()

        restTime.runCurrent()
        restTime.advanceTimeBy(20_001)

        // 저장은 다른 스레드에서 끝난다. 끝날 때까지 가상 시간은 그대로 두고 이어질 일만 돌린다.
        val deadline = System.nanoTime() + 5_000_000_000
        while (rest.state.value == null && System.nanoTime() < deadline) {
            restTime.runCurrent()
            Thread.sleep(5)
        }
        assertEquals(setId, rest.state.value?.setId)
        assertEquals(90_000L, rest.state.value?.totalMillis)
        assertTrue(vm.awaitState { it.findSet(setId)!!.second.completed }.findSet(setId)!!.second.completed)
    }

    private object NoSetTimerEffects : SetTimerEffects {
        override fun startService() = Unit
        override fun signal(cue: SetTimerCue) = Unit
        override fun released() = Unit
    }

    private class FakeRestEffects : RestTimerEffects {
        val signals = mutableListOf<RestCue>()
        val doneShown = MutableStateFlow(false)
        override fun startService() = Unit
        override fun signal(cue: RestCue) { signals += cue }
        override fun postDone(state: RestTimerState) { doneShown.value = true }
        override fun cancelDone() { doneShown.value = false }
        override fun released() = Unit
        override fun save(state: RestTimerState?) = Unit
        override fun load(): RestTimerState? = null
    }

    private data class Started(val workoutId: Long, val setId: Long, val seconds: Int, val alertSeconds: Int)

    private class FakeSetTimer : SetTimer {
        var clock = 0L
        val started = mutableListOf<Started>()
        var onStart: () -> Unit = {}
        private val mutable = MutableStateFlow<SetTimerState?>(null)
        override val state: StateFlow<SetTimerState?> = mutable
        override val finished: Flow<SetTimerFinished> = MutableSharedFlow()
        override fun now(): Long = clock
        override fun start(workoutId: Long, setId: Long, seconds: Int, alertSeconds: Int) {
            onStart()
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
