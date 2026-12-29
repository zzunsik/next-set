package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.RestTimerEngine
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import java.util.Collections
import kotlin.concurrent.thread
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 휴식이 0이 되는 순간에 다른 일이 겹쳐도 앞 휴식의 끝 알림이 남지 않는다(#225). */
@OptIn(ExperimentalCoroutinesApi::class)
class RestDoneRaceTest {
    private class FakeEffects : RestTimerEffects {
        val log: MutableList<String> = Collections.synchronizedList(mutableListOf())
        var duringEndSignal: () -> Unit = {}
        var duringPost: () -> Unit = {}

        /** 끝 알림이 지금 떠 있는가. 올리고 지운 순서대로 바뀐다. */
        @Volatile
        var doneShown = false

        override fun startService() { log += "service" }
        override fun signal(cue: RestCue) { if (cue == RestCue.END) duringEndSignal() }
        override fun postDone(state: RestTimerState) {
            duringPost()
            log += "done:${state.setId}"
            doneShown = true
        }
        override fun cancelDone() { doneShown = false }
        override fun released() = Unit
        override fun save(state: RestTimerState?) = Unit
        override fun load(): RestTimerState? = null
    }

    private fun TestScope.controller(effects: FakeEffects) =
        RestTimerController(RestTimerEngine { testScheduler.currentTime }, backgroundScope, effects).also { runCurrent() }

    private fun TestScope.finishRest(timer: RestTimerController) {
        timer.start(workoutId = 1, setId = 10, seconds = 15)
        advanceTimeBy(15_000)
        runCurrent()
    }

    @Test
    fun aRestStartedDuringTheEndSignalKeepsTheOldDoneNoticeAway() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        effects.duringEndSignal = {
            effects.duringEndSignal = {}
            timer.start(workoutId = 1, setId = 11, seconds = 60)
        }
        finishRest(timer)

        assertEquals("새 휴식이 돈다", 11L, timer.state.value?.setId)
        assertFalse("앞 휴식의 끝 알림이 새 휴식과 함께 떴다", effects.doneShown)

        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("새 휴식의 끝 알림은 뜬다", "done:11", effects.log.last())
    }

    @Test
    fun aRestCancelledDuringTheEndSignalPostsNoDoneNotice() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        effects.duringEndSignal = { timer.cancel() }
        finishRest(timer)

        assertFalse("정리한 휴식의 끝 알림이 떴다", effects.doneShown)
    }

    /** 올려도 되는지 본 뒤 실제로 올리기 전에 끼어드는 경우다. 끼어든 쪽이 올린 알림을 지워야 한다. */
    @Test
    fun nothingSlipsInBetweenTheCheckAndThePost() {
        val interruptions = mapOf<String, (RestTimerController) -> Unit>(
            "새 휴식" to { it.start(workoutId = 1, setId = 11, seconds = 60) },
            "휴식 정리" to { it.cancel() },
            "앱이 화면에 나옴" to { it.onAppVisible(serviceRunning = true) },
        )
        for ((name, interrupt) in interruptions) runTest {
            val effects = FakeEffects()
            val timer = controller(effects)
            var other: Thread? = null
            effects.duringPost = {
                // 다른 스레드가 끼어들 시간을 준다. 기다리게 만들어 두었으면 이 안에 끝나지 않는다.
                other = thread { interrupt(timer) }.also { it.join(300) }
            }
            finishRest(timer)
            other!!.join()

            assertFalse("$name 뒤에 앞 휴식의 끝 알림이 남았다", effects.doneShown)
        }
    }

    /** 알림의 '건너뛰기'와 새 휴식이 겹쳐도 새 휴식을 지우지 않는다. */
    @Test
    fun skippingFromTheNotificationNeverDropsTheNextRest() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.start(workoutId = 1, setId = 10, seconds = 60)
        var other: Thread? = null
        effects.duringPost = { other = thread { timer.start(workoutId = 1, setId = 11, seconds = 60) }.also { it.join(300) } }

        timer.skipFromNotification()
        other!!.join()

        assertEquals(11L, timer.state.value?.setId)
        assertFalse(effects.doneShown)
    }
}
