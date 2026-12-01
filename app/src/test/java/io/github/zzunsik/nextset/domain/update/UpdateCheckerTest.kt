package io.github.zzunsik.nextset.domain.update

import io.github.zzunsik.nextset.domain.model.Settings
import io.github.zzunsik.nextset.domain.repository.ReleaseRepository
import io.github.zzunsik.nextset.domain.rule.ReleaseVersion
import io.github.zzunsik.nextset.ui.settings.FakeSettingsRepository
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 앱을 열 때와 설정에서 직접 하는 새 버전 확인(UPD-01~UPD-06). */
class UpdateCheckerTest {
    private val now = Instant.parse("2026-12-01T09:00:00Z")

    private class FakeReleases(var tag: String?) : ReleaseRepository {
        var calls = 0

        override suspend fun latestReleaseTag(): String? {
            calls++
            return tag
        }
    }

    private fun checker(settings: FakeSettingsRepository, releases: FakeReleases, installed: String = "0.1.0") =
        UpdateChecker(settings, releases, installed) { now }

    @Test
    fun firstOpenChecksAndKeepsTheLatestVersion() = runTest {
        val settings = FakeSettingsRepository()
        val releases = FakeReleases("v0.2.0")

        checker(settings, releases).checkIfDue()

        assertEquals(1, releases.calls)
        assertEquals(now, settings.settings.value!!.updateCheckedAt)
        assertEquals("0.2.0", settings.settings.value!!.latestReleaseVersion)
    }

    @Test
    fun doesNotCheckAgainWithin24Hours() = runTest {
        val settings = FakeSettingsRepository(Settings(updateCheckedAt = now.minus(Duration.ofHours(23))))
        val releases = FakeReleases("v0.2.0")

        checker(settings, releases).checkIfDue()

        assertEquals(0, releases.calls)
    }

    @Test
    fun doesNotCheckWhenAutoCheckIsOff() = runTest {
        val settings = FakeSettingsRepository(Settings(updateCheckEnabled = false))
        val releases = FakeReleases("v0.2.0")

        checker(settings, releases).checkIfDue()

        assertEquals(0, releases.calls)
        assertNull(settings.settings.value!!.latestReleaseVersion)
    }

    @Test
    fun offlineLeavesNothingAndRetriesOnTheNextOpen() = runTest {
        val settings = FakeSettingsRepository()
        val releases = FakeReleases(null)
        val checker = checker(settings, releases)

        checker.checkIfDue()
        assertNull(settings.settings.value!!.updateCheckedAt)

        releases.tag = "v0.2.0"
        checker.checkIfDue()
        assertEquals(2, releases.calls)
        assertEquals("0.2.0", settings.settings.value!!.latestReleaseVersion)
    }

    @Test
    fun aTagOutsideTheVersionRuleCountsAsAFailure() = runTest {
        val settings = FakeSettingsRepository()

        assertEquals(UpdateCheckResult.Failed, checker(settings, FakeReleases("nightly")).checkNow())
        assertNull(settings.settings.value!!.updateCheckedAt)
    }

    @Test
    fun manualCheckIgnoresTheAutoCheckSettingAndInterval() = runTest {
        val settings = FakeSettingsRepository(Settings(updateCheckEnabled = false, updateCheckedAt = now.minusSeconds(60)))
        val releases = FakeReleases("v0.2.0")

        val result = checker(settings, releases).checkNow()

        assertEquals(UpdateCheckResult.Available(ReleaseVersion(0, 2, 0)), result)
        assertEquals(1, releases.calls)
    }

    @Test
    fun manualCheckReportsUpToDateAndFailure() = runTest {
        assertEquals(UpdateCheckResult.UpToDate, checker(FakeSettingsRepository(), FakeReleases("v0.1.0")).checkNow())
        assertEquals(UpdateCheckResult.UpToDate, checker(FakeSettingsRepository(), FakeReleases("v0.2.0-rc.1")).checkNow())
        assertEquals(UpdateCheckResult.Failed, checker(FakeSettingsRepository(), FakeReleases(null)).checkNow())
    }

    @Test
    fun manualCheckStillReportsASkippedVersion() = runTest {
        val settings = FakeSettingsRepository(Settings(skippedReleaseVersion = "0.2.0"))

        val result = checker(settings, FakeReleases("v0.2.0")).checkNow()

        assertEquals(UpdateCheckResult.Available(ReleaseVersion(0, 2, 0)), result)
    }
}
