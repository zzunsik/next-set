package io.github.zzunsik.nextset.ui.routine

import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 나가기를 마친 뒤 화면이 닫기 전에 다른 화면을 열었으면 나가지 않은 것이다(#244, #246). */
class RoutineEditCloseRequestTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val repository = FakeRoutineRepository()

    @Test
    fun openingAnotherScreenWithdrawsTheRequest() = runTest {
        val edit = RoutineEditViewModel(repository, repository.addRoutine("가슴"), isNew = false, newRoutineName = "새 루틴")
        edit.leave()
        assertEquals("닫아 달라고 했다", Unit, edit.closeRequest.value.value)
        edit.onOpened()
        assertEquals("요청을 거뒀다", null, edit.closeRequest.value.value)
    }
}
