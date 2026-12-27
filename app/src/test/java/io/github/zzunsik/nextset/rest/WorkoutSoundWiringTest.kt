package io.github.zzunsik.nextset.rest

import android.media.AudioManager
import io.github.zzunsik.nextset.NextSetApplication
import io.github.zzunsik.nextset.domain.model.RestEndSound
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLog

/** 저장한 운동 중 소리(SET-05)가 앱의 휴식 타이머와 세트 타이머에 모두 이어지는지 본다(#191). */
@RunWith(RobolectricTestRunner::class)
class WorkoutSoundWiringTest {
    private val app = RuntimeEnvironment.getApplication() as NextSetApplication

    @Test
    fun theSavedSettingReachesBothTimers() {
        app.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_SILENT
        runBlocking { app.container.settingsRepository.setRestEndSound(RestEndSound.ALWAYS) }

        app.container.setTimer.start(workoutId = 1, setId = 10, seconds = 2, alertSeconds = 1)
        // 2초의 신호는 시작하자마자 나서 앱이 저장한 설정을 아직 읽지 못했을 수 있다. 그 뒤의 신호를 본다.
        assertEquals(listOf("세트 타이머 신호 COUNTDOWN ALARM", "세트 타이머 신호 END ALARM"), signalsUntilEnd("세트 타이머 신호").drop(1))
        app.container.setTimer.cancel()

        app.container.restTimer.start(workoutId = 1, setId = 11, seconds = 2)
        // 시작이 조금 늦으면 카운트다운이 한 번일 수도 있어 겹치는 것을 뺀다.
        assertEquals(listOf("신호 COUNTDOWN ALARM", "신호 END ALARM"), signalsUntilEnd("신호").distinct())
        app.container.restTimer.skip()
    }

    /** 신호는 실제 시간으로 기다렸다 나므로 끝 신호가 남을 때까지 본다. 10초가 지나면 그때까지의 것을 돌려준다. */
    private fun signalsUntilEnd(prefix: String): List<String> {
        val deadline = System.nanoTime() + 10_000_000_000
        while (true) {
            val found = ShadowLog.getLogsForTag("RestTimer").map { it.msg }.filter { it.startsWith("$prefix ") }
            if (found.any { it.startsWith("$prefix END") } || System.nanoTime() > deadline) return found
            Thread.sleep(50)
        }
    }
}
