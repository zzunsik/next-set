package io.github.zzunsik.nextset.ui.routine

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.TestExercises.SQUAT
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 루틴 화면의 상태(RTN-01, RTN-05, RTN-06, HOME-03). 메모리 데이터베이스와 진짜 저장소 구현으로 돌린다. */
@RunWith(RobolectricTestRunner::class)
class RoutineListViewModelTest {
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

    private fun viewModel(): RoutineListViewModel {
        val factory = viewModelFactory { initializer { RoutineListViewModel(db.routines, db.settings, NEW_NAME, ZoneOffset.UTC) } }
        return viewModelJobs.track(ViewModelProvider.create(store, factory)[RoutineListViewModel::class])
    }

    private fun RoutineListViewModel.awaitState(predicate: (RoutineListUiState) -> Boolean): RoutineListUiState = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(TIMEOUT) { uiState.first { !it.loading && predicate(it) } } }
    }

    private fun <T> CompletableDeferred<T>.get(): T = runBlocking { withContext(Dispatchers.Default) { withTimeout(TIMEOUT) { await() } } }

    private fun <T> db(block: suspend TestDb.() -> T): T = runBlocking { db.block() }

    private fun routine(name: String, exerciseId: String): Long = db {
        routines.addRoutine(name).also { routines.addRoutineExercise(it, exerciseId, 2) }
    }

    private fun RoutineListUiState.names() = routines.map { it.routine.name }

    @Test
    fun topIsTheNextRoutineUntilOneIsPinned() {
        val a = routine("가슴", BENCH)
        routine("등", PULL_UP)
        val c = routine("하체", SQUAT)
        val vm = viewModel()
        val first = vm.awaitState { it.routines.size == 3 }
        assertEquals(listOf("가슴", "등", "하체"), first.names())
        assertEquals("한 적이 없으면 첫 루틴이 다음 차례", a to false, first.topId to first.topPinned)

        vm.onPin(c)
        assertEquals(c, vm.awaitState { it.topPinned }.topId)

        vm.onUnpin()
        assertEquals(a, vm.awaitState { !it.topPinned }.topId)
    }

    @Test
    fun topStaysWhileAWorkoutIsInProgress() {
        val a = routine("가슴", BENCH)
        val b = routine("등", PULL_UP)
        db {
            val id = workouts.startFromRoutine(a, at(0))
            val set = workouts.observeWorkout(id).first()!!.exercises.first().sets.first()
            workouts.completeSet(set.id, at(1))
            workouts.finishWorkout(id, at(30))
            workouts.startFromRoutine(a, at(60))
        }
        val state = viewModel().awaitState { true }
        assertEquals(b, state.topId)
        assertEquals(LocalDate.of(2026, 1, 1), state.routines.first().lastDoneOn)
    }

    @Test
    fun routineListCanBeReordered() {
        val a = routine("가슴", BENCH)
        val b = routine("등", PULL_UP)
        val c = routine("하체", SQUAT)
        val vm = viewModel()
        vm.awaitState { it.routines.size == 3 }

        vm.reorder(listOf(c, a, b))
        val state = vm.awaitState { s -> s.routines.map { it.routine.id } == listOf(c, a, b) && s.topId == c }
        assertEquals(listOf(0, 1, 2), state.routines.map { it.routine.position })
    }

    @Test
    fun deletingAsksAndClearsThePin() {
        val a = routine("가슴", BENCH)
        val b = routine("등", PULL_UP)
        val vm = viewModel()
        vm.onPin(b)
        vm.awaitState { it.topPinned && it.routines.size == 2 }

        vm.onDeleteRequest(b)
        assertEquals(b, vm.awaitState { it.deletingId != null }.deletingId)
        vm.onDeleteDismiss()
        vm.awaitState { it.deletingId == null }
        vm.onDeleteConfirm()
        assertEquals("취소한 뒤에는 지우지 않는다", listOf("가슴", "등"), db { routines.observeRoutines().first() }.map { it.name })

        vm.onDeleteRequest(b)
        vm.awaitState { it.deletingId == b }
        vm.onDeleteConfirm()
        val state = vm.awaitState { it.routines.size == 1 }
        assertEquals(a, state.topId)
        assertFalse(state.topPinned)
        assertNull(state.deletingId)
    }

    @Test
    fun newRoutineIsCreatedOnceUntilTheScreenIsShownAgain() {
        val vm = viewModel()
        vm.awaitState { true }
        val opened = mutableListOf<Long>()
        val first = CompletableDeferred<Long>()
        vm.createRoutine { opened += it; first.complete(it) }
        vm.createRoutine { opened.add(it) }
        first.get()

        // 쓰기는 부른 순서대로라, 두 번째 누르기가 만들었다면 다시 만든 것이 끝났을 때 이미 저장돼 있다.
        vm.onShown()
        val again = CompletableDeferred<Long>()
        vm.createRoutine { again.complete(it) }
        val second = again.get()
        assertEquals(listOf(first.get()), opened)
        assertEquals(listOf(first.get(), second), db { routines.observeRoutines().first() }.map { it.id })
        assertTrue(db { vm.hasRoutine(second) })
        db { routines.discardIfBlank(second, NEW_NAME) }
        assertFalse(db { vm.hasRoutine(second) })
    }

    private companion object {
        const val NEW_NAME = "새 루틴"
        const val TIMEOUT = 5_000L
    }
}
