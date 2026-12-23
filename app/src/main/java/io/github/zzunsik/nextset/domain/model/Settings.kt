package io.github.zzunsik.nextset.domain.model

import io.github.zzunsik.nextset.domain.rule.SetTimerAlert
import java.time.Instant

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * 휴식 끝 소리(SET-05). [FOLLOW_RINGER]는 다른 신호처럼 벨소리 모드를 따르고(REST-05),
 * [ALWAYS]는 무음·진동 모드에서도 알람 음량으로 끝 신호를 소리로 낸다. 방해 금지 모드에서는 둘 다 내지 않는다.
 */
enum class RestEndSound { FOLLOW_RINGER, ALWAYS }

data class Settings(
    val defaultRestSeconds: Int = DEFAULT_REST_SECONDS,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** 직접 고른 맨 위 루틴(HOME-03). */
    val pinnedRoutineId: Long? = null,
    val notificationPromptDeclined: Boolean = false,
    /** 세트 타이머의 남은 시간 알림 시점(초, SET-04). 0은 끄기다. */
    val setTimerAlertSeconds: Int = SetTimerAlert.DEFAULT_SECONDS,
    /** 휴식 끝 소리(SET-05). */
    val restEndSound: RestEndSound = RestEndSound.FOLLOW_RINGER,
    /** 앱을 열 때 새 버전을 확인한다(UPD-02). */
    val updateCheckEnabled: Boolean = true,
    /** 마지막으로 새 버전 확인에 성공한 시각(UPD-01). */
    val updateCheckedAt: Instant? = null,
    /** 마지막 확인에서 읽은 최신 정식판의 `versionName`(UPD-04). */
    val latestReleaseVersion: String? = null,
    /** "이 버전 건너뛰기"로 고른 `versionName`(UPD-05). */
    val skippedReleaseVersion: String? = null,
    /** 새 기능 카드를 본(닫은) 마지막 `versionName`(WN-02). */
    val whatsNewSeenVersion: String? = null,
) {
    companion object {
        const val DEFAULT_REST_SECONDS = 120
        const val MIN_REST_SECONDS = 30
        const val MAX_REST_SECONDS = 300
        const val REST_STEP_SECONDS = 15

        /** SET-01: 30초부터 5분까지 15초 단위. */
        fun isValidDefaultRest(seconds: Int): Boolean =
            seconds in MIN_REST_SECONDS..MAX_REST_SECONDS && seconds % REST_STEP_SECONDS == 0
    }
}
