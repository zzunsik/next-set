package io.github.zzunsik.nextset.rest

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 신호를 알림과 알람 가운데 어느 음량으로 내는지, 비프 장치를 언제 새로 만들고 놓는지(SET-05, #191). */
@RunWith(RobolectricTestRunner::class)
class AppTonePlayerTest {
    private val log = mutableListOf<String>()
    private val tones = mutableListOf<Pair<Int, Int>>()
    private val player = AppTonePlayer(
        newToneGenerator = { FakeToneGenerator(it) },
        playEndSound = { sound, usage ->
            val name = if (sound === SetTimerEndTone) "세트 끝" else "끝"
            log += "$name ${if (usage == AudioAttributes.USAGE_ALARM) "알람" else "알림"}"
        },
    )

    private inner class FakeToneGenerator(stream: Int) : ToneGenerator(stream, 100) {
        private val name = if (stream == AudioManager.STREAM_ALARM) "알람" else "알림"

        init {
            log += "만듦 $name"
        }

        override fun startTone(toneType: Int, durationMs: Int): Boolean {
            log += "비프 $name"
            tones += toneType to durationMs
            return true
        }

        override fun release() {
            log += "놓음 $name"
            super.release()
        }
    }

    @Test
    fun ordinaryCuesUseTheNotificationVolume() {
        RestCue.entries.forEach(player::play)
        SetTimerCue.entries.forEach(player::playSetTimer)
        assertEquals(listOf("만듦 알림", "비프 알림", "비프 알림", "끝 알림", "비프 알림", "비프 알림", "세트 끝 알림"), log)
    }

    @Test
    fun alarmCuesUseTheAlarmVolume() {
        RestCue.entries.forEach(player::playOnAlarm)
        SetTimerCue.entries.forEach(player::playSetTimerOnAlarm)
        assertEquals(listOf("만듦 알람", "비프 알람", "비프 알람", "끝 알람", "비프 알람", "비프 알람", "세트 끝 알람"), log)
    }

    @Test
    fun theSetTimerBeepsOnceLikeTheRestTimer() {
        player.playSetTimer(SetTimerCue.ALERT)
        player.playSetTimer(SetTimerCue.COUNTDOWN)
        assertEquals(listOf(ToneGenerator.TONE_PROP_BEEP to 200, ToneGenerator.TONE_PROP_BEEP to 100), tones)
    }

    @Test
    fun changingTheSettingReleasesTheOldGeneratorAndMakesANewOne() {
        player.play(RestCue.WARNING)
        player.playOnAlarm(RestCue.COUNTDOWN)
        player.play(RestCue.COUNTDOWN)
        assertEquals(
            listOf("만듦 알림", "비프 알림", "놓음 알림", "만듦 알람", "비프 알람", "놓음 알람", "만듦 알림", "비프 알림"),
            log,
        )
    }

    @Test
    fun releaseLetsTheAlarmGeneratorGoAndTheNextBeepMakesANewOne() {
        player.playOnAlarm(RestCue.WARNING)
        player.release()
        player.release()
        player.playOnAlarm(RestCue.WARNING)
        assertEquals(listOf("만듦 알람", "비프 알람", "놓음 알람", "만듦 알람", "비프 알람"), log)
    }

    /** 세트 타이머는 끝 신호 직후 [AppTonePlayer.release]를 부른다. 비프 장치만 놓고 끝 소리는 건드리지 않는다. */
    @Test
    fun releaseRightAfterTheSetEndLetsOnlyTheBeepDeviceGo() {
        player.playSetTimer(SetTimerCue.COUNTDOWN)
        player.playSetTimer(SetTimerCue.END)
        player.release()
        assertEquals(listOf("만듦 알림", "비프 알림", "세트 끝 알림", "놓음 알림"), log)
    }
}
