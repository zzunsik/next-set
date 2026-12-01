package io.github.zzunsik.nextset.rest

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Vibrator
import android.os.VibratorManager
import androidx.test.core.app.ApplicationProvider
import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** 세트 타이머의 신호도 휴식 신호와 같은 벨소리 모드 판정(REST-05)을 따른다(LOG-19). */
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
        signaler.signal(SetTimerCue.ALERT)
        signaler.signal(SetTimerCue.END)
        assertEquals(listOf(SetTimerCue.ALERT, SetTimerCue.END), tones)
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    @Test
    fun vibrateModeVibrates() {
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        signaler.signal(SetTimerCue.ALERT)
        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals(emptyList<SetTimerCue>(), tones)
    }

    @Test
    fun silentAndDoNotDisturbGiveNothing() {
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        signaler.signal(SetTimerCue.END)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        signaler.signal(SetTimerCue.ALERT)
        assertEquals(emptyList<SetTimerCue>(), tones)
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    @Test
    fun theAlertVibratesTwiceShortly() {
        assertArrayEquals(longArrayOf(0, 120, 100, 120), RestSignaler.SET_TIMER_ALERT_VIBRATION)
    }
}
