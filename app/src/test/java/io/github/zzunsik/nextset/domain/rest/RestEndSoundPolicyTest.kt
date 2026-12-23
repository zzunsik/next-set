package io.github.zzunsik.nextset.domain.rest

import io.github.zzunsik.nextset.domain.model.RestEndSound
import org.junit.Assert.assertEquals
import org.junit.Test

/** 휴식 끝 신호의 판정(REST-05, SET-05, #155). */
class RestEndSoundPolicyTest {
    @Test
    fun followRingerIsTheSameAsOtherCues() {
        RingerMode.entries.forEach { mode ->
            listOf(false, true).forEach { dnd ->
                assertEquals(
                    "$mode 방해 금지=$dnd",
                    signalOutputFor(doNotDisturb = dnd, ringerMode = mode),
                    restEndSignalOutputFor(doNotDisturb = dnd, ringerMode = mode, endSound = RestEndSound.FOLLOW_RINGER),
                )
            }
        }
    }

    @Test
    fun alwaysRingsOnAlarmVolumeInEveryRingerMode() {
        RingerMode.entries.forEach { mode ->
            assertEquals(mode.name, SignalOutput.ALARM, restEndSignalOutputFor(doNotDisturb = false, ringerMode = mode, endSound = RestEndSound.ALWAYS))
        }
    }

    @Test
    fun doNotDisturbSilencesEvenAlways() {
        RingerMode.entries.forEach { mode ->
            assertEquals(mode.name, SignalOutput.NONE, restEndSignalOutputFor(doNotDisturb = true, ringerMode = mode, endSound = RestEndSound.ALWAYS))
        }
    }
}
