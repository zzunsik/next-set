package io.github.zzunsik.nextset.ui.routine

import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import io.github.zzunsik.nextset.ui.settings.FakeSettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 루틴 편집과 종목 설정이 화면을 닫아 달라고 하는 때와 거두는 때(#244, #246). */
class RoutineEditCloseRequestTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val repository = FakeRoutineRepository()

    /** 나가기를 마친 뒤 화면이 닫기 전에 다른 화면을 열었으면 나가지 않은 것이다. */
    @Test
    fun openingAnotherScreenWithdrawsTheRequest() = runTest {
        val edit = RoutineEditViewModel(repository, repository.addRoutine("가슴"), isNew = false, newRoutineName = "새 루틴")
        edit.leave()
        assertEquals("닫아 달라고 했다", true, edit.closeRequest.value.value)
        edit.onOpened()
        assertEquals("요청을 거뒀다", false, edit.closeRequest.value.value)
    }

    /** 지우기와 빼기가 [gate]를 기다리는 저장소. */
    private val gate = CompletableDeferred<Unit>()
    private val slow = object : RoutineRepository by repository {
        override suspend fun deleteRoutine(id: Long) {
            gate.await()
            repository.deleteRoutine(id)
        }

        override suspend fun removeRoutineExercise(routineExerciseId: Long) {
            gate.await()
            repository.removeRoutineExercise(routineExerciseId)
        }
    }

    /** 지우기를 기다리는 사이 편집이 스택에서 빠졌다. 같은 ViewModel을 이어 쓰는 화면을 닫지 않는다. */
    @Test
    fun lateDeleteOfAClosedEditorAsksNothing() = runTest {
        val edit = RoutineEditViewModel(slow, repository.addRoutine("가슴"), isNew = false, newRoutineName = "새 루틴")
        edit.delete()
        edit.closeRequest.onClosed()
        gate.complete(Unit)
        assertEquals("루틴은 지웠다", 0, repository.routines.value.size)
        assertEquals("닫아 달라고 하지 않는다", false, edit.closeRequest.value.value)
    }

    /** 빼기를 기다리는 사이 종목 설정이 스택에서 빠졌다. 닫아 달라고 하지 않지만 뺀 종목은 넘긴다. */
    @Test
    fun lateRemovalOfClosedSettingsAsksNothingButHandsOverTheExercise() = runTest {
        val routineId = repository.addRoutine("가슴")
        val exerciseId = repository.exercises.exercises.value.first().id
        val itemId = repository.addRoutineExercise(routineId, exerciseId, 3)
        val settings = RoutineExerciseViewModel(slow, repository.exercises, FakeSettingsRepository(), routineId, itemId)
        settings.remove()
        settings.closeRequest.onClosed()
        gate.complete(Unit)
        assertEquals("종목은 뺐다", 0, repository.itemsOf(routineId).size)
        assertEquals("닫아 달라고 하지 않는다", false, settings.closeRequest.value.value)
        assertEquals("뺀 종목을 넘겼다", exerciseId, settings.removedExercises.take(routineId)?.exerciseId)
    }
}
