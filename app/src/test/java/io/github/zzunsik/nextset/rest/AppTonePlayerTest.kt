package io.github.zzunsik.nextset.rest

import android.media.AudioAttributes
import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 신호마다 어느 소리를 어느 음량으로 내는지, 타이머가 없어질 때 무엇을 멈추는지(#207, #214). */
@RunWith(RobolectricTestRunner::class)
class AppTonePlayerTest {
    private val log = mutableListOf<String>()
    private val player = AppTonePlayer { tone, usage ->
        val name = when (tone) {
            TimerTone.WARNING -> "10초 전"
            TimerTone.COUNTDOWN -> "카운트다운"
            TimerTone.END -> "끝"
        }
        val volume = when (usage) {
            AudioAttributes.USAGE_MEDIA -> "미디어"
            else -> "용도 $usage"
        }
        log += "$name $volume"
        PlayingSound { log += "멈춤 $name" }
    }

    /** 휴식과 세트 타이머가 같은 소리를 미디어 용도로 낸다. 용도가 음량과 나가는 곳(이어폰, 스피커)을 정한다. */
    @Test
    fun everyCueUsesTheMediaVolume() {
        RestCue.entries.forEach(player::play)
        SetTimerCue.entries.forEach(player::playSetTimer)
        assertEquals(listOf("10초 전 미디어", "카운트다운 미디어", "끝 미디어", "10초 전 미디어", "카운트다운 미디어", "끝 미디어"), log)
    }

    /** 1초마다 이어지는 신호는 앞 소리를 멈추지 않는다. */
    @Test
    fun theNextCueDoesNotStopTheOneBefore() {
        player.play(RestCue.WARNING)
        player.play(RestCue.COUNTDOWN)
        player.play(RestCue.COUNTDOWN)
        assertEquals(listOf("10초 전 미디어", "카운트다운 미디어", "카운트다운 미디어"), log)
    }

    @Test
    fun releaseStopsTheShortSoundOnceAndTheNextCueStillPlays() {
        player.play(RestCue.WARNING)
        player.release()
        player.release()
        player.play(RestCue.WARNING)
        assertEquals(listOf("10초 전 미디어", "멈춤 10초 전", "10초 전 미디어"), log)
    }

    /** 세트 타이머는 끝 신호 직후, 휴식은 2초 뒤 [AppTonePlayer.release]를 부른다. 끝 소리는 끝까지 난다. */
    @Test
    fun releaseNeverStopsAnEndSound() {
        player.playSetTimer(SetTimerCue.END)
        player.release()
        player.play(RestCue.END)
        player.release()
        assertEquals(listOf("끝 미디어", "끝 미디어"), log)
    }
}
