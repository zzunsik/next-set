package io.github.zzunsik.nextset.domain.rest

import io.github.zzunsik.nextset.domain.model.RestEndSound

/** 기기의 벨소리 모드. */
enum class RingerMode { NORMAL, VIBRATE, SILENT }

/** 신호를 내는 방법. [ALARM]은 알람 음량으로 내는 소리다(SET-05). */
enum class SignalOutput { SOUND, ALARM, VIBRATION, NONE }

/**
 * 벨소리 모드를 따를 때 신호를 어떻게 낼지(REST-05). 방해 금지가 켜져 있으면 벨소리 모드와 상관없이 내지 않는다.
 * 그다음 소리 모드면 소리, 진동 모드면 진동, 무음이면 없다(docs/rest-timer.md "신호 판정").
 */
fun signalOutputFor(doNotDisturb: Boolean, ringerMode: RingerMode): SignalOutput = when {
    doNotDisturb -> SignalOutput.NONE
    ringerMode == RingerMode.NORMAL -> SignalOutput.SOUND
    ringerMode == RingerMode.VIBRATE -> SignalOutput.VIBRATION
    else -> SignalOutput.NONE
}

/**
 * 운동 중 소리 설정에 따라 신호를 어떻게 낼지(REST-05, SET-05). 휴식과 세트 타이머의 모든 신호에 쓴다(#191). 방해 금지면 설정과 상관없이 내지 않는다.
 * "항상 울리기"면 벨소리 모드와 상관없이 알람 음량으로 소리를 내고, "벨소리 모드 따르기"면 [signalOutputFor]와 같다.
 */
fun restEndSignalOutputFor(doNotDisturb: Boolean, ringerMode: RingerMode, endSound: RestEndSound): SignalOutput = when {
    doNotDisturb -> SignalOutput.NONE
    endSound == RestEndSound.ALWAYS -> SignalOutput.ALARM
    else -> signalOutputFor(doNotDisturb = false, ringerMode = ringerMode)
}
