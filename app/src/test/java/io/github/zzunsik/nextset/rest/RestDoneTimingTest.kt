package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.RestTimerEngine
import io.github.zzunsik.nextset.domain.rest.RestTimerState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 휴식 끝 알림을 띄우고 지우는 때(#171 C·D). 바깥 일은 기록만 하는 가짜다. 시계는 가상 시간이다. */
@OptIn(ExperimentalCoroutinesApi::class)
class RestDoneTimingTest {
    private class FakeEffects : RestTimerEffects {
        val log = mutableListOf<String>()
        var posted: RestTimerState? = null
        override fun startService() { log += "service" }
        override fun signal(cue: RestCue) { log += "signal:$cue" }
        override fun postDone(state: RestTimerState) { log += "done"; posted = state }
        override fun cancelDone() { log += "cancelDone" }
        override fun cancelFinished() { log += "cancelFinished" }
        override fun released() { log += "released" }
        override fun save(state: RestTimerState?) = Unit
        override fun load(): RestTimerState? = null
    }

    private fun TestScope.controller(effects: FakeEffects) =
        RestTimerController(RestTimerEngine { testScheduler.currentTime }, backgroundScope, effects).also { runCurrent() }

    @Test
    fun skippingFromTheNotificationLeavesTheDoneNoticeWithoutASignal() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.onAppHidden()
        timer.start(workoutId = 1, setId = 10, seconds = 60)
        advanceTimeBy(5_000)
        runCurrent()
        effects.log.clear()

        timer.skipFromNotification()
        runCurrent()

        assertEquals(listOf("done", "released"), effects.log)
        assertEquals("끝 알림은 건너뛴 휴식의 세트로 만든다", 10L, effects.posted!!.setId)
        assertNull(timer.state.value)
        advanceTimeBy(60_000)
        runCurrent()
        assertFalse("건너뛴 뒤에는 신호가 없다", effects.log.any { it.startsWith("signal") })
    }

    @Test
    fun skippingFromTheShadeOverTheAppPostsNothing() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.onAppVisible(serviceRunning = true)
        timer.start(1, 10, 60)
        runCurrent()

        timer.skipFromNotification()
        runCurrent()

        assertFalse("앱이 보이면 띄우지 않는다", effects.log.contains("done"))
        assertNull(timer.state.value)
    }

    @Test
    fun skippingInTheAppPostsNothing() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.onAppHidden()
        timer.start(1, 10, 60)
        runCurrent()

        timer.skip()
        runCurrent()

        assertFalse(effects.log.contains("done"))
    }

    @Test
    fun finishedNoticeGoesWhenTheAppAppearsButNotWhenRestIsCleared() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.onAppHidden()
        // 알림에서 운동을 끝내면 백 스택의 운동 화면이 휴식을 정리한다. 그때 "운동 완료"는 남아야 한다.
        timer.cancel()
        assertFalse(effects.log.contains("cancelFinished"))
        // 다음 운동을 하려면 앱을 연다. 그때 지워 다음 운동의 끝 알림과 한 묶음으로 접히지 않게 한다.
        timer.onAppVisible(serviceRunning = false)
        assertTrue("앱을 열면 운동 완료도 지운다", effects.log.contains("cancelFinished"))
    }

    @Test
    fun doneNoticeStaysUntilTheNextSetOrTheApp() = runTest {
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.onAppHidden()
        timer.start(1, 10, 30)
        advanceTimeBy(31_000)
        runCurrent()
        assertTrue(effects.log.contains("done"))
        effects.log.clear()

        // 5분 뒤 지우던 것은 알림의 setTimeoutAfter였다. 그것은 RestDoneNotificationTest와 RestNotificationsTest의 timeoutAfter 검증이 막는다.
        timer.start(1, 11, 30)
        assertEquals("다음 세트를 완료해 휴식이 시작되면 지운다", "cancelDone", effects.log.first())
        effects.log.clear()
        timer.onAppVisible(serviceRunning = true)
        assertTrue("앱을 열면 지운다", effects.log.contains("cancelDone"))
        effects.log.clear()
        timer.cancel()
        assertTrue("운동을 끝내거나 버리면 지운다", effects.log.contains("cancelDone"))
    }

    @Test
    fun screenOffWithTheAppOpenCountsAsHidden() = runTest {
        // 화면이 꺼지면 액티비티의 onStop이 불려 onAppHidden이 된다. 그때 끝나면 끝 알림이 뜬다.
        val effects = FakeEffects()
        val timer = controller(effects)
        timer.onAppVisible(serviceRunning = false)
        assertTrue(timer.isAppVisible)
        timer.start(1, 10, 15)
        timer.onAppHidden()
        assertFalse(timer.isAppVisible)
        advanceTimeBy(16_000)
        runCurrent()
        assertTrue(effects.log.contains("done"))
    }
}
