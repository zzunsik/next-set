package io.github.zzunsik.nextset.rest

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import io.github.zzunsik.nextset.domain.rest.SetTimerEngine
import kotlin.concurrent.thread
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 서비스 시작을 거절당한 것은 그 시작에만 쓴다(#231). 다음 타이머의 첫 신호는 다시 서비스를 기다린다.
 * 신호 스레드가 끼어드는 순서를 테스트가 정하고, 시계는 가상 시간이다. 앱은 화면에 없다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SetTimerStartRefusedTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    /** 서비스 시작 요청을 받는 시스템. 요청마다 [onStart]를 부르고, 거절은 예외로 알린다. */
    private class FakeSystem(base: Context) : ContextWrapper(base) {
        var onStart: () -> Unit = {}
        override fun startForegroundService(service: Intent): ComponentName? {
            onStart()
            return service.component
        }
    }

    /** 안드로이드의 바깥 일을 그대로 쓰고, 신호는 난 시각만 적는다. */
    private class RecordingEffects(private val scope: TestScope, private val android: SetTimerEffects) : SetTimerEffects by android {
        val cues = mutableListOf<Pair<Long, SetTimerCue>>()

        /** 타이머가 시작된 뒤, 서비스를 띄우기 전에 끼어들 일. */
        var beforeService: () -> Unit = {}

        override fun startService() {
            beforeService()
            android.startService()
        }

        override fun signal(cue: SetTimerCue) { cues += scope.currentTime to cue }
        override fun released() = Unit
    }

    private val system = FakeSystem(app)

    private fun refuse(): Nothing = throw IllegalStateException("지어낸 거절")

    private fun TestScope.effects() = RecordingEffects(this, AndroidSetTimerEffects(system))

    private fun TestScope.controller(effects: SetTimerEffects) =
        SetTimerController(SetTimerEngine { testScheduler.currentTime }, backgroundScope, effects) { null }.also { runCurrent() }

    private fun SetTimerController.startThreeSeconds(setId: Long) = start(workoutId = 1, setId = setId, seconds = 3, alertSeconds = 0)

    /** 한 번 거절당하고 멈춘 타이머. 다음 시작부터는 서비스를 띄우기 전에 신호 스레드가 먼저 돈다. */
    private fun TestScope.refusedOnce(effects: RecordingEffects): SetTimerController {
        val timer = controller(effects)
        system.onStart = ::refuse
        timer.startThreeSeconds(setId = 10)
        runCurrent()
        assertEquals("거절당하면 기다리지 않는다", listOf(currentTime to SetTimerCue.COUNTDOWN), effects.cues)
        timer.stop()
        runCurrent()
        effects.cues.clear()
        system.onStart = {}
        effects.beforeService = {
            runCurrent()
            assertEquals("앞의 거절을 읽고 첫 신호를 냈다", emptyList<Pair<Long, SetTimerCue>>(), effects.cues)
        }
        return timer
    }

    @Test
    fun theNextTimerWaitsUntilTheLimitAndStaysOnTime() = runTest {
        val effects = effects()
        refusedOnce(effects).startThreeSeconds(setId = 11)
        val startedAt = currentTime
        advanceTimeBy(4_000)

        assertEquals(
            listOf(700L to SetTimerCue.COUNTDOWN, 1_000L to SetTimerCue.COUNTDOWN, 2_000L to SetTimerCue.COUNTDOWN, 3_000L to SetTimerCue.END),
            effects.cues.map { (at, cue) -> at - startedAt to cue },
        )
    }

    @Test
    fun theNextTimerSignalsWhenTheServiceIsForeground() = runTest {
        val effects = effects()
        refusedOnce(effects).startThreeSeconds(setId = 11)
        val startedAt = currentTime
        advanceTimeBy(200)
        runCurrent()
        assertEquals("서비스가 뜨기 전에 첫 신호가 났다", emptyList<Pair<Long, SetTimerCue>>(), effects.cues)

        // 서비스는 앱의 타이머를 본다. 스스로 멈추지 않게 휴식을 하나 둔다.
        val rest = (app as NextSetApplication).container.restTimer
        rest.start(workoutId = 1, setId = 10, seconds = 60)
        val service = Robolectric.buildService(RestTimerService::class.java).create().startCommand(0, 1)
        runCurrent()
        assertEquals(listOf(startedAt + 200 to SetTimerCue.COUNTDOWN), effects.cues)
        rest.cancel()
        service.destroy()
    }

    @Test
    fun theNextTimerDoesNotWaitWhenRefusedAgain() = runTest {
        val effects = effects()
        val timer = refusedOnce(effects)
        system.onStart = ::refuse
        timer.startThreeSeconds(setId = 11)
        runCurrent()
        assertEquals(listOf(currentTime to SetTimerCue.COUNTDOWN), effects.cues)
    }

    /** 알림 버튼은 여러 스레드에서 온다. 앞 시작이 시스템의 답을 기다리는 사이 다음 시작이 들어오고, 그 뒤에 앞의 것이 거절된다. */
    @Test
    fun aLateRefusalDoesNotReachTheNextTimer() = runTest {
        val effects = effects()
        val timer = controller(effects)
        lateinit var next: Thread
        system.onStart = {
            system.onStart = {}
            next = thread { timer.startThreeSeconds(setId = 11) }
            // 다음 시작이 끝났거나, 앞 시작이 끝나기를 기다리며 멈출 때까지 둔다.
            while (next.state != Thread.State.TERMINATED && next.state != Thread.State.BLOCKED) Thread.yield()
            refuse()
        }
        timer.startThreeSeconds(setId = 10)
        next.join()
        runCurrent()

        assertEquals(11L, timer.state.value?.setId)
        assertEquals("앞 시작의 거절을 읽고 첫 신호를 냈다", emptyList<Pair<Long, SetTimerCue>>(), effects.cues)
        advanceTimeBy(701)
        assertEquals("서비스가 뜨지 않으면 0.7초에 난다", listOf(700L to SetTimerCue.COUNTDOWN), effects.cues)
    }
}
