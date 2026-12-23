package io.github.zzunsik.nextset.ui.routine

import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.ui.component.NumberPadKey
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import io.github.zzunsik.nextset.ui.exercise.TestExercises.benchPress
import io.github.zzunsik.nextset.ui.exercise.TestExercises.plank
import io.github.zzunsik.nextset.ui.exercise.TestExercises.pushUp
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 루틴 편집 목록에서 행을 펼쳐 세트 수와 목표를 바로 적는다(#154, RTN-02~RTN-04). */
class RoutineEditInlineTargetsTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val repository = FakeRoutineRepository()

    private fun TestScope.edit(routineId: Long): RoutineEditViewModel =
        RoutineEditViewModel(repository, routineId, isNew = true, newRoutineName = "새 루틴").also { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        }

    private fun RoutineEditViewModel.type(vararg keys: NumberPadKey) = keys.forEach(::onNumberPadKey)

    private fun digits(value: String) = value.map { NumberPadKey.Digit(it.digitToInt()) }.toTypedArray()

    @Test
    fun addingExercisesExpandsTheFirstNewOneWithEmptyTargets() = runTest {
        val id = repository.addRoutine("새 루틴")
        val vm = edit(id)
        vm.addExercises(listOf(benchPress.id, pushUp.id, plank.id))

        val items = repository.itemsOf(id)
        assertEquals(listOf(benchPress.id, pushUp.id, plank.id), items.map { it.exerciseId })
        assertEquals("새로 더한 첫 종목이 펼쳐진다", items.first().id, vm.uiState.value.expandedId)
        assertTrue("목표는 지난 기록으로 채우지 않고 비운다", items.all { it.target == Target.NONE && it.setCount == DEFAULT_SET_COUNT })
        assertNull(vm.uiState.value.numberPad)
    }

    @Test
    fun addingLaterExpandsOnlyTheNewlyAddedOne() = runTest {
        val id = repository.addRoutine("가슴").also { repository.addRoutineExercise(it, benchPress.id, 3) }
        val vm = edit(id)
        vm.addExercises(listOf(pushUp.id))

        assertEquals(repository.itemsOf(id).last().id, vm.uiState.value.expandedId)
    }

    /** 세 종목을 화면을 옮기지 않고 차례로 적는다. 마지막 칸의 "다음"이 함께 더한 다음 종목으로 넘어간다. */
    @Test
    fun threeAddedExercisesAreFilledInOneGoWithNext() = runTest {
        val id = repository.addRoutine("새 루틴")
        val vm = edit(id)
        vm.addExercises(listOf(benchPress.id, pushUp.id, plank.id))
        val (bench, push, hold) = repository.itemsOf(id).map { it.id }

        vm.onSetCountChange(bench, 1)
        vm.onFieldClick(bench, TargetField.WEIGHT)
        vm.type(*digits("60"), NumberPadKey.Next, *digits("8"))
        assertTrue(vm.uiState.value.numberPad!!.isLastField)
        assertTrue(vm.uiState.value.hasNextToFill)
        assertFalse("다음 종목이 남아 있으면 마지막 칸에서도 \"다음\"이다", vm.uiState.value.numberPadSpec!!.isLastField)
        vm.type(NumberPadKey.Next)

        assertEquals(push, vm.uiState.value.expandedId)
        assertEquals("다음 종목의 첫 칸이 열린다", TargetField.REPS, vm.uiState.value.numberPad!!.focused.id)
        vm.type(*digits("15"), NumberPadKey.Next)

        assertEquals(hold, vm.uiState.value.expandedId)
        assertEquals(TargetField.DURATION, vm.uiState.value.numberPad!!.focused.id)
        assertFalse(vm.uiState.value.hasNextToFill)
        assertTrue("마지막 종목의 마지막 칸은 \"완료\"다", vm.uiState.value.numberPadSpec!!.isLastField)
        vm.type(*digits("45"), NumberPadKey.Next)
        assertNull("완료는 숫자판만 닫는다", vm.uiState.value.numberPad)
        vm.onSetCountChange(hold, -1)

        val saved = repository.itemsOf(id)
        assertEquals(listOf(4, 3, 2), saved.map { it.setCount })
        assertEquals(
            listOf(
                Target(weight = Weight.kg(60), repsMin = 8, repsMax = 8),
                Target(repsMin = 15, repsMax = 15),
                Target(durationSeconds = 45),
            ),
            saved.map { it.target },
        )
        assertEquals(saved.map { it.target }, vm.uiState.value.exercises.map { it.target })
    }

    /** 함께 더하지 않은 행을 펼쳐 적으면 마지막 칸의 "다음"은 "완료"이고 숫자판만 닫는다. */
    @Test
    fun anExistingRowIsExpandedByTheButtonAndDoneClosesThePad() = runTest {
        val id = repository.addRoutine("가슴").also {
            repository.addRoutineExercise(it, benchPress.id, 3)
            repository.addRoutineExercise(it, pushUp.id, 3)
        }
        val vm = edit(id)
        val (bench, push) = repository.itemsOf(id).map { it.id }
        assertNull("처음에는 접혀 있다", vm.uiState.value.expandedId)

        vm.onToggleExercise(push)
        assertEquals(push, vm.uiState.value.expandedId)
        vm.onFieldClick(push, TargetField.REPS)
        assertTrue(vm.uiState.value.numberPadSpec!!.isLastField)
        vm.type(*digits("12"), NumberPadKey.Next)

        assertNull(vm.uiState.value.numberPad)
        assertEquals(push, vm.uiState.value.expandedId)
        assertEquals(Target(repsMin = 12, repsMax = 12), repository.itemsOf(id).last().target)
        assertEquals(Target.NONE, repository.itemsOf(id).first().target)

        vm.onToggleExercise(bench)
        assertEquals("다른 행을 펼치면 앞 행은 접힌다", bench, vm.uiState.value.expandedId)
        vm.onToggleExercise(bench)
        assertNull(vm.uiState.value.expandedId)
    }

    @Test
    fun togglingClosesTheNumberPadAndCollapsedRowsIgnoreFieldClicks() = runTest {
        val id = repository.addRoutine("가슴").also {
            repository.addRoutineExercise(it, benchPress.id, 3)
            repository.addRoutineExercise(it, pushUp.id, 3)
        }
        val vm = edit(id)
        val (bench, push) = repository.itemsOf(id).map { it.id }
        vm.onToggleExercise(bench)
        vm.onFieldClick(bench, TargetField.WEIGHT)
        assertEquals(TargetField.WEIGHT, vm.uiState.value.numberPad!!.focused.id)

        vm.onToggleExercise(bench)
        assertNull(vm.uiState.value.numberPad)
        vm.onFieldClick(push, TargetField.REPS)
        assertNull("접힌 행의 칸은 열리지 않는다", vm.uiState.value.numberPad)
    }

    /** 세트 수는 1 아래로 내려가지 않는다(RTN-04). */
    @Test
    fun inlineSetCountStopsAtOne() = runTest {
        val id = repository.addRoutine("가슴").also { repository.addRoutineExercise(it, benchPress.id, 1) }
        val vm = edit(id)
        val bench = repository.itemsOf(id).single().id
        vm.onToggleExercise(bench)
        vm.onSetCountChange(bench, -1)
        assertEquals(1, repository.itemsOf(id).single().setCount)
        assertEquals(1, vm.uiState.value.exercises.single().setCount)
    }

    /** 종목 설정으로 가면 이 화면이 들고 있던 값을 버리고, 종목 설정이 고친 값을 보인다. */
    @Test
    fun openingSettingsDropsTheLocalValueSoChangesThereShowUp() = runTest {
        val id = repository.addRoutine("가슴").also { repository.addRoutineExercise(it, benchPress.id, 3) }
        val vm = edit(id)
        val bench = repository.itemsOf(id).single().id
        vm.onToggleExercise(bench)
        vm.onSetCountChange(bench, 1)

        vm.onOpenExercise(bench)
        repository.updateRoutineExercise(bench, 2, Target(weight = Weight.kg(40)))

        assertEquals(2, vm.uiState.value.exercises.single().setCount)
        assertEquals(Target(weight = Weight.kg(40)), vm.uiState.value.exercises.single().target)
    }
}
