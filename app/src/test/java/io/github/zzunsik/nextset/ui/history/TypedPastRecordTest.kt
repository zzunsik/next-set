package io.github.zzunsik.nextset.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.TestExercises.SQUAT
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.finishedWorkout
import io.github.zzunsik.nextset.data.repository.reps
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.component.NumberPadKey
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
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

/**
 * 완료한 세트가 없는 기록에 넣은 내용은 기록 상세를 나가도 남는다(#252). 메모리 데이터베이스와 진짜 저장소 구현으로 돌린다.
 * 새 기록은 "지난 운동 적기" > "빈 기록"이 만든 것과 같다. 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class TypedPastRecordTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val store = ViewModelStore()
    private val screens = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val viewModelJobs = ViewModelJobs()
    private var created = 0

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        runBlocking { screens.coroutineContext.job.cancelAndJoin() }
        viewModelJobs.clearAndAwait(store)
        db.close()
    }

    private inline fun <reified T : ViewModel> create(crossinline make: () -> T): T =
        viewModelJobs.track(ViewModelProvider.create(store, viewModelFactory { initializer { make() } })["vm-${created++}", T::class])

    private fun report(id: Long, editing: Boolean, isNew: Boolean, workouts: WorkoutRepository = db.workouts): WorkoutReportViewModel {
        val vm = create { WorkoutReportViewModel(workouts, id, startEditing = editing, isNew = isNew, zone = ZoneOffset.UTC) }
        screens.launch { vm.uiState.collect {} }
        vm.await { true }
        return vm
    }

    private fun WorkoutReportViewModel.await(predicate: (WorkoutReportUi) -> Boolean): WorkoutReportUi = runBlocking {
        withContext(Dispatchers.Default) {
            withTimeout(TIMEOUT) { uiState.first { state -> state.report?.let(predicate) == true }.report!! }
        }
    }

    /** 뒤로 가기. 앞선 쓰기와 정리가 끝나 화면이 닫힐 때까지 기다린다. */
    private fun WorkoutReportViewModel.leaveAndWait() = runBlocking {
        val left = CompletableDeferred<Unit>()
        leave { left.complete(Unit) }
        withContext(Dispatchers.Default) { withTimeout(TIMEOUT) { left.await() } }
    }

    private fun read(id: Long): Workout? = runBlocking { db.workouts.observeWorkout(id).first() }

    private fun blank(routineId: Long? = null) = runBlocking { db.workouts.addPastWorkout(at(5_000), at(5_060), routineId) }

    /** 채울 값이 없는 루틴. 세트는 있지만 모두 비어 있다. */
    private fun routineWithoutValues() = runBlocking {
        db.routines.addRoutine("값 없는 루틴").also { db.routines.addRoutineExercise(it, PULL_UP, 2) }
    }

    /** 새 기록을 열어 [edit]을 하고 뒤로 간 뒤의 기록. */
    private fun afterLeaving(id: Long = blank(), edit: WorkoutReportViewModel.() -> Unit): Workout? {
        report(id, editing = true, isNew = true).apply(edit).leaveAndWait()
        return read(id)
    }

    /** 종목(세트 값 목록). 완료했는지는 따로 본다. */
    private fun Workout?.content() = this?.exercises?.map { exercise -> exercise.exercise.id to exercise.sets.map { it.value } }

    private fun Workout?.completedCount() = this?.exercises?.sumOf { exercise -> exercise.sets.count { it.isCompleted } }

    private fun WorkoutReportViewModel.type(vararg digits: Int) = digits.forEach { onNumberPadKey(NumberPadKey.Digit(it)) }

    private fun WorkoutReportViewModel.pick(vararg ids: String) {
        val before = uiState.value.report!!.exercises.size
        onExercisesPicked(ids.toList())
        await { r -> r.exercises.size == before + ids.size && r.exercises.all { it.sets.isNotEmpty() } }
    }

    // ---- 한 가지만 넣은 새 기록 ----

    @Test
    fun onlyANoteIsKept() {
        assertEquals("지어낸 메모", afterLeaving { onNoteChange("지어낸 메모") }?.note)
    }

    @Test
    fun onlyTheDateIsKept() {
        assertEquals(
            LocalDate.of(2026, 1, 2),
            afterLeaving { onDateChange(LocalDate.of(2026, 1, 2)) }?.startedAt?.atZone(ZoneOffset.UTC)?.toLocalDate(),
        )
    }

    @Test
    fun onlyTheStartTimeIsKept() {
        assertEquals(
            LocalTime.of(6, 30),
            afterLeaving { onStartTimeChange(LocalTime.of(6, 30)) }?.startedAt?.atZone(ZoneOffset.UTC)?.toLocalTime(),
        )
    }

    @Test
    fun onlyTheMinutesAreKept() {
        val left = afterLeaving {
            onMinutesClick()
            type(4, 5)
        }
        assertEquals(at(5_045), left?.finishedAt)
    }

    @Test
    fun onlyAnExerciseWithoutEarlierRecordsIsKept() {
        val left = afterLeaving { onExercisesPicked(listOf(PULL_UP)) }
        assertEquals(listOf(PULL_UP to listOf(SetValue.EMPTY)), left.content())
        assertEquals(0, left.completedCount())
    }

    /** 지난 값으로 채운 세트는 완료로 둔다. 전에도 남았다. */
    @Test
    fun onlyAnExerciseWithEarlierRecordsIsKept() {
        runBlocking { db.finishedWorkout(at(0), mapOf(BENCH to listOf(wr(60_000, 10)))) }
        val left = afterLeaving { onExercisesPicked(listOf(BENCH)) }
        assertEquals(listOf(BENCH to listOf(wr(60_000, 10))), left.content())
        assertEquals(1, left.completedCount())
    }

    @Test
    fun aHalfFilledSetIsKept() {
        val left = afterLeaving {
            pick(BENCH)
            onFieldClick(uiState.value.report!!.exercises.single().sets.single().id, NumberFieldKind.WEIGHT)
            type(6, 0)
        }
        assertEquals(listOf(BENCH to listOf(SetValue(weight = Weight(60_000)))), left.content())
    }

    @Test
    fun onlyAnExerciseNoteIsKept() {
        val left = afterLeaving(blank(routineWithoutValues())) {
            onExerciseNoteChange(uiState.value.report!!.exercises.single().id, "지어낸 종목 메모")
        }
        assertEquals(listOf("지어낸 종목 메모"), left?.exercises?.map { it.note })
    }

    /** 메모가 느리게 저장되는 동안 뒤로 갔다. */
    @Test
    fun aNoteStillBeingSavedIsKept() {
        val gate = CompletableDeferred<Unit>()
        val id = blank()
        val slow = object : WorkoutRepository by db.workouts {
            override suspend fun updateWorkoutNote(workoutId: Long, note: String?) {
                gate.await()
                db.workouts.updateWorkoutNote(workoutId, note)
            }
        }
        val vm = report(id, editing = true, isNew = true, workouts = slow)
        vm.onNoteChange("지어낸 메모")
        val left = CompletableDeferred<Unit>()
        vm.leave { left.complete(Unit) }
        gate.complete(Unit)
        runBlocking { withContext(Dispatchers.Default) { withTimeout(TIMEOUT) { left.await() } } }
        assertEquals("지어낸 메모", read(id)?.note)
    }

    // ---- 아무것도 넣지 않은 새 기록 ----

    @Test
    fun aBlankRecordIsDeleted() {
        assertNull(afterLeaving { })
        assertNull("루틴에서 만들었지만 채운 값이 없다", afterLeaving(blank(routineWithoutValues())) { })
    }

    /** "완료"로 수정을 마치는 것은 넣은 것이 아니다. 정리가 고친 것으로 적히면 빈 기록이 남는다. */
    @Test
    fun aBlankRecordIsDeletedAfterDone() {
        assertNull(afterLeaving { onEditToggle() })
        assertNull(afterLeaving(blank(routineWithoutValues())) { onEditToggle() })
    }

    // ---- 정리(#27) ----

    @Test
    fun emptySetsAndExercisesArePrunedWhenASetIsCompleted() {
        runBlocking { db.finishedWorkout(at(0), mapOf(BENCH to listOf(wr(60_000, 10)))) }
        val left = afterLeaving {
            pick(BENCH, PULL_UP)
            onAddSet(uiState.value.report!!.exercises[0].id)
            val added = await { it.exercises[0].sets.size == 2 && it.exercises[0].sets[1].completed }.exercises[0].sets[1]
            onFieldClick(added.id, NumberFieldKind.REPS)
            onNumberPadKey(NumberPadKey.Backspace)
        }
        assertEquals("고르기만 한 종목과 빈 세트를 지운다", listOf(BENCH to listOf(wr(60_000, 10))), left.content())
    }

    @Test
    fun pickedExercisesStayAfterDoneAndAfterReopening() {
        val picked = listOf(PULL_UP to listOf(SetValue.EMPTY), SQUAT to listOf(SetValue.EMPTY))
        val id = blank()
        val afterDone = afterLeaving(id) {
            pick(PULL_UP, SQUAT)
            onEditToggle()
        }
        assertEquals("완료를 누르고 나갔다", picked, afterDone.content())

        report(id, editing = false, isNew = false).leaveAndWait()
        assertEquals("다시 열어 보기만 하고 나갔다", picked, read(id).content())

        report(id, editing = false, isNew = false).apply { onEditToggle(); onEditToggle() }.leaveAndWait()
        assertEquals("다시 열어 수정을 마치고 나갔다", picked, read(id).content())
    }

    /** 원래 있던 기록의 값을 모두 비웠다. 종목도 남아 다시 채울 수 있다. */
    @Test
    fun anExistingRecordKeepsItsExercisesWhenAllValuesAreCleared() {
        val id = runBlocking { db.finishedWorkout(at(0), mapOf(PULL_UP to listOf(reps(8)))) }
        val vm = report(id, editing = true, isNew = false)
        vm.onFieldClick(vm.uiState.value.report!!.exercises.single().sets.single().id, NumberFieldKind.REPS)
        vm.onNumberPadKey(NumberPadKey.Backspace)
        vm.leaveAndWait()
        assertEquals(listOf(PULL_UP to listOf(SetValue.EMPTY)), read(id).content())
    }

    // ---- 보기 상태 ----

    /** "완료"를 눌러 보기로 바뀌어도 고른 종목이 사라진 것처럼 보이지 않는다. 다 빈 세트는 행으로 보이지 않는다. */
    @Test
    fun pickedExercisesAreShownWhenNotEditing() {
        val id = blank()
        val vm = report(id, editing = true, isNew = true)
        vm.pick(PULL_UP, BENCH)
        vm.onFieldClick(vm.uiState.value.report!!.exercises[1].sets.single().id, NumberFieldKind.WEIGHT)
        vm.type(6, 0)
        vm.onEditToggle()
        vm.leaveAndWait()

        val seen = report(id, editing = false, isNew = false).await { true }
        assertEquals(listOf("테스트 풀업", "테스트 벤치"), seen.exercises.map { it.name })
        assertEquals(listOf(emptyList(), listOf(SetValue(weight = Weight(60_000)))), seen.exercises.map { e -> e.sets.map { it.value } })
        assertEquals("완료한 세트만 센다", 0, seen.stats.setCount)
        assertEquals(0L, seen.stats.volumeGrams)
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
