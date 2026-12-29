package io.github.zzunsik.nextset.rest

import io.github.zzunsik.nextset.domain.rest.RestTimerEngine
import io.github.zzunsik.nextset.domain.rest.RestTimerRules
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import io.github.zzunsik.nextset.domain.rest.SetTimerEngine
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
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

/** 타이머가 내는 소리의 PCM(REST-04, LOG-19, #207). 기대값은 이슈 #207에서 정한 표의 값이다. */
class TimerToneTest {
    /** 정한 값: 기본음(Hz), 기본음의 감쇠(초), 길이(ms), 끝을 닫는 구간(ms). */
    private class Decided(val tone: TimerTone, val hz: Double, val decay: Double, val millis: Int, val closing: Int)

    private val decided = listOf(
        Decided(TimerTone.WARNING, 1568.0, 0.2, 700, 233),
        Decided(TimerTone.COUNTDOWN, 1568.0, 0.06, 140, 46),
        Decided(TimerTone.END, 2093.0, 0.36, 1_300, 350),
    )

    @Test
    fun eachToneLastsAsLongAsDecided() {
        for (it in decided) {
            assertEquals("${it.tone}", samples(it.millis), it.tone.pcm.size)
            assertEquals("${it.tone}", it.millis, it.tone.durationMillis)
        }
    }

    /** 여닫는 구간 사이의 파형이 사라지는 기본음과 네 배 높이의 "톡"만으로 이뤄지고, 둘의 크기 비가 정한 대로다. */
    @Test
    fun eachToneHasOnlyTheDecayingFundamentalAndTheTap() {
        for (it in decided) {
            val from = samples(2)
            val middle = it.tone.pcm.toList().subList(from, it.tone.pcm.size - samples(it.closing)).map(Short::toDouble)
            fun part(hz: Double, decay: Double, wave: (Double) -> Double) = List(middle.size) { i ->
                val t = (from + i).toDouble() / TimerTone.SAMPLE_RATE
                wave(2 * PI * hz * t) * exp(-t / decay)
            }
            val fundamental = part(it.hz, it.decay, ::sin)
            val tap = part(it.hz * 4, 0.02, ::sin)
            val level = fit(middle, fundamental, tap)
            assertEquals("${it.tone} 톡의 크기", 0.12, level.second / level.first, 0.001)
            val rest = middle.indices.map { i -> middle[i] - level.first * fundamental[i] - level.second * tap[i] }
            assertTrue("${it.tone} 다른 성분 ${rest.maxOf(::abs)}", rest.maxOf(::abs) < 2)
        }
    }

    @Test
    fun eachToneFadesAwayWithoutAPause() {
        for (it in decided) {
            val loudness = it.tone.pcm.toList().chunked(samples(20)).map { part -> sqrt(part.sumOf { v -> v.toDouble() * v } / part.size) }
            loudness.zipWithNext().forEachIndexed { i, (now, next) -> assertTrue("${it.tone} ${i * 20}ms $now → $next", next < now) }
            assertTrue("${it.tone} 끝 ${loudness.last()}", loudness.last() < 0.05 * loudness.first())
        }
    }

    /** 처음과 끝이 0이고 그 둘레에서도 아직 작아 딸깍 소리가 없다. 가장 큰 진폭은 셋이 같다. */
    @Test
    fun eachToneOpensAndClosesSoftlyAtTheSamePeak() {
        for (it in decided) {
            val pcm = it.tone.pcm.toList()
            assertEquals("${it.tone}", 0, pcm.first().toInt())
            assertEquals("${it.tone}", 0, pcm.last().toInt())
            assertTrue("${it.tone} 처음", peak(pcm.take(10)) < 0.05 * Short.MAX_VALUE)
            assertTrue("${it.tone} 끝", peak(pcm.takeLast(samples(1))) < 0.01 * Short.MAX_VALUE)
            assertEquals("${it.tone}", 0.9 * Short.MAX_VALUE, peak(pcm), 1.0)
        }
    }

    /** 10초 전과 카운트다운은 같은 높이지만 길이가 다르고, 끝은 더 높고 더 길다. */
    @Test
    fun theThreeSignalsSoundDifferent() {
        val (warning, countdown, end) = decided.map { it.tone }
        assertTrue(warning.pcm.size >= 3 * countdown.pcm.size)
        assertTrue(end.pcm.size > warning.pcm.size)
        assertEquals(1568.0, pitch(warning), 5.0)
        assertEquals(1568.0, pitch(countdown), 5.0)
        assertEquals(2093.0, pitch(end), 5.0)
    }

    @Test
    fun theEndToneIsLongerThanTheOldBeepAndEndsBeforeTheRestIsCleared() {
        // 예전 끝 소리는 짧은 비프 두 번(약 0.3초)이었다. 지금 소리는 1초를 넘고, 휴식이 지워지기(2초) 전에 끝난다.
        assertTrue(TimerTone.END.durationMillis > 1_000)
        assertTrue(TimerTone.END.durationMillis < RestTimerRules.FINISHED_DISPLAY_MILLIS)
        assertEquals((TimerTone.SAMPLE_RATE * TimerTone.END.durationMillis / 1000).toDouble(), TimerTone.END.pcm.size.toDouble(), TimerTone.SAMPLE_RATE / 100.0)
        val peak = TimerTone.END.pcm.maxOf { abs(it.toInt()) }
        assertTrue("충분히 크다", peak > Short.MAX_VALUE * 0.8)
        assertTrue("잘리지 않는다", peak < Short.MAX_VALUE)
        // 처음과 끝은 0 근처에서 시작하고 끝나 딸깍 소리가 없다.
        assertTrue(abs(TimerTone.END.pcm.first().toInt()) < 100)
        assertTrue(abs(TimerTone.END.pcm.last().toInt()) < 100)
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
        advanceTimeBy(20_000L + TimerTone.END.durationMillis)
        runCurrent()

        assertEquals(20_000L, endedAt)
        assertEquals(null, timer.state.value)
        assertTrue("$needed", needed.isNotEmpty() && needed.all { it })
    }

    private fun samples(millis: Int) = 44_100 * millis / 1000

    private fun peak(samples: List<Short>): Double = samples.maxOf { abs(it.toInt()) }.toDouble()

    /** [wave]에 가장 가까운 `a·x + b·y`의 a와 b(최소제곱). */
    private fun fit(wave: List<Double>, x: List<Double>, y: List<Double>): Pair<Double, Double> {
        fun dot(a: List<Double>, b: List<Double>) = a.indices.sumOf { a[it] * b[it] }
        val (xx, xy, yy) = Triple(dot(x, x), dot(x, y), dot(y, y))
        val (wx, wy) = dot(wave, x) to dot(wave, y)
        val det = xx * yy - xy * xy
        return (wx * yy - wy * xy) / det to (wy * xx - wx * xy) / det
    }

    /** 1~3kHz에서 가장 센 주파수(Hz). "톡"이 사라진 뒤인 60ms부터 100ms까지에서 찾는다. */
    private fun pitch(tone: TimerTone): Double {
        val part = tone.pcm.toList().subList(samples(60), samples(100))
        return (1_000..3_000).maxBy { hz ->
            val angle = 2 * PI * hz / 44_100
            val real = part.withIndex().sumOf { (i, value) -> value * cos(angle * i) }
            val imaginary = part.withIndex().sumOf { (i, value) -> value * sin(angle * i) }
            real * real + imaginary * imaginary
        }.toDouble()
    }
}
