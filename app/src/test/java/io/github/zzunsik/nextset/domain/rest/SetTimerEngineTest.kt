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
        /** 코루틴 시계보다 앞서 간 시간. 늦게 깨어난 것을 흉내 낸다. */
        var late = 0L
        val engine = SetTimerEngine { scope.testScheduler.currentTime + late }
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

    /** [end]에 끝나는 타이머의 [from]초 전부터 1초마다의 신호와 끝 신호. */
    private fun countdownTo(end: Long, from: Int = 5): List<Fired> =
        (from downTo 1).map { Fired(end - it * 1000L, SetTimerCue.COUNTDOWN) } + Fired(end, SetTimerCue.END)

    private fun harness(scope: TestScope) = Harness(scope).also { it.run() }

    @Test
    fun alertOnceAtTheChosenSecondsAndEndAtZero() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 10)
        advanceTimeBy(61_000)
        runCurrent()

        assertEquals(listOf(Fired(50_000, SetTimerCue.ALERT)) + countdownTo(60_000), h.fired)
        assertEquals(listOf(10L), h.finished.map { it.setId })
        assertTrue(h.finished.single().finished)
        assertNull(h.engine.state.value)
    }

    @Test
    fun onlyTheCountdownAndTheEndWithoutAlert() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 10, alertSeconds = null)
        advanceTimeBy(11_000)
        runCurrent()

        assertEquals(countdownTo(10_000), h.fired)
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

        assertEquals(listOf(Fired(15_000, SetTimerCue.ALERT)) + countdownTo(25_000), h.fired)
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

    @Test
    fun alertAtFiveSecondsBeepsOnceAtFive() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 30, alertSeconds = 5)
        advanceTimeBy(31_000)
        runCurrent()

        assertEquals(countdownTo(30_000), h.fired)
    }

    @Test
    fun aShortSetCountsFromWhatIsLeft() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 3, alertSeconds = null)
        advanceTimeBy(4_000)
        runCurrent()

        assertEquals(countdownTo(3_000, from = 3), h.fired)
    }

    @Test
    fun theFirstBeepOfAShortSetSurvivesASlightlyLateStart() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 3, alertSeconds = null)
        // 시작한 뒤 신호를 세기까지 30ms가 걸렸다.
        h.late = 30
        advanceTimeBy(4_000)
        runCurrent()

        assertEquals(listOf(0L, 970L, 1_970L, 2_970L), h.fired.map { it.atMillis })
        assertEquals(List(3) { SetTimerCue.COUNTDOWN } + SetTimerCue.END, h.fired.map { it.cue })
    }

    @Test
    fun stoppingDuringTheCountdownAndStartingAgainBeepsOncePerSecond() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 30, alertSeconds = 10)
        advanceTimeBy(27_500)
        runCurrent()
        h.engine.stop()
        advanceTimeBy(5_000)
        runCurrent()
        val beforeStop = listOf(20_000L to SetTimerCue.ALERT, 25_000L to SetTimerCue.COUNTDOWN, 26_000L to SetTimerCue.COUNTDOWN, 27_000L to SetTimerCue.COUNTDOWN)
            .map { (at, cue) -> Fired(at, cue) }
        assertEquals(beforeStop, h.fired)

        // 멈추면 지난 시간(28초)이 입력 칸에 들어가고, 다시 시작하면 그 시간부터 새로 센다(LOG-18).
        h.engine.start(workoutId = 1, setId = 10, seconds = 28, alertSeconds = 10)
        advanceTimeBy(29_000)
        runCurrent()
        assertEquals(beforeStop + Fired(50_500, SetTimerCue.ALERT) + countdownTo(60_500), h.fired)
    }

    @Test
    fun wakingLateDropsTheMissedBeepsInsteadOfFiringThemTogether() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 30, alertSeconds = 10)
        advanceTimeBy(19_000)
        runCurrent()
        // 20초에 깨어날 것이 27.5초에 깨어났다. 남은 시간 2.5초라 알림, 5초, 4초는 버리고 3초부터 낸다.
        h.late = 7_500
        advanceTimeBy(5_000)
        runCurrent()

        assertEquals(
            listOf(
                Fired(20_000, SetTimerCue.COUNTDOWN),
                Fired(20_500, SetTimerCue.COUNTDOWN),
                Fired(21_500, SetTimerCue.COUNTDOWN),
                Fired(22_500, SetTimerCue.END),
            ),
            h.fired,
        )
    }

    @Test
    fun wakingAfterTheEndGivesOnlyTheEnd() = runTest {
        val h = harness(this)
        h.engine.start(workoutId = 1, setId = 10, seconds = 30, alertSeconds = 10)
        advanceTimeBy(1_000)
        runCurrent()
        h.late = 60_000
        advanceTimeBy(30_000)
        runCurrent()

        assertEquals(listOf(Fired(20_000, SetTimerCue.END)), h.fired)
        assertEquals(listOf(10L), h.finished.map { it.setId })
    }
}
