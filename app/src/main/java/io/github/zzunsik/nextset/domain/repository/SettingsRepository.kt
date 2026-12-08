package io.github.zzunsik.nextset.domain.repository

import io.github.zzunsik.nextset.domain.model.RestEndSound
import io.github.zzunsik.nextset.domain.model.Settings
import io.github.zzunsik.nextset.domain.model.ThemeMode
import java.time.Instant
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    /** 저장한 값이 없으면 기본값을 내보낸다. */
    fun observeSettings(): Flow<Settings>

    /** SET-01. 30초부터 5분까지 15초 단위가 아니면 [IllegalArgumentException]. */
    suspend fun setDefaultRestSeconds(seconds: Int)

    suspend fun setThemeMode(mode: ThemeMode)

    /** 맨 위에 띄울 루틴을 고른다(HOME-03). null이면 다음 차례로 돌아간다. */
    suspend fun setPinnedRoutine(routineId: Long?)

    suspend fun setNotificationPromptDeclined(declined: Boolean)

    /** SET-04. 고를 수 있는 값(끄기, 5초, 10초, 15초, 30초)이 아니면 [IllegalArgumentException]. */
    suspend fun setSetTimerAlertSeconds(seconds: Int)

    /** 휴식 끝 소리(SET-05). */
    suspend fun setRestEndSound(sound: RestEndSound)

    /** 앱을 열 때 새 버전을 확인할지(UPD-02). */
    suspend fun setUpdateCheckEnabled(enabled: Boolean)

    /** 새 버전 확인에 성공한 시각과 읽은 최신 정식판의 `versionName`을 남긴다(UPD-01, UPD-04). */
    suspend fun recordUpdateCheck(at: Instant, latestVersionName: String)

    /** [versionName]을 다시 알리지 않는다(UPD-05). */
    suspend fun skipReleaseVersion(versionName: String)

    /** 새 기능 카드를 [versionName]까지 봤다고 남긴다(WN-02). */
    suspend fun markWhatsNewSeen(versionName: String)
}
