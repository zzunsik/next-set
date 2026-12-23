package io.github.zzunsik.nextset.domain.rest

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 세트 타이머의 신호 시각(LOG-18, LOG-19). 가짜 시계로 돌린다. 시각은 타이머를 시작한 순간을 0으로 한 밀리초다. */
@OptIn(ExperimentalCoroutinesApi::class)
class SetTimerEngineTest {
    private data class Fired(val atMillis: Long, val cue: SetTimerCue)

    private class Harness(val scope: TestScope) {
        val engine = SetTimerEngine { scope.testScheduler.currentTime }
        val fired = mutableListOf<Fired>()
        val finished = mutableListOf<SetTimerState>()

        fun run() {
            scope.backgroundScope.launch {
                engine.runCues(
                    signal = { fired += Fired(scope.testScheduler.currentTime, it) },
                    onFinished = { finished += it },
                )
            }
            scope.runCurrent()
        }
    }

    private fun harness(scope: TestScope) = Harness(scope).also { it.run() }

    @Test
    fun alertOnceAtTheChosenSecondsAndEndAtZero() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 10)
        advanceTimeBy(61_000)
        runCurrent()

        assertEquals(listOf(Fired(50_000, SetTimerCue.ALERT), Fired(60_000, SetTimerCue.END)), h.fired)
        assertEquals(listOf(10L), h.finished.map { it.setId })
        assertTrue(h.finished.single().finished)
        assertNull(h.engine.state.value)
    }

    @Test
    fun onlyTheEndWithoutAlert() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 10, alertSeconds = null)
        advanceTimeBy(11_000)
        runCurrent()

        assertEquals(listOf(Fired(10_000, SetTimerCue.END)), h.fired)
    }

    @Test
    fun stoppingReturnsTheStateAndSignalsNothing() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 10)
        advanceTimeBy(20_000)
        runCurrent()
        val stopped = h.engine.stop()
        advanceTimeBy(60_000)
        runCurrent()

        assertEquals(40_000L, stopped!!.remainingMillis(20_000))
        assertEquals(emptyList<Fired>(), h.fired)
        assertEquals(emptyList<SetTimerState>(), h.finished)
        assertNull(h.engine.stop())
    }

    @Test
    fun startingAnotherSetReplacesTheTimer() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 10)
        advanceTimeBy(5_000)
        runCurrent()
        h.engine.start(workoutId = 1, setId = 11, seconds = 20, alertSeconds = 10)
        advanceTimeBy(30_000)
        runCurrent()

        assertEquals(listOf(Fired(15_000, SetTimerCue.ALERT), Fired(25_000, SetTimerCue.END)), h.fired)
        assertEquals(listOf(11L), h.finished.map { it.setId })
    }

    @Test
    fun stopForAnotherSetKeepsTheTimer() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 30, alertSeconds = null)
        h.engine.stopForSet(11)
        assertEquals(10L, h.engine.state.value?.setId)
        h.engine.stopForSet(10)
        assertNull(h.engine.state.value)
    }

    @Test
    fun cancelSignalsNothing() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 30, alertSeconds = 10)
        h.engine.cancel()
        advanceTimeBy(40_000)
        runCurrent()
        assertEquals(emptyList<Fired>(), h.fired)
    }
}
