package io.github.zzunsik.nextset.ui.routine

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.component.NumberPadKey
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import io.github.zzunsik.nextset.ui.exercise.TestExercises.benchPress
import io.github.zzunsik.nextset.ui.exercise.TestExercises.pushUp
import io.github.zzunsik.nextset.ui.settings.FakeSettingsRepository
import io.github.zzunsik.nextset.ui.workout.WorkoutEvent
import io.github.zzunsik.nextset.ui.workout.WorkoutUiState
import io.github.zzunsik.nextset.ui.workout.WorkoutViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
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

/** 루틴 편집의 펼친 행에서 종목 휴식 시간을 고른다(#170, REST-03). 가짜 저장소로 화면 상태만 본다. */
class RoutineEditRestTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val repository = FakeRoutineRepository()
    private val settings = FakeSettingsRepository()

    private fun TestScope.edit(routineId: Long): RoutineEditViewModel =
        RoutineEditViewModel(repository, routineId, isNew = false, newRoutineName = "새 루틴", repository.exercises, settings).also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }

    @Test
    fun pickingRestSavesItOnTheExerciseRightAway() = runTest {
        val id = repository.addRoutine("가슴")
        repository.addRoutineExercise(id, benchPress.id, 3)
        repository.addRoutineExercise(id, pushUp.id, 3)
        val (bench, push) = repository.itemsOf(id).map { it.id }
        val vm = edit(id)
        vm.onToggleExercise(bench)

        vm.onRestChange(bench, 90)
        assertEquals("고르면 바로 종목에 저장된다", 90, repository.exercises.getExercise(benchPress.id)?.restSeconds)
        assertEquals(90, vm.uiState.value.exercises.first { it.id == bench }.exercise.restSeconds)
        assertNull("다른 종목은 그대로", vm.uiState.value.exercises.first { it.id == push }.exercise.restSeconds)
        assertEquals("펼친 행은 그대로 펼쳐져 있다", bench, vm.uiState.value.expandedId)

        // 다시 열어도 남아 있다.
        assertEquals(90, edit(id).uiState.value.exercises.first { it.id == bench }.exercise.restSeconds)

        vm.onRestChange(bench, null)
        assertNull("\"기본값 따름\"으로 되돌린다", repository.exercises.getExercise(benchPress.id)?.restSeconds)
    }

    @Test
    fun restChangeKeepsTheTargetsTypedInTheRow() = runTest {
        val id = repository.addRoutine("가슴")
        repository.addRoutineExercise(id, benchPress.id, 3)
        val bench = repository.itemsOf(id).single().id
        val vm = edit(id)
        vm.onToggleExercise(bench)
        vm.onSetCountChange(bench, 1)

        vm.onRestChange(bench, 75)
        val item = vm.uiState.value.exercises.single()
        assertEquals(4, item.setCount)
        assertEquals(75, item.exercise.restSeconds)
    }

    @Test
    fun defaultRestComesFromSettings() = runTest {
        settings.setDefaultRestSeconds(150)
        val id = repository.addRoutine("가슴")
        assertEquals(150, edit(id).uiState.value.defaultRestSeconds)
    }
}

/**
 * 완료 기준(#170): 새 루틴에서 종목을 더하고 펼친 행에서 휴식 시간을 고른 뒤, 그 루틴으로 운동을 시작해 세트를 완료하면
 * 고른 휴식 시간이 완료 신호에 실린다(휴식 타이머가 그 시간으로 시작한다). 메모리 데이터베이스와 진짜 저장소로 돌린다.
 */
@RunWith(RobolectricTestRunner::class)
class RoutineEditRestPersistenceTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val store = ViewModelStore()
    private val viewModelJobs = ViewModelJobs()

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        viewModelJobs.clearAndAwait(store)
        db.close()
    }

    private fun edit(routineId: Long, key: String): RoutineEditViewModel {
        val factory = viewModelFactory {
            initializer { RoutineEditViewModel(db.routines, routineId, isNew = true, newRoutineName = "새 루틴", db.exercises, db.settings) }
        }
        return viewModelJobs.track(ViewModelProvider.create(store, factory)[key, RoutineEditViewModel::class])
    }

    private fun workout(workoutId: Long): WorkoutViewModel {
        val factory = viewModelFactory {
            initializer {
                WorkoutViewModel(
                    workoutRepository = db.workouts,
                    routineRepository = db.routines,
                    workoutId = workoutId,
                    clock = { at(70) },
                    settingsRepository = db.settings,
                    exerciseRepository = db.exercises,
                )
            }
        }
        return viewModelJobs.track(ViewModelProvider.create(store, factory)["workout", WorkoutViewModel::class])
    }

    private fun RoutineEditViewModel.awaitState(predicate: (RoutineEditUiState) -> Boolean): RoutineEditUiState = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { uiState.first { !it.loading && predicate(it) } } }
    }

    private fun WorkoutViewModel.awaitState(predicate: (WorkoutUiState) -> Boolean): WorkoutUiState = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { uiState.first { !it.loading && predicate(it) } } }
    }

    @Test
    fun restPickedInTheExpandedRowIsKeptAndStartsTheRestTimer() {
        val routineId = runBlocking { db.routines.addRoutine("새 루틴") }
        val vm = edit(routineId, "edit")
        vm.awaitState { true }
        vm.addExercises(listOf(BENCH, PULL_UP))
        val added = vm.awaitState { it.exercises.size == 2 && it.expandedId != null }
        val bench = added.exercises.first { it.exercise.id == BENCH }.id
        assertEquals("화면을 옮기지 않고 펼친 첫 행에서 고른다", bench, added.expandedId)
        // 운동 중에 바로 완료할 수 있게 목표도 적는다(60kg × 8회).
        vm.onFieldClick(bench, TargetField.WEIGHT)
        listOf(NumberPadKey.Digit(6), NumberPadKey.Digit(0), NumberPadKey.Next, NumberPadKey.Digit(8)).forEach(vm::onNumberPadKey)
        vm.awaitState { state -> state.exercises.first { it.id == bench }.target.reps == 8 }

        vm.onRestChange(bench, 90)
        vm.awaitState { state -> state.exercises.first { it.id == bench }.exercise.restSeconds == 90 }
        assertEquals(90, runBlocking { db.exercises.getExercise(BENCH)!!.restSeconds })

        // 다시 열어도 값이 남아 있다.
        val reopened = edit(routineId, "reopened").awaitState { it.exercises.size == 2 }
        assertEquals(90, reopened.exercises.first { it.id == bench }.exercise.restSeconds)

        // 그 루틴으로 운동을 시작해 벤치 프레스 세트를 완료하면 고른 휴식 시간이 실린다.
        val workoutId = runBlocking { db.workouts.startFromRoutine(routineId, at(60)) }
        val wvm = workout(workoutId)
        val state = wvm.awaitState { it.exercises.size == 2 }
        val block = state.exercises.first { it.exerciseId == BENCH }
        wvm.onCheck(block.sets[0].id)
        val event = runBlocking { withContext(Dispatchers.Default) { withTimeout(5_000) { wvm.events.first() } } }
        assertEquals(90, (event as WorkoutEvent.SetCompleted).restSeconds)
    }
}
