package io.github.zzunsik.nextset.domain.model

import io.github.zzunsik.nextset.domain.rule.SetTimerAlert
import java.time.Instant

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val defaultRestSeconds: Int = DEFAULT_REST_SECONDS,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** 직접 고른 맨 위 루틴(HOME-03). */
    val pinnedRoutineId: Long? = null,
    val notificationPromptDeclined: Boolean = false,
    /** 세트 타이머의 남은 시간 알림 시점(초, SET-04). 0은 끄기다. */
    val setTimerAlertSeconds: Int = SetTimerAlert.DEFAULT_SECONDS,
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
        const val REST_STEP_SECONDS = 10

        /** #210 전의 단위. 그때 내보낸 백업 파일에 1:15 같은 값이 남아 있다. */
        private const val LEGACY_REST_STEP_SECONDS = 15

        /** SET-01: 새로 저장할 수 있는 값. 30초부터 5분까지 10초 단위. */
        fun isValidDefaultRest(seconds: Int): Boolean =
            seconds in MIN_REST_SECONDS..MAX_REST_SECONDS && seconds % REST_STEP_SECONDS == 0

        /**
         * 백업 파일에 있어도 되는 값. [isValidDefaultRest]에 예전 15초 단위 값을 더한 것이다(#210).
         * 가져올 때 `roundToRestStep`으로 10초 단위로 바꿔 넣는다(#217).
         */
        fun isImportableDefaultRest(seconds: Int): Boolean =
            isValidDefaultRest(seconds) ||
                (seconds in MIN_REST_SECONDS..MAX_REST_SECONDS && seconds % LEGACY_REST_STEP_SECONDS == 0)
    }
}
