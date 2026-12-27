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

/** 소리를 내는 곳. 테스트는 낸 소리를 적어 두는 가짜를 넘긴다. */
fun interface TonePlayer {
    fun play(cue: RestCue)

    /** 알람 음량으로 낸다(SET-05의 "항상 울리기"). */
    fun playOnAlarm(cue: RestCue) = play(cue)

    /** 세트 타이머의 신호(LOG-19). */
    fun playSetTimer(cue: SetTimerCue) {}

    /** 세트 타이머의 신호를 알람 음량으로 낸다(SET-05의 "항상 울리기"). */
    fun playSetTimerOnAlarm(cue: SetTimerCue) = playSetTimer(cue)

    /** 휴식이 끝나 더 낼 소리가 없다. */
    fun release() {}
}

/**
 * 휴식과 세트 타이머의 신호를 소리나 진동으로 낸다(REST-04, REST-05, SET-05, LOG-19). 신호마다 방해 금지 상태와
 * 벨소리 모드, 운동 중 소리 설정을 새로 읽어 휴식 중에 모드나 설정을 바꿔도 다음 신호부터 따른다(docs/rest-timer.md "소리와 진동").
 *
 * 끝나는 순간의 신호는 소리가 길고 진동도 두 번이라 앞의 신호와 구분된다. 끝 소리는 휴식([EndChime])과 세트
 * 타이머([SetTimerEndTone])가 다르다(#207).
 *
 * @param endSound 운동 중 소리 설정(SET-05). 신호마다 부른다.
 */
class RestSignaler(
    context: Context,
    private val endSound: () -> RestEndSound,
    private val tones: TonePlayer = AppTonePlayer(),
) {
    /** 운동 중 소리 설정 없이(벨소리 모드 따르기) 쓴다. 테스트가 쓴다. */
    constructor(context: Context, tones: TonePlayer = AppTonePlayer()) : this(context, { RestEndSound.FOLLOW_RINGER }, tones)

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val notificationManager = context.getSystemService(NotificationManager::class.java)
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    /** 지금 신호를 낸다면 어떻게 낼지. 휴식과 세트 타이머의 모든 신호가 같은 판정을 쓴다(SET-05, #191). */
    fun output(): SignalOutput =
        restEndSignalOutputFor(doNotDisturb = doNotDisturb(), ringerMode = ringerMode(), endSound = endSound())

    /** 지금 [cue]를 낸다면 어떻게 낼지. 신호의 종류와 상관없이 [output]과 같다. */
    fun output(cue: RestCue): SignalOutput = output()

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

    /** 세트 타이머의 신호(LOG-19). 소리·진동·무음·방해 금지 판정과 운동 중 소리 설정은 휴식 신호(REST-05, SET-05)와 같다. */
    fun signal(cue: SetTimerCue) {
        when (output()) {
            SignalOutput.SOUND -> tones.playSetTimer(cue)
            SignalOutput.ALARM -> tones.playSetTimerOnAlarm(cue)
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

        /** 세트 타이머의 진동. 휴식의 같은 신호와 같다(#192). */
        fun vibrationOf(cue: SetTimerCue): VibrationEffect = vibrationOf(cue.asRestCue())

        /** 끝의 진동: 쉼 0ms, 400ms 울림, 150ms 쉼, 400ms 울림. */
        val END_VIBRATION = longArrayOf(0, 400, 150, 400)
    }
}

/** 같은 비프와 진동을 쓰는 휴식의 신호. 남은 시간 알림은 휴식의 10초 전 신호와 같다(#192). 끝 소리만 다르다(#207). */
private fun SetTimerCue.asRestCue(): RestCue = when (this) {
    SetTimerCue.ALERT -> RestCue.WARNING
    SetTimerCue.COUNTDOWN -> RestCue.COUNTDOWN
    SetTimerCue.END -> RestCue.END
}

/**
 * 앱이 내는 소리. 효과음 파일을 싣지 않는다(docs/rest-timer.md "소리").
 *
 * - 휴식 10초 전과 세트 타이머 알림, 둘의 카운트다운은 내장 톤(`ToneGenerator`)의 짧은 비프다.
 * - 끝 신호는 휴식이면 [EndChime](약 1.8초), 세트 타이머면 [SetTimerEndTone](1초)을 `AudioTrack`으로 낸다.
 * - 비프는 알림 스트림에, 끝 신호는 알림 용도(`USAGE_NOTIFICATION`)로 내 알림 음량을 따른다. "항상 울리기"면 둘 다
 *   알람(`STREAM_ALARM`, `USAGE_ALARM`)으로 내 알람 음량을 따르고 무음·진동 모드에서도 들린다(#155, #191).
 *
 * 장치를 만들지 못하면(오디오 자원이 모자람) 그 신호는 소리 없이 지나간다.
 *
 * @param newToneGenerator 받은 스트림에 내는 비프 장치를 만든다.
 * @param playEndSound 받은 소리를 받은 용도로 한 번 낸다.
 */
class AppTonePlayer(
    private val newToneGenerator: (stream: Int) -> ToneGenerator = { ToneGenerator(it, VOLUME) },
    private val playEndSound: (sound: EndSound, usage: Int) -> Unit = ::playEndSoundTrack,
) : TonePlayer {
    private var generator: ToneGenerator? = null

    /** [generator]가 소리를 내는 스트림. 장치는 만들 때 정한 스트림을 바꿀 수 없다. */
    private var generatorStream = AudioManager.STREAM_NOTIFICATION

    override fun play(cue: RestCue) = playOnNotification(cue, EndChime)

    override fun playOnAlarm(cue: RestCue) = playOnAlarm(cue, EndChime)

    override fun playSetTimer(cue: SetTimerCue) = playOnNotification(cue.asRestCue(), SetTimerEndTone)

    override fun playSetTimerOnAlarm(cue: SetTimerCue) = playOnAlarm(cue.asRestCue(), SetTimerEndTone)

    private fun playOnNotification(cue: RestCue, endSound: EndSound) =
        play(cue, endSound, AudioManager.STREAM_NOTIFICATION, AudioAttributes.USAGE_NOTIFICATION)

    private fun playOnAlarm(cue: RestCue, endSound: EndSound) =
        play(cue, endSound, AudioManager.STREAM_ALARM, AudioAttributes.USAGE_ALARM)

    private fun play(cue: RestCue, endSound: EndSound, stream: Int, usage: Int) {
        when (cue) {
            RestCue.WARNING -> beep(stream, 200)
            RestCue.COUNTDOWN -> beep(stream, 100)
            RestCue.END -> playEndSound(endSound, usage)
        }
    }

    /** 비프 장치만 놓는다. 끝 신호의 소리는 다 울린 뒤 스스로 놓는다(세트 타이머는 끝 신호 직후, 휴식은 2초 뒤 지워진다). */
    override fun release() {
        generator?.release()
        generator = null
    }

    private fun beep(stream: Int, millis: Int) {
        // 설정이 바뀌어 스트림이 달라졌으면 쥐고 있던 장치를 놓고 새로 만든다.
        if (generatorStream != stream) release()
        val generator = generator ?: try {
            newToneGenerator(stream).also {
                generator = it
                generatorStream = stream
            }
        } catch (_: RuntimeException) {
            return
        }
        generator.startTone(ToneGenerator.TONE_PROP_BEEP, millis)
    }

    private companion object {
        const val VOLUME = 100
    }
}

/** [sound]를 [usage] 용도로 한 번 낸다. 다 울린 뒤 장치를 스스로 놓는다. */
private fun playEndSoundTrack(sound: EndSound, usage: Int) {
    val pcm = sound.pcm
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
                    .setSampleRate(EndSound.SAMPLE_RATE)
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
    Handler(Looper.getMainLooper()).postDelayed({ track.release() }, sound.durationMillis + RELEASE_MARGIN_MILLIS)
}

private const val TAG = "RestTimer"
private const val RELEASE_MARGIN_MILLIS = 500L
