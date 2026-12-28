package io.github.zzunsik.nextset.rest

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Vibrator
import android.os.VibratorManager
import androidx.test.core.app.ApplicationProvider
import io.github.zzunsik.nextset.domain.model.RestEndSound
import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.RestTimerRules
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import io.github.zzunsik.nextset.domain.rest.SignalOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** 운동 중 소리 설정(SET-05, #155, #191)에 따라 신호를 어디로 내는지. 기기의 모드는 Robolectric으로 바꾼다. */
@RunWith(RobolectricTestRunner::class)
class RestEndSoundSignalerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val vibrator: Vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val played = mutableListOf<String>()
    private var endSound = RestEndSound.ALWAYS

    private val player = object : TonePlayer {
        override fun play(cue: RestCue) {
            played += "소리 $cue"
        }

        override fun playOnAlarm(cue: RestCue) {
            played += "알람 $cue"
        }

        override fun playSetTimer(cue: SetTimerCue) {
            played += "세트 $cue"
        }

        override fun playSetTimerOnAlarm(cue: SetTimerCue) {
            played += "세트 알람 $cue"
        }
    }
    private val signaler = RestSignaler(context, endSound = { endSound }, tones = player)

    @Before
    fun setUp() {
        shadowOf(vibrator).setHasVibrator(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    @Test
    fun alwaysPlaysTheEndOnAlarmEvenInSilentAndVibrateMode() {
        for (mode in listOf(AudioManager.RINGER_MODE_SILENT, AudioManager.RINGER_MODE_VIBRATE, AudioManager.RINGER_MODE_NORMAL)) {
            audio.ringerMode = mode
            assertEquals("모드 $mode", SignalOutput.ALARM, signaler.output(RestCue.END))
        }
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        signaler.signal(RestCue.END)
        assertEquals(listOf("알람 END"), played)
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    @Test
    fun alwaysPlaysEveryCueOnAlarmInEveryRingerMode() {
        for (mode in listOf(AudioManager.RINGER_MODE_SILENT, AudioManager.RINGER_MODE_VIBRATE, AudioManager.RINGER_MODE_NORMAL)) {
            audio.ringerMode = mode
            played.clear()
            signalEveryCue()
            assertEquals("모드 $mode", listOf("알람 WARNING", "알람 COUNTDOWN", "알람 END", "세트 알람 ALERT", "세트 알람 COUNTDOWN", "세트 알람 END"), played)
        }
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    @Test
    fun followRingerPlaysEveryCueOnNotificationOnlyInNormalMode() {
        endSound = RestEndSound.FOLLOW_RINGER
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        signalEveryCue()
        assertEquals(emptyList<String>(), played)
        assertFalse(shadowOf(vibrator).isVibrating)

        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        signalEveryCue()
        assertEquals(listOf("소리 WARNING", "소리 COUNTDOWN", "소리 END", "세트 ALERT", "세트 COUNTDOWN", "세트 END"), played)
    }

    @Test
    fun doNotDisturbSilencesEveryCueEvenWithAlways() {
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        for (filter in listOf(
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            NotificationManager.INTERRUPTION_FILTER_ALARMS,
            NotificationManager.INTERRUPTION_FILTER_NONE,
        )) {
            notifications.setInterruptionFilter(filter)
            signalEveryCue()
            assertEquals("필터 $filter", emptyList<String>(), played)
        }
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    private fun signalEveryCue() {
        RestCue.entries.forEach(signaler::signal)
        SetTimerCue.entries.forEach(signaler::signal)
    }

    @Test
    fun doNotDisturbSilencesTheEndEvenWithAlways() {
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        assertEquals(SignalOutput.NONE, signaler.output(RestCue.END))
        signaler.signal(RestCue.END)
        assertEquals(emptyList<String>(), played)
    }

    @Test
    fun followRingerKeepsTheOldBehaviourAndIsReadForEverySignal() {
        endSound = RestEndSound.FOLLOW_RINGER
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        signaler.signal(RestCue.END)
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        signaler.signal(RestCue.END)
        assertTrue(shadowOf(vibrator).isVibrating)
        // 휴식 중에 설정을 바꾸면 다음 끝 신호부터 따른다.
        endSound = RestEndSound.ALWAYS
        signaler.signal(RestCue.END)
        assertEquals(listOf("소리 END", "알람 END"), played)
    }

    @Test
    fun theEndToneIsLongerThanTheOldBeepAndEndsBeforeTheRestIsCleared() {
        // 예전 끝 소리는 짧은 비프 두 번(약 0.3초)이었다. 지금 소리는 1초를 넘고, 휴식이 지워지기(2초) 전에 끝난다.
        assertTrue(TimerTone.END.durationMillis > 1_000)
        assertTrue(TimerTone.END.durationMillis < RestTimerRules.FINISHED_DISPLAY_MILLIS)
        assertEquals((TimerTone.SAMPLE_RATE * TimerTone.END.durationMillis / 1000).toDouble(), TimerTone.END.pcm.size.toDouble(), TimerTone.SAMPLE_RATE / 100.0)
        val peak = TimerTone.END.pcm.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("충분히 크다", peak > Short.MAX_VALUE * 0.8)
        assertTrue("잘리지 않는다", peak < Short.MAX_VALUE)
        // 처음과 끝은 0 근처에서 시작하고 끝나 딸깍 소리가 없다.
        assertTrue(kotlin.math.abs(TimerTone.END.pcm.first().toInt()) < 100)
        assertTrue(kotlin.math.abs(TimerTone.END.pcm.last().toInt()) < 100)
    }
}
