package io.github.zzunsik.nextset.rest

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 휴식과 세트 타이머가 신호로 내는 소리(REST-04, LOG-19). 두 타이머가 같은 소리를 쓴다.
 *
 * 모두 "톡" 치며 시작해 서서히 사라지는 한 음이다(#207, 소유자가 후보를 듣고 정했다). 기본음 [hz]에 그 네 배 높이의
 * "톡"을 작게 섞고, "톡"은 기본음보다 훨씬 빨리 사라진다. 효과음 파일을 싣지 않고 앱이 PCM을 만든다
 * (docs/rest-timer.md "타이머 소리").
 *
 * @property hz 기본음(Hz).
 * @property decaySeconds 기본음의 감쇠. 이만큼 지날 때마다 크기가 1/e이 된다.
 * @property durationMillis 전체 길이(ms).
 * @property closingMillis 끝에서 0으로 닫는 길이(ms).
 */
enum class TimerTone(val hz: Double, val decaySeconds: Double, val durationMillis: Int, val closingMillis: Int) {
    /** 휴식의 10초 전, 세트 타이머의 남은 시간 알림. */
    WARNING(hz = 1568.0, decaySeconds = 0.2, durationMillis = 700, closingMillis = 233),

    /** 5초 전부터 1초마다. */
    COUNTDOWN(hz = 1568.0, decaySeconds = 0.06, durationMillis = 140, closingMillis = 46),

    /** 끝나는 순간. */
    END(hz = 2093.0, decaySeconds = 0.36, durationMillis = 1_300, closingMillis = 350),
    ;

    /** [SAMPLE_RATE]의 16비트 모노 PCM. */
    val pcm: ShortArray by lazy {
        val opening = samples(OPENING_MILLIS)
        val closing = samples(closingMillis)
        val count = samples(durationMillis)
        val wave = DoubleArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val tone = sin(2 * PI * hz * t) * exp(-t / decaySeconds)
            val tap = TAP_LEVEL * sin(2 * PI * TAP_RATIO * hz * t) * exp(-t / TAP_DECAY_SECONDS)
            (tone + tap) * min(fade(i, opening), fade(count - 1 - i, closing))
        }
        val scale = PEAK * Short.MAX_VALUE / wave.maxOf { abs(it) }
        ShortArray(count) { (wave[it] * scale).roundToInt().toShort() }
    }

    companion object {
        const val SAMPLE_RATE = 44_100

        /** 가장 큰 진폭(16비트 최대값에 대한 비율). 끝이 잘리는 소리(클리핑)가 나지 않게 1보다 조금 작다. */
        private const val PEAK = 0.9

        /** 앞에서 0부터 여는 길이(ms). 딸깍 소리를 막는다. */
        private const val OPENING_MILLIS = 2

        private const val TAP_RATIO = 4
        private const val TAP_LEVEL = 0.12
        private const val TAP_DECAY_SECONDS = 0.02

        private fun samples(millis: Int) = SAMPLE_RATE * millis / 1000

        /** 소리의 가장자리에서 [distance]번째 표본에 곱할 크기. 코사인 모양으로 0에서 커져 [length]부터 1이다. */
        private fun fade(distance: Int, length: Int): Double =
            if (distance >= length) 1.0 else 0.5 - 0.5 * cos(PI * distance / length)
    }
}
