package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.rest.RestTimerEngine
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import io.github.zzunsik.nextset.domain.rest.SetTimerEngine
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 세트 타이머의 끝 소리(LOG-19, #207). 카운트다운의 비프와 같은 음이 끊기지 않고 약 1초 난다. */
class SetTimerEndToneTest {
    private val pcm = SetTimerEndTone.pcm

    /** 10ms. 400Hz와 1200Hz의 주기가 모두 딱 떨어지는 길이다. */
    private val window = EndSound.SAMPLE_RATE / 100

    /** 앞뒤로 여닫는 구간을 뺀 가운데. */
    private val middle = pcm.toList().subList(window, pcm.size - window)

    @Test
    fun lastsAboutOneSecond() {
        assertEquals(1_000.0, pcm.size * 1000.0 / EndSound.SAMPLE_RATE, 50.0)
        assertEquals(pcm.size * 1000.0 / EndSound.SAMPLE_RATE, SetTimerEndTone.durationMillis.toDouble(), 1.0)
    }

    @Test
    fun hasOnlyTheTwoFrequenciesOfTheCountdownBeep() {
        val low = amplitude(400.0)
        val high = amplitude(1200.0)
        assertEquals("두 주파수의 크기가 같다", 1.0, low / high, 0.01)
        val total = middle.sumOf { it.toDouble() * it } / middle.size
        assertEquals("다른 주파수가 없다", 1.0, (low * low + high * high) / 2 / total, 0.001)
    }

    @Test
    fun neverPausesOrChangesLoudness() {
        val loudness = middle.chunked(window).map { part -> sqrt(part.sumOf { it.toDouble() * it } / part.size) }
        assertTrue("가장 작은 곳 ${loudness.min()}", loudness.min() > 0.3 * Short.MAX_VALUE)
        assertEquals(1.0, loudness.min() / loudness.max(), 0.01)
    }

    @Test
    fun isAsLoudAsTheRestEndAndOpensAndClosesSoftly() {
        assertEquals(peak(EndChime.pcm.toList()), peak(pcm.toList()), 0.01 * Short.MAX_VALUE)
        // 처음과 끝은 0에서 시작하고 끝나며 1ms 안에는 아직 작아 딸깍 소리가 없다.
        val edge = EndSound.SAMPLE_RATE / 1000
        assertTrue(abs(pcm.first().toInt()) < 100)
        assertTrue(abs(pcm.last().toInt()) < 100)
        assertTrue(peak(pcm.take(edge)) < 0.15 * Short.MAX_VALUE)
        assertTrue(peak(pcm.takeLast(edge)) < 0.15 * Short.MAX_VALUE)
    }

    /** 세트가 끝나며 휴식이 바로 시작되면 소리가 나는 동안 서비스가 한 번도 멈추지 않는다(Android 17의 백그라운드 소리 제한). */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theServiceStaysThroughTheToneWhenARestFollows() = runTest {
        val rest = RestTimerEngine { testScheduler.currentTime }
        var endedAt = -1L
        val effects = object : SetTimerEffects {
            override fun startService() = Unit
            override fun signal(cue: SetTimerCue) {
                if (cue == SetTimerCue.END) endedAt = testScheduler.currentTime
            }
            override fun released() = Unit
        }
        val timer = SetTimerController(SetTimerEngine { testScheduler.currentTime }, backgroundScope, effects) { done ->
            rest.start(done.workoutId, done.setId, 60)
            SetTimerFinished(done.workoutId, done.setId, "테스트 플랭크", isNewRecord = false)
        }
        runCurrent()
        timer.start(workoutId = 1, setId = 10, seconds = 20, alertSeconds = 10)
        val needed = mutableListOf<Boolean>()
        backgroundScope.launch { combine(rest.state, timer.state, ::restServiceNeeded).collect { needed += it } }
        advanceTimeBy(20_000L + SetTimerEndTone.durationMillis)
        runCurrent()

        assertEquals(20_000L, endedAt)
        assertEquals(null, timer.state.value)
        assertTrue("$needed", needed.isNotEmpty() && needed.all { it })
    }

    private fun peak(samples: List<Short>): Double = samples.maxOf { abs(it.toInt()) }.toDouble()

    /** [middle]에 든 [hz] 성분의 진폭. */
    private fun amplitude(hz: Double): Double {
        val angle = 2 * PI * hz / EndSound.SAMPLE_RATE
        val real = middle.withIndex().sumOf { (i, value) -> value * cos(angle * i) }
        val imaginary = middle.withIndex().sumOf { (i, value) -> value * sin(angle * i) }
        return 2 * hypot(real, imaginary) / middle.size
    }
}
