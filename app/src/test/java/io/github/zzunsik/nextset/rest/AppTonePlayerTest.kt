package io.github.zzunsik.nextset.rest

import android.media.AudioAttributes
import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 신호마다 어느 소리를 알림과 알람 가운데 어느 음량으로 내는지, 타이머가 없어질 때 무엇을 멈추는지(SET-05, #191, #207). */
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
            AudioAttributes.USAGE_NOTIFICATION -> "알림"
            AudioAttributes.USAGE_ALARM -> "알람"
            else -> "용도 $usage"
        }
        log += "$name $volume"
        PlayingSound { log += "멈춤 $name" }
    }

    /** 휴식과 세트 타이머가 같은 소리를 낸다. */
    @Test
    fun ordinaryCuesUseTheNotificationVolume() {
        RestCue.entries.forEach(player::play)
        SetTimerCue.entries.forEach(player::playSetTimer)
        assertEquals(listOf("10초 전 알림", "카운트다운 알림", "끝 알림", "10초 전 알림", "카운트다운 알림", "끝 알림"), log)
    }

    @Test
    fun alarmCuesUseTheAlarmVolume() {
        RestCue.entries.forEach(player::playOnAlarm)
        SetTimerCue.entries.forEach(player::playSetTimerOnAlarm)
        assertEquals(listOf("10초 전 알람", "카운트다운 알람", "끝 알람", "10초 전 알람", "카운트다운 알람", "끝 알람"), log)
    }

    /** 1초마다 이어지는 신호는 앞 소리를 멈추지 않고, 설정이 바뀌면 다음 신호부터 따른다. */
    @Test
    fun changingTheSettingAppliesFromTheNextCueWithoutStoppingAnything() {
        player.play(RestCue.WARNING)
        player.playOnAlarm(RestCue.COUNTDOWN)
        player.play(RestCue.COUNTDOWN)
        assertEquals(listOf("10초 전 알림", "카운트다운 알람", "카운트다운 알림"), log)
    }

    @Test
    fun releaseStopsTheShortSoundOnceAndTheNextCueStillPlays() {
        player.playOnAlarm(RestCue.WARNING)
        player.release()
        player.release()
        player.playOnAlarm(RestCue.WARNING)
        assertEquals(listOf("10초 전 알람", "멈춤 10초 전", "10초 전 알람"), log)
    }

    /** 세트 타이머는 끝 신호 직후, 휴식은 2초 뒤 [AppTonePlayer.release]를 부른다. 끝 소리는 끝까지 난다. */
    @Test
    fun releaseNeverStopsAnEndSound() {
        player.playSetTimer(SetTimerCue.END)
        player.release()
        player.play(RestCue.END)
        player.release()
        assertEquals(listOf("끝 알림", "끝 알림"), log)
    }
}
