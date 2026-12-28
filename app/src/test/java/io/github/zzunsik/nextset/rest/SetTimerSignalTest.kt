package io.github.zzunsik.nextset.rest

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.test.core.app.ApplicationProvider
import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** 세트 타이머의 신호도 휴식 신호와 같은 판정(REST-05)을 따른다(LOG-19). 소리는 벨소리 모드와 상관없이 난다(#214). */
@RunWith(RobolectricTestRunner::class)
class SetTimerSignalTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val vibrator: Vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val tones = mutableListOf<SetTimerCue>()
    private val signaler = RestSignaler(context, object : TonePlayer {
        override fun play(cue: RestCue) = error("휴식 신호를 내면 안 된다")
        override fun playSetTimer(cue: SetTimerCue) { tones += cue }
    })

    @Before
    fun setUp() {
        shadowOf(vibrator).setHasVibrator(true)
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    @Test
    fun normalModePlaysTheSetTimerSound() {
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        SetTimerCue.entries.forEach(signaler::signal)
        assertEquals(listOf(SetTimerCue.ALERT, SetTimerCue.COUNTDOWN, SetTimerCue.END), tones)
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    @Test
    fun vibrateModePlaysSoundAndVibrates() {
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        signaler.signal(SetTimerCue.ALERT)
        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals(listOf(SetTimerCue.ALERT), tones)
    }

    @Test
    fun silentModePlaysSoundOnly() {
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        SetTimerCue.entries.forEach(signaler::signal)
        assertEquals(listOf(SetTimerCue.ALERT, SetTimerCue.COUNTDOWN, SetTimerCue.END), tones)
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    @Test
    fun doNotDisturbGivesNothing() {
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        signaler.signal(SetTimerCue.ALERT)
        assertEquals(emptyList<SetTimerCue>(), tones)
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    @Test
    fun theVibrationsAreThoseOfTheRestTimer() {
        // 알림은 200ms 한 번, 카운트다운은 80ms 한 번, 끝은 400ms 두 번이다.
        assertEquals(VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE), RestSignaler.vibrationOf(SetTimerCue.ALERT))
        assertEquals(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE), RestSignaler.vibrationOf(SetTimerCue.COUNTDOWN))
        assertEquals(VibrationEffect.createWaveform(longArrayOf(0, 400, 150, 400), -1), RestSignaler.vibrationOf(SetTimerCue.END))
    }
}
