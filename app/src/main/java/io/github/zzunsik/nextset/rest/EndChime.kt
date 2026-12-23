package io.github.zzunsik.nextset.rest

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 끝 신호의 소리(#155). 앱이 PCM을 직접 만든다. 효과음 파일을 싣지 않는다(docs/rest-timer.md "소리").
 *
 * 높아지는 짧은 소리 셋(미·솔·도)을 두 번 낸다. 앞의 신호(짧은 비프 하나)보다 길고, 사람 귀가 잘 듣는 1~2kHz 대역에
 * 배음을 조금 섞어 음악이나 소음 속에서도 들리게 했다(이 PR의 판단, 실기기에서 들어 보고 고친다).
 */
object EndChime {
    const val SAMPLE_RATE = 44_100

    /** 소리 한 마디: 주파수(Hz, 0이면 쉼)와 길이(ms). */
    data class Note(val hz: Double, val millis: Int)

    private val phrase = listOf(
        Note(1318.5, 160), Note(0.0, 50),
        Note(1568.0, 160), Note(0.0, 50),
        Note(2093.0, 260), Note(0.0, 200),
    )

    /** 두 번 되풀이한 전체 악보. */
    val notes: List<Note> = phrase + phrase

    /** 전체 길이(ms). */
    val durationMillis: Int = notes.sumOf { it.millis }

    /** 가장 큰 진폭(16비트 최대값에 대한 비율). 끝이 잘리는 소리(클리핑)가 나지 않게 1보다 조금 작다. */
    const val PEAK = 0.9

    /** 소리 앞뒤를 부드럽게 여닫는 길이(ms). 딸깍 소리를 막는다. */
    private const val FADE_MILLIS = 8

    /** 16비트 모노 PCM. */
    val pcm: ShortArray by lazy { render() }

    private fun render(): ShortArray {
        val wave = DoubleArray(notes.sumOf { samples(it.millis) })
        var offset = 0
        for (note in notes) {
            val count = samples(note.millis)
            if (note.hz > 0) {
                val fade = samples(FADE_MILLIS)
                for (i in 0 until count) {
                    val t = i.toDouble() / SAMPLE_RATE
                    // 기음에 3배음을 조금 섞는다.
                    val value = 0.85 * sin(2 * PI * note.hz * t) + 0.15 * sin(2 * PI * note.hz * 3 * t)
                    val envelope = min(1.0, min(i.toDouble() / fade, (count - 1 - i).toDouble() / fade))
                    wave[offset + i] = value * envelope
                }
            }
            offset += count
        }
        // 가장 큰 값이 [PEAK]가 되도록 키운다.
        val scale = PEAK * Short.MAX_VALUE / wave.maxOf { abs(it) }
        return ShortArray(wave.size) { (wave[it] * scale).roundToInt().toShort() }
    }

    private fun samples(millis: Int) = SAMPLE_RATE * millis / 1000
}
