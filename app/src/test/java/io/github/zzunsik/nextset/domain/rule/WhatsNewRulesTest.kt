package io.github.zzunsik.nextset.domain.rule

import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsNewRulesTest {
    private val versions = listOf(ReleaseVersion(0, 2, 0), ReleaseVersion(0, 3, 0))

    private fun decide(installed: String, seen: String?, fresh: Boolean = false) = whatsNewDecision(installed, seen, fresh, versions)

    @Test
    fun aFreshInstallRecordsTheVersionWithoutACard() {
        assertEquals(WhatsNewDecision.RecordInstalled("0.2.0"), decide("0.2.0", seen = null, fresh = true))
    }

    @Test
    fun anUpdateFromAVersionWithoutTheValueShowsTheCard() {
        assertEquals(WhatsNewDecision.Show("0.2.0"), decide("0.2.0", seen = null))
    }

    @Test
    fun aSeenVersionIsNotShownAgain() {
        assertEquals(WhatsNewDecision.None, decide("0.2.0", seen = "0.2.0"))
        assertEquals(WhatsNewDecision.None, decide("0.2.0", seen = "0.2.0", fresh = true))
    }

    @Test
    fun aPatchReleaseWithoutTextShowsNothing() {
        assertEquals(WhatsNewDecision.None, decide("0.2.1", seen = "0.2.0"))
    }

    @Test
    fun skippingVersionsShowsTheHighestPreparedOne() {
        assertEquals(WhatsNewDecision.Show("0.2.0"), decide("0.2.1", seen = null))
        assertEquals(WhatsNewDecision.Show("0.3.0"), decide("0.3.1", seen = "0.1.0"))
    }

    @Test
    fun aReleaseCandidateShowsTheStableTextOnce() {
        assertEquals(WhatsNewDecision.Show("0.2.0"), decide("0.2.0-rc.1", seen = "0.1.0"))
        assertEquals(WhatsNewDecision.RecordInstalled("0.2.0"), decide("0.2.0-rc.1", seen = null, fresh = true))
        assertEquals(WhatsNewDecision.None, decide("0.2.0", seen = "0.2.0"))
    }

    @Test
    fun anInstalledVersionBelowEveryTextShowsNothing() {
        assertEquals(WhatsNewDecision.None, decide("0.1.0", seen = null))
    }

    @Test
    fun anUnreadableInstalledVersionShowsNothing() {
        assertEquals(WhatsNewDecision.None, decide("", seen = null))
        assertEquals(WhatsNewDecision.None, decide("0.2.0-beta", seen = null, fresh = true))
    }
}
