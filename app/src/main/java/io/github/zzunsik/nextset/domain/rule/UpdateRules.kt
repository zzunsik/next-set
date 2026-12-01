package io.github.zzunsik.nextset.domain.rule

import java.time.Duration
import java.time.Instant

/**
 * 릴리스 버전(`AGENTS.md` "릴리스" > "버전"). `MAJOR.MINOR.PATCH` 또는 시험판 `MAJOR.MINOR.PATCH-rc.N`이다.
 * 규칙은 `scripts/release-version.mjs`와 같다. 앞자리에 0을 붙이지 않고, MINOR와 PATCH는 0~99다.
 */
data class ReleaseVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    /** 시험판 번호(`-rc.N`). 정식판이면 null이다. */
    val rc: Int? = null,
) : Comparable<ReleaseVersion> {
    val isPrerelease: Boolean get() = rc != null

    /** `versionName`으로 적는다. 예: `0.2.0`, `0.2.0-rc.1`. */
    val name: String get() = "$major.$minor.$patch" + (rc?.let { "-rc.$it" } ?: "")

    /** 각 자리를 정수로 견준다(`0.10.0` > `0.9.0`). 같은 자리면 시험판이 정식판보다 낮다. */
    override fun compareTo(other: ReleaseVersion): Int = compareValuesBy(
        this,
        other,
        { it.major },
        { it.minor },
        { it.patch },
        { it.rc == null },
        { it.rc ?: 0 },
    )

    companion object {
        private const val NUM = "(0|[1-9][0-9]{0,8})"
        private val VERSION = Regex("^$NUM\\.$NUM\\.$NUM(?:-rc\\.([1-9][0-9]{0,8}))?$")

        /** `versionName`을 읽는다. 규칙에 맞지 않으면 null이다. */
        fun parse(name: String): ReleaseVersion? {
            val match = VERSION.matchEntire(name) ?: return null
            val (major, minor, patch, rc) = match.destructured
            val version = ReleaseVersion(major.toInt(), minor.toInt(), patch.toInt(), rc.takeIf { it.isNotEmpty() }?.toInt())
            return version.takeIf { it.minor <= 99 && it.patch <= 99 }
        }

        /** 태그(`v` + `versionName`)를 읽는다. `v`로 시작하지 않거나 규칙에 맞지 않으면 null이다. */
        fun parseTag(tag: String): ReleaseVersion? = if (tag.startsWith("v")) parse(tag.removePrefix("v")) else null
    }
}

/** 새 버전 확인 사이의 간격(UPD-01). */
val UPDATE_CHECK_INTERVAL: Duration = Duration.ofHours(24)

/**
 * 앱을 열 때 새 버전을 확인할 차례인지(UPD-01, UPD-02). 자동 확인을 껐으면 하지 않는다.
 * 확인한 적이 없거나 마지막 확인에서 [UPDATE_CHECK_INTERVAL]이 지났으면 한다.
 * 기기 시각이 마지막 확인보다 앞으로 돌아갔으면 간격을 잴 수 없으므로 한다.
 */
fun isUpdateCheckDue(enabled: Boolean, lastCheckedAt: Instant?, now: Instant): Boolean {
    if (!enabled) return false
    if (lastCheckedAt == null || now.isBefore(lastCheckedAt)) return true
    return Duration.between(lastCheckedAt, now) >= UPDATE_CHECK_INTERVAL
}

/**
 * 알릴 새 버전(UPD-04, UPD-05). 최신 릴리스 [latestVersionName]이 정식판이고 설치된 [installedVersionName]보다 높으며
 * 건너뛰기로 고른 [skippedVersionName]이 아니면 그 버전이다. 아니면 null이다.
 * 어느 쪽이든 버전 규칙에 맞지 않으면 알리지 않는다.
 */
fun availableUpdate(installedVersionName: String, latestVersionName: String?, skippedVersionName: String?): ReleaseVersion? {
    val latest = latestVersionName?.let(ReleaseVersion::parse) ?: return null
    val installed = ReleaseVersion.parse(installedVersionName) ?: return null
    if (latest.isPrerelease || latest <= installed) return null
    if (latest.name == skippedVersionName) return null
    return latest
}
