package io.github.zzunsik.nextset.domain.rest

/** 기기의 벨소리 모드. */
enum class RingerMode { NORMAL, VIBRATE, SILENT }

/** 신호를 내는 방법. 소리는 언제나 미디어 음량으로 낸다(#214). */
enum class SignalOutput { SOUND, SOUND_AND_VIBRATION, NONE }

/**
 * 휴식과 세트 타이머의 신호를 어떻게 낼지(REST-05). 방해 금지가 켜져 있으면 벨소리 모드와 상관없이 내지 않는다.
 * 타이머 소리는 미디어 소리라 벨소리 모드와 상관없이 내고, 진동 모드면 진동도 함께 낸다(#214, docs/rest-timer.md "신호 판정").
 */
fun signalOutputFor(doNotDisturb: Boolean, ringerMode: RingerMode): SignalOutput = when {
    doNotDisturb -> SignalOutput.NONE
    ringerMode == RingerMode.VIBRATE -> SignalOutput.SOUND_AND_VIBRATION
    else -> SignalOutput.SOUND
}
