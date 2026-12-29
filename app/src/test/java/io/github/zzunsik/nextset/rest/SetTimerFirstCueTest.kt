package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import io.github.zzunsik.nextset.domain.rest.SetTimerEngine
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** 첫 신호가 서비스를 기다려도 카운트다운과 끝 시각은 밀리지 않는다(#206). 시계는 가상 시간이다. */
@OptIn(ExperimentalCoroutinesApi::class)
class SetTimerFirstCueTest {
    private class FakeEffects(private val scope: TestScope, private val awaitReady: suspend () -> Unit) : SetTimerEffects {
        val cues = mutableListOf<Pair<Long, SetTimerCue>>()
        override fun startService() = Unit
        override suspend fun awaitReadyToSignal() = awaitReady()
        override fun signal(cue: SetTimerCue) { cues += scope.currentTime to cue }
        override fun released() = Unit
    }

    private fun TestScope.controller(effects: FakeEffects) =
        SetTimerController(SetTimerEngine { testScheduler.currentTime }, backgroundScope, effects) {
            SetTimerFinished(it.workoutId, it.setId, "테스트 플랭크", isNewRecord = false)
        }.also { runCurrent() }

    private fun TestScope.run(seconds: Int, awaitReady: suspend () -> Unit): List<Pair<Long, SetTimerCue>> {
        val effects = FakeEffects(this, awaitReady)
        controller(effects).start(workoutId = 1, setId = 10, seconds = seconds, alertSeconds = 10)
        advanceTimeBy(seconds * 1000L + 1_000)
        runCurrent()
        return effects.cues
    }

    @Test
    fun onlyTheFirstCueMovesWhenTheServiceIsLate() = runTest {
        val cues = run(seconds = 3) { delay(200) }
        assertEquals(
            listOf(200L to SetTimerCue.COUNTDOWN, 1_000L to SetTimerCue.COUNTDOWN, 2_000L to SetTimerCue.COUNTDOWN, 3_000L to SetTimerCue.END),
            cues,
        )
    }

    @Test
    fun theTimerRunsOnTimeWithoutTheService() = runTest {
        val cues = run(seconds = 2) { awaitCancellation() }
        assertEquals(listOf(700L to SetTimerCue.COUNTDOWN, 1_000L to SetTimerCue.COUNTDOWN, 2_000L to SetTimerCue.END), cues)
    }

    @Test
    fun laterCuesNeverWait() = runTest {
        val cues = run(seconds = 6) { awaitCancellation() }
        assertEquals(List(5) { (it + 1) * 1000L to SetTimerCue.COUNTDOWN } + (6_000L to SetTimerCue.END), cues)
    }

    @Test
    fun stoppingWhileWaitingDropsTheFirstCue() = runTest {
        val effects = FakeEffects(this) { delay(200) }
        val timer = controller(effects)
        timer.start(workoutId = 1, setId = 10, seconds = 3, alertSeconds = 10)
        advanceTimeBy(100)
        timer.stop()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(emptyList<Pair<Long, SetTimerCue>>(), effects.cues)
    }
}
