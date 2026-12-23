package io.github.zzunsik.nextset.rest

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import io.github.zzunsik.nextset.domain.model.RestEndSound
import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.RingerMode
import io.github.zzunsik.nextset.domain.rest.SetTimerCue
import io.github.zzunsik.nextset.domain.rest.SignalOutput
import io.github.zzunsik.nextset.domain.rest.restEndSignalOutputFor
import io.github.zzunsik.nextset.domain.rest.signalOutputFor

/** 소리를 내는 곳. 테스트는 낸 소리를 적어 두는 가짜를 넘긴다. */
fun interface TonePlayer {
    fun play(cue: RestCue)

    /** 알람 음량으로 낸다(SET-05의 "항상 울리기"). 휴식 끝 신호에만 쓴다. */
    fun playOnAlarm(cue: RestCue) = play(cue)

    /** 세트 타이머의 신호(LOG-19). */
    fun playSetTimer(cue: SetTimerCue) {}

    /** 휴식이 끝나 더 낼 소리가 없다. */
    fun release() {}
}

/**
 * 휴식 신호를 소리나 진동으로 낸다(REST-04, REST-05, SET-05). 신호마다 방해 금지 상태와 벨소리 모드, 휴식 끝 소리 설정을 새로 읽어
 * 휴식 중에 모드를 바꿔도 다음 신호부터 따른다(docs/rest-timer.md "소리와 진동").
 *
 * 끝나는 순간의 신호는 소리가 길고 여러 번 울리며, 진동도 두 번이라 앞의 신호와 구분된다.
 *
 * @param endSound 휴식 끝 소리 설정(SET-05). 신호마다 부른다.
 */
class RestSignaler(
    context: Context,
    private val endSound: () -> RestEndSound,
    private val tones: TonePlayer = AppTonePlayer(),
) {
    /** 휴식 끝 소리 설정 없이(벨소리 모드 따르기) 쓴다. 세트 타이머와 테스트가 쓴다. */
    constructor(context: Context, tones: TonePlayer = AppTonePlayer()) : this(context, { RestEndSound.FOLLOW_RINGER }, tones)

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val notificationManager = context.getSystemService(NotificationManager::class.java)
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    /** 지금 신호를 낸다면 어떻게 낼지. 휴식 끝 신호는 [output]에 [RestCue.END]를 넘긴다. */
    fun output(): SignalOutput = signalOutputFor(doNotDisturb = doNotDisturb(), ringerMode = ringerMode())

    /** 지금 [cue]를 낸다면 어떻게 낼지. 끝 신호만 휴식 끝 소리 설정을 따른다(SET-05). */
    fun output(cue: RestCue): SignalOutput = if (cue == RestCue.END) {
        restEndSignalOutputFor(doNotDisturb = doNotDisturb(), ringerMode = ringerMode(), endSound = endSound())
    } else {
        output()
    }

    /** 휴식이 끝났다. 소리 장치를 놓는다. */
    fun release() = tones.release()

    fun signal(cue: RestCue) {
        when (output(cue)) {
            SignalOutput.SOUND -> tones.play(cue)
            SignalOutput.ALARM -> tones.playOnAlarm(cue)
            SignalOutput.VIBRATION -> vibrate(cue)
            SignalOutput.NONE -> Unit
        }
    }

    /** 세트 타이머의 신호(LOG-19). 소리·진동·무음·방해 금지 판정은 휴식 신호(REST-05)와 같다. 휴식 끝 소리 설정은 따르지 않는다. */
    fun signal(cue: SetTimerCue) {
        when (output()) {
            SignalOutput.SOUND, SignalOutput.ALARM -> tones.playSetTimer(cue)
            SignalOutput.VIBRATION -> vibrate(vibrationOf(cue))
            SignalOutput.NONE -> Unit
        }
    }

    /** `INTERRUPTION_FILTER_UNKNOWN`(읽지 못함)과 `ALL`은 꺼진 것으로 본다. */
    private fun doNotDisturb(): Boolean = when (notificationManager?.currentInterruptionFilter) {
        NotificationManager.INTERRUPTION_FILTER_PRIORITY,
        NotificationManager.INTERRUPTION_FILTER_ALARMS,
        NotificationManager.INTERRUPTION_FILTER_NONE,
        -> true
        else -> false
    }

    private fun ringerMode(): RingerMode = when (audioManager?.ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> RingerMode.SILENT
        AudioManager.RINGER_MODE_VIBRATE -> RingerMode.VIBRATE
        else -> RingerMode.NORMAL
    }

    private fun vibrate(cue: RestCue) = vibrate(vibrationOf(cue))

    private fun vibrate(effect: VibrationEffect) {
        val vibrator = vibrator?.takeIf { it.hasVibrator() } ?: return
        // 백그라운드 앱의 진동은 용도를 알림으로 밝혀야 울린다(docs/rest-timer.md "진동").
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, NOTIFICATION_AUDIO)
        }
    }

    companion object {
        private val NOTIFICATION_AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        /** 신호마다의 진동. 10초 전은 한 번, 카운트다운은 짧게 한 번, 끝은 길게 두 번. */
        fun vibrationOf(cue: RestCue): VibrationEffect = when (cue) {
            RestCue.WARNING -> VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE)
            RestCue.COUNTDOWN -> VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE)
            RestCue.END -> VibrationEffect.createWaveform(END_VIBRATION, -1)
        }

        /** 세트 타이머의 진동. 남은 시간 알림은 짧게 두 번이라 휴식의 신호와 구분된다. 끝은 휴식의 끝과 같다. */
        fun vibrationOf(cue: SetTimerCue): VibrationEffect = when (cue) {
            SetTimerCue.ALERT -> VibrationEffect.createWaveform(SET_TIMER_ALERT_VIBRATION, -1)
            SetTimerCue.END -> VibrationEffect.createWaveform(END_VIBRATION, -1)
        }

        /** 세트 타이머 알림의 진동: 쉼 0ms, 120ms 울림, 100ms 쉼, 120ms 울림. */
        val SET_TIMER_ALERT_VIBRATION = longArrayOf(0, 120, 100, 120)

        /** 끝의 진동: 쉼 0ms, 400ms 울림, 150ms 쉼, 400ms 울림. */
        val END_VIBRATION = longArrayOf(0, 400, 150, 400)
    }
}

/**
 * 앱이 내는 소리. 효과음 파일을 싣지 않는다(docs/rest-timer.md "소리").
 *
 * - 10초 전과 카운트다운, 세트 타이머 알림은 내장 톤(`ToneGenerator`)의 짧은 비프다. 알림 음량을 따르도록 알림 스트림에 낸다.
 * - 끝 신호는 [EndChime]의 소리(약 1.8초)를 `AudioTrack`으로 낸다. 용도는 알림(`USAGE_NOTIFICATION`)이고,
 *   "항상 울리기"면 알람(`USAGE_ALARM`)이라 알람 음량을 따르고 무음·진동 모드에서도 들린다(#155).
 *
 * 장치를 만들지 못하면(오디오 자원이 모자람) 그 신호는 소리 없이 지나간다.
 */
class AppTonePlayer : TonePlayer {
    private var generator: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun play(cue: RestCue) {
        when (cue) {
            RestCue.WARNING -> beep(ToneGenerator.TONE_PROP_BEEP, 200)
            RestCue.COUNTDOWN -> beep(ToneGenerator.TONE_PROP_BEEP, 100)
            RestCue.END -> playEndChime(AudioAttributes.USAGE_NOTIFICATION)
        }
    }

    override fun playOnAlarm(cue: RestCue) {
        if (cue == RestCue.END) playEndChime(AudioAttributes.USAGE_ALARM) else play(cue)
    }

    /** 남은 시간 알림은 높이가 다른 짧은 소리 두 번(TONE_PROP_ACK)이라 휴식의 신호와 구분된다. 끝은 휴식의 끝과 같다. */
    override fun playSetTimer(cue: SetTimerCue) {
        when (cue) {
            SetTimerCue.ALERT -> beep(ToneGenerator.TONE_PROP_ACK, 300)
            SetTimerCue.END -> playEndChime(AudioAttributes.USAGE_NOTIFICATION)
        }
    }

    /** 비프 장치만 놓는다. 끝 신호의 소리는 다 울린 뒤 스스로 놓는다(휴식은 끝 신호 2초 뒤 지워진다). */
    override fun release() {
        generator?.release()
        generator = null
    }

    private fun beep(tone: Int, millis: Int) {
        val generator = generator ?: try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, VOLUME).also { generator = it }
        } catch (_: RuntimeException) {
            return
        }
        generator.startTone(tone, millis)
    }

    private fun playEndChime(usage: Int) {
        val pcm = EndChime.pcm
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(EndChime.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
        } catch (e: RuntimeException) {
            Log.w(TAG, "끝 신호 소리 장치를 만들지 못했다", e)
            return
        }
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
        } catch (e: RuntimeException) {
            Log.w(TAG, "끝 신호 소리를 내지 못했다", e)
            track.release()
            return
        }
        handler.postDelayed({ track.release() }, EndChime.durationMillis + RELEASE_MARGIN_MILLIS)
    }

    private companion object {
        const val TAG = "RestTimer"
        const val VOLUME = 100
        const val RELEASE_MARGIN_MILLIS = 500L
    }
}
