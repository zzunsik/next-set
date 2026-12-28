package io.github.zzunsik.nextset.rest

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.zzunsik.nextset.domain.rest.SetTimerCue

/** [SetTimerController]의 바깥 일을 안드로이드로 한다. 나고 있는 소리는 휴식과 따로 쥐어, 한쪽 타이머가 없어져도 다른 쪽 소리를 멈추지 않는다. */
class AndroidSetTimerEffects(
    private val context: Context,
    private val signaler: RestSignaler = RestSignaler(context),
) : SetTimerEffects {
    override fun startService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, RestTimerService::class.java))
        } catch (e: IllegalStateException) {
            // 앱이 보이지 않을 때의 시작 제한. 화면에서 시작 버튼을 누를 때 부르므로 보통 일어나지 않는다.
            Log.w(TAG, "세트 타이머 서비스를 띄우지 못했다", e)
        }
    }

    override fun signal(cue: SetTimerCue) {
        // 기기에서 신호 시각과 방법을 확인할 수 있게 남긴다(adb logcat -s RestTimer).
        Log.d(TAG, "세트 타이머 신호 $cue ${signaler.output()}")
        signaler.signal(cue)
    }

    override fun released() = signaler.release()

    private companion object {
        const val TAG = "RestTimer"
    }
}
