package io.github.zzunsik.nextset.ui.routine

import org.junit.Assert.assertEquals
import org.junit.Test

/** 앞 화면이 붙드는 값의 규칙(#244). 화면에서 보이는 결과는 [NewRoutineFrontScreenTest]가 본다. */
class FrontScreenHoldTest {
    private val hold = FrontScreenHold<String>()
    private var finish: (Long) -> Boolean = { false }

    private fun tap(shown: String, accepted: Boolean = true) =
        hold.create(shown, create = { onCreated -> if (accepted) finish = onCreated; accepted }, open = { true })

    /** 운동을 시작하는 중이면 "새 루틴"을 받지 않는다(#103). 끝날 일이 없으므로 붙들지 않아야 화면이 멈추지 않는다. */
    @Test
    fun tapThatIsNotAcceptedHoldsNothing() {
        tap("앞", accepted = false)
        assertEquals(null, hold.held)
    }

    @Test
    fun secondTapWhileSavingKeepsTheFirstValueAndIsStillReleased() {
        tap("앞")
        tap("새 루틴이 든 값", accepted = false)
        assertEquals("앞", hold.held)
        finish(7)
        tap("새 루틴이 든 값", accepted = false)
        hold.release(7)
        assertEquals(null, hold.held)
    }

    /** 바로 돌아와 다시 눌렀다. 앞서 만든 루틴의 뒷정리가 늦게 끝나도 새로 만드는 동안의 값을 놓지 않는다. */
    @Test
    fun releaseOfAnEarlierRoutineDoesNotEndTheNextOne() {
        tap("앞")
        finish(7)
        tap("앞서 만든 루틴이 든 값")
        hold.release(7)
        assertEquals("앞", hold.held)
        finish(8)
        hold.release(8)
        assertEquals(null, hold.held)
    }
}
