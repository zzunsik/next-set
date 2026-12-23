package io.github.zzunsik.nextset.domain.update

import io.github.zzunsik.nextset.domain.repository.ReleaseRepository
import io.github.zzunsik.nextset.domain.repository.SettingsRepository
import io.github.zzunsik.nextset.domain.rule.ReleaseVersion
import io.github.zzunsik.nextset.domain.rule.availableUpdate
import io.github.zzunsik.nextset.domain.rule.isUpdateCheckDue
import java.time.Instant
import kotlinx.coroutines.flow.first

/** 설정에서 직접 확인한 결과(UPD-02, UPD-06). */
sealed interface UpdateCheckResult {
    /** 설치된 것보다 높은 정식판이 있다. */
    data class Available(val version: ReleaseVersion) : UpdateCheckResult

    /** 설치된 버전이 최신이다. */
    data object UpToDate : UpdateCheckResult

    /** 네트워크가 없거나 응답을 읽지 못했다. */
    data object Failed : UpdateCheckResult
}

/**
 * 새 버전 확인(UPD-01~UPD-06). 읽은 최신 버전과 확인한 시각은 설정 저장소에 남기고,
 * 홈은 그 값으로 안내 줄을 보인다([availableUpdate]).
 *
 * 확인에 실패하면 시각을 남기지 않는다. 다음에 앱을 열 때 다시 확인한다.
 *
 * @param installedVersionName 설치된 앱의 `versionName`.
 */
class UpdateChecker(
    private val settingsRepository: SettingsRepository,
    private val releaseRepository: ReleaseRepository,
    private val installedVersionName: String,
    private val clock: () -> Instant = Instant::now,
) {
    /** 앱을 열 때 부른다. 자동 확인이 켜져 있고 차례가 됐을 때만 확인한다. 결과를 띄우지 않는다(UPD-06). */
    suspend fun checkIfDue() {
        val settings = settingsRepository.observeSettings().first()
        if (!isUpdateCheckDue(settings.updateCheckEnabled, settings.updateCheckedAt, clock())) return
        fetch()
    }

    /**
     * 설정의 "새 버전 확인". 자동 확인 설정과 상관없이 바로 확인한다(UPD-02).
     * 건너뛰기로 고른 버전도 알린다. 사용자가 직접 물었기 때문이다.
     */
    suspend fun checkNow(): UpdateCheckResult {
        val latest = fetch() ?: return UpdateCheckResult.Failed
        val update = availableUpdate(installedVersionName, latest.name, skippedVersionName = null)
        return if (update != null) UpdateCheckResult.Available(update) else UpdateCheckResult.UpToDate
    }

    /** 최신 릴리스를 읽어 남긴다. 실패하거나 태그가 버전 규칙에 맞지 않으면 null이다. */
    private suspend fun fetch(): ReleaseVersion? {
        val latest = releaseRepository.latestReleaseTag()?.let(ReleaseVersion::parseTag) ?: return null
        settingsRepository.recordUpdateCheck(at = clock(), latestVersionName = latest.name)
        return latest
    }
}
