package io.github.zzunsik.nextset.domain.rule

/**
 * 업데이트 뒤 홈에 보이는 새 기능 카드(WN-01~WN-03, docs/DESIGN.md "홈").
 *
 * 안내 문구를 준비한 버전만 카드가 있다. 문구는 문자열 리소스에 버전마다 두고 화면이 [WHATS_NEW_VERSIONS]와 짝을 맞춘다.
 * 중간번호 릴리스(끝번호 0)는 문구가 있어야 한다. 끝번호 릴리스는 없어도 된다.
 */
val WHATS_NEW_VERSIONS: List<ReleaseVersion> = listOf(
    ReleaseVersion(0, 2, 0),
    ReleaseVersion(0, 2, 1),
)

/** 새 기능 카드를 어떻게 할지. */
sealed interface WhatsNewDecision {
    /** 카드를 보이지 않는다. */
    data object None : WhatsNewDecision

    /** 처음 설치했다. 카드 없이 [versionName]을 본 것으로 남긴다. */
    data class RecordInstalled(val versionName: String) : WhatsNewDecision

    /** [versionName]의 카드를 보인다. */
    data class Show(val versionName: String) : WhatsNewDecision
}

/**
 * 설치된 버전([installed]), 카드를 본 마지막 버전([seen]), 처음 설치인지([isFreshInstall])로 정한다.
 *
 * - [seen]이 없고 처음 설치했으면 카드 없이 지금 버전을 남긴다. [seen]이 없는데 업데이트했으면 이 값이 없던 버전
 *   (0.1.0)에서 올라온 것이라 가장 낮은 버전부터 본다.
 * - [seen] 초과, [installed] 이하에서 문구를 준비한 버전 가운데 가장 높은 것을 보인다. 0.1.0에서 0.2.1로 바로 올라오면
 *   0.2.1의 카드만 보인다.
 * - 시험판(`0.2.0-rc.1`)은 같은 자리의 정식판 문구를 보인다. 정식판으로 올라와도 이미 본 카드는 다시 보이지 않는다.
 */
fun whatsNewDecision(installed: String, seen: String?, isFreshInstall: Boolean, versions: List<ReleaseVersion> = WHATS_NEW_VERSIONS): WhatsNewDecision {
    val installedVersion = ReleaseVersion.parse(installed)?.copy(rc = null) ?: return WhatsNewDecision.None
    if (seen == null && isFreshInstall) return WhatsNewDecision.RecordInstalled(installedVersion.name)
    val seenVersion = seen?.let(ReleaseVersion::parse)?.copy(rc = null)
    val shown = versions
        .filter { it <= installedVersion && (seenVersion == null || it > seenVersion) }
        .maxOrNull()
        ?: return WhatsNewDecision.None
    return WhatsNewDecision.Show(shown.name)
}
