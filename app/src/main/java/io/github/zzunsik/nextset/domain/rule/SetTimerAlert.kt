package io.github.zzunsik.nextset.domain.rule

import io.github.zzunsik.nextset.domain.rest.RestCue
import io.github.zzunsik.nextset.domain.rest.RestTimerRules
import io.github.zzunsik.nextset.domain.rest.SetTimerCue

/**
 * 시간 종목 세트 타이머의 남은 시간 알림(LOG-19, SET-04).
 *
 * 알림 시점은 끝나기 몇 초 전인지로 정한다. 0은 끄기다.
 */
object SetTimerAlert {
    const val OFF = 0

    /** 처음 값(SET-04). */
    const val DEFAULT_SECONDS = 10

    /** 설정에서 고를 수 있는 값. 끄기, 5초, 10초, 15초, 30초. */
    val choices: List<Int> = listOf(OFF, 5, 10, 15, 30)

    fun isValid(seconds: Int): Boolean = seconds in choices
}

/**
 * 이 세트에서 남은 시간 알림을 낼 시점(끝나기 몇 초 전). 알림을 끄거나([SetTimerAlert.OFF]),
 * 세트 시간 [setSeconds]가 알림 시점 [alertSeconds]보다 짧거나 같으면 내지 않으므로 null이다(LOG-19).
 */
fun setTimerAlertSeconds(setSeconds: Int, alertSeconds: Int): Int? =
    if (alertSeconds <= SetTimerAlert.OFF || setSeconds <= alertSeconds) null else alertSeconds

/**
 * 남은 시간이 [remainingMillis]일 때 아직 내지 않은 신호(끝나기 몇 초 전, 큰 것부터).
 * 알림 시점 [alertSeconds]의 신호, 휴식과 같은 카운트다운(5초 전부터 1초마다), 끝나는 순간(0)의 신호다.
 * 카운트다운과 끝 신호는 설정과 상관없이 낸다(LOG-19). 알림 시점이 카운트다운과 겹치면 한 번만 낸다(#192).
 * 남은 시간이 정확히 신호 시점이면 그 신호를 포함한다.
 */
fun pendingSetTimerCues(remainingMillis: Long, alertSeconds: Int?): List<Int> =
    (listOfNotNull(alertSeconds) + countdownAndEndSeconds)
        .distinct()
        .sortedDescending()
        .filter { it * 1000L <= remainingMillis }

/** 끝나기 [secondsBeforeEnd]초 전의 신호. 카운트다운과 겹친 알림은 카운트다운으로 낸다(#192). */
fun setTimerCueAt(secondsBeforeEnd: Int): SetTimerCue = when (secondsBeforeEnd) {
    0 -> SetTimerCue.END
    in countdownAndEndSeconds -> SetTimerCue.COUNTDOWN
    else -> SetTimerCue.ALERT
}

/** 휴식의 신호(REST-04)에서 10초 전 신호를 뺀 것. 세트 타이머는 그 자리에 설정한 알림 시점을 쓴다. */
private val countdownAndEndSeconds: List<Int> =
    RestTimerRules.cueSeconds.filter { RestTimerRules.cueAt(it) != RestCue.WARNING }

/**
 * 도중에 멈췄을 때 입력 칸에 넣을 지난 시간(초, LOG-18). 1초 단위로 올리고, 1초보다 짧으면 1초,
 * 세트 시간 [totalSeconds]보다 길게 적지 않는다.
 */
fun setTimerElapsedSeconds(totalSeconds: Int, remainingMillis: Long): Int {
    val elapsedMillis = (totalSeconds * 1000L - remainingMillis).coerceAtLeast(0)
    return ((elapsedMillis + 999) / 1000).toInt().coerceIn(1, totalSeconds.coerceAtLeast(1))
}
