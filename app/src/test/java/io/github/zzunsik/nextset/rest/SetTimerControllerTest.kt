package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import io.github.zzunsik.nextset.domain.rest.SetTimerEngine
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 세트 타이머가 서비스, 신호, 세트 완료를 제때 부르는지(LOG-18, LOG-19). 바깥 일은 기록만 하는 가짜다. */
@OptIn(ExperimentalCoroutinesApi::class)
class SetTimerControllerTest {
    private class FakeEffects : SetTimerEffects {
        val log = mutableListOf<String>()
        override fun startService() { log += "service" }
        override fun signal(cue: SetTimerCue) { log += "signal:$cue" }
        override fun released() { log += "released" }
    }

    /** 5초 전부터 1초마다의 신호. */
    private val countdown = List(5) { "signal:COUNTDOWN" }

    private val completed = mutableListOf<SetTimerState>()

    private fun TestScope.controller(effects: FakeEffects, newRecord: Boolean = false) =
        SetTimerController(SetTimerEngine { testScheduler.currentTime }, backgroundScope, effects) { state ->
            completed += state
            SetTimerFinished(state.workoutId, state.setId, "테스트 플랭크", newRecord)
        }.also { runCurrent() }

    @Test
    fun alertThenEndThenCompletesTheSet() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 10)
        advanceTimeBy(61_000)
        runCurrent()

        assertEquals(listOf("service", "signal:ALERT") + countdown + listOf("signal:END", "released"), effects.log)
        assertEquals(listOf(10L), completed.map { it.setId })
        assertNull(timer.state.value)
    }

    @Test
    fun noAlertWhenTheSetIsNotLongerThanTheAlert() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.start(workoutId = 1, setId = 10, seconds = 10, alertSeconds = 10)
        advanceTimeBy(11_000)
        runCurrent()

        assertEquals(listOf("service") + countdown + listOf("signal:END", "released"), effects.log)
    }

    @Test
    fun noAlertWhenOff() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 0)
        advanceTimeBy(61_000)
        runCurrent()

        assertEquals(listOf("service") + countdown + listOf("signal:END", "released"), effects.log)
    }

    @Test
    fun stopSignalsNothingAndDoesNotComplete() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.start(workoutId = 1, setId = 10, seconds = 60, alertSeconds = 10)
        advanceTimeBy(5_000)
        runCurrent()
        timer.stop()
        advanceTimeBy(60_000)
        runCurrent()

        assertEquals(listOf("service", "released"), effects.log)
        assertEquals(emptyList<SetTimerState>(), completed)
    }

    @Test
    fun finishedCarriesTheNewRecord() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects, newRecord = true)
        val received = mutableListOf<SetTimerFinished>()
        backgroundScope.launch { timer.finished.collect { received += it } }
        runCurrent()
        timer.start(workoutId = 1, setId = 10, seconds = 5, alertSeconds = 10)
        advanceTimeBy(6_000)
        runCurrent()

        assertEquals(listOf(SetTimerFinished(1, 10, "테스트 플랭크", true)), received)
    }

    /** 타이머가 없어져도 서비스는 끝 소리를 기다리며 2초 더 남는다. 그동안 알림이 되살아나지 않으려면 지운 것을 계속 기억해야 한다(#214). */
    @Test
    fun dismissedNotificationStaysHiddenUntilTheNextTimer() = runTest {
        val timer = controller(FakeEffects())
        timer.start(workoutId = 1, setId = 10, seconds = 5, alertSeconds = 0)
        timer.onOngoingDismissed()
        advanceTimeBy(6_000)
        runCurrent()
        assertNull(timer.state.value)
        assertTrue(timer.ongoingDismissed)

        timer.start(workoutId = 1, setId = 11, seconds = 5, alertSeconds = 0)
        assertFalse(timer.ongoingDismissed)
    }
}
