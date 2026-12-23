package io.github.zzunsik.nextset.data.repository

import androidx.room3.withWriteTransaction
import io.github.zzunsik.nextset.data.db.AppSettingsEntity
import io.github.zzunsik.nextset.data.db.NextSetDatabase
import io.github.zzunsik.nextset.data.db.SettingsDao
import io.github.zzunsik.nextset.data.db.Tables
import io.github.zzunsik.nextset.domain.model.RestEndSound
import io.github.zzunsik.nextset.domain.model.Settings
import io.github.zzunsik.nextset.domain.model.ThemeMode
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.rule.SetTimerAlert
import java.time.Instant
import kotlinx.coroutines.flow.Flow

internal class RoomSettingsRepository(private val database: NextSetDatabase) : SettingsRepository {
    private val settingsDao = database.settingsDao()

    override fun observeSettings(): Flow<Settings> =
        database.observe(Tables.APP_SETTINGS) { settingsDao.getOrDefault().toModel() }

    override suspend fun setDefaultRestSeconds(seconds: Int) {
        require(Settings.isValidDefaultRest(seconds)) { "기본 휴식 시간 $seconds 초는 고를 수 없는 값이다" }
        update { it.copy(defaultRestSeconds = seconds) }
    }

    override suspend fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    override suspend fun setPinnedRoutine(routineId: Long?) = update { it.copy(pinnedRoutineId = routineId) }

    override suspend fun setNotificationPromptDeclined(declined: Boolean) =
        update { it.copy(notificationPromptDeclined = declined) }

    override suspend fun setSetTimerAlertSeconds(seconds: Int) {
        require(SetTimerAlert.isValid(seconds)) { "세트 타이머 알림 $seconds 초는 고를 수 없는 값이다" }
        update { it.copy(setTimerAlertSeconds = seconds) }
    }

    override suspend fun setRestEndSound(sound: RestEndSound) = update { it.copy(restEndSound = sound) }

    override suspend fun setUpdateCheckEnabled(enabled: Boolean) = update { it.copy(updateCheckEnabled = enabled) }

    override suspend fun recordUpdateCheck(at: Instant, latestVersionName: String) =
        update { it.copy(updateCheckedAt = at.toEpochMilli(), latestReleaseVersion = latestVersionName) }

    override suspend fun skipReleaseVersion(versionName: String) = update { it.copy(skippedReleaseVersion = versionName) }

    override suspend fun markWhatsNewSeen(versionName: String) = update { it.copy(whatsNewSeenVersion = versionName) }

    private suspend fun update(change: (AppSettingsEntity) -> AppSettingsEntity) {
        database.withWriteTransaction { settingsDao.upsert(change(settingsDao.getOrDefault())) }
    }
}

/** 행이 없으면 기본값. 처음 쓸 때 행을 만든다(docs/architecture.md "app_settings"). */
internal suspend fun SettingsDao.getOrDefault(): AppSettingsEntity = get() ?: AppSettingsEntity(
    defaultRestSeconds = Settings.DEFAULT_REST_SECONDS,
    themeMode = ThemeMode.SYSTEM,
    pinnedRoutineId = null,
)

private fun AppSettingsEntity.toModel() = Settings(
    defaultRestSeconds = defaultRestSeconds,
    themeMode = themeMode,
    pinnedRoutineId = pinnedRoutineId,
    notificationPromptDeclined = notificationPromptDeclined,
    setTimerAlertSeconds = setTimerAlertSeconds,
    restEndSound = restEndSound,
    updateCheckEnabled = updateCheckEnabled,
    updateCheckedAt = updateCheckedAt?.let(Instant::ofEpochMilli),
    latestReleaseVersion = latestReleaseVersion,
    skippedReleaseVersion = skippedReleaseVersion,
    whatsNewSeenVersion = whatsNewSeenVersion,
)
