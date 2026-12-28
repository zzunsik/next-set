package io.github.zzunsik.nextset

import android.media.AudioManager
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 앱이 화면에 있으면 음량 버튼이 타이머 소리와 같은 미디어 음량을 바꾼다(#214). */
@RunWith(RobolectricTestRunner::class)
class MainActivityVolumeTest {
    @Test
    fun volumeButtonsChangeTheMediaVolume() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { assertEquals(AudioManager.STREAM_MUSIC, it.volumeControlStream) }
        }
    }
}
