package io.github.zzunsik.nextset.ui.update

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import io.github.zzunsik.nextset.domain.rule.ReleaseVersion
import io.github.zzunsik.nextset.domain.rule.WHATS_NEW_VERSIONS
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 새 기능 문구(WN-03). 문구를 준비한 버전마다 문자열이 있고, 중간번호 릴리스는 문구가 있어야 한다. */
@RunWith(RobolectricTestRunner::class)
class WhatsNewTextTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun everyPreparedVersionHasThreeToFourLines() {
        WHATS_NEW_VERSIONS.forEach { version ->
            val res = whatsNewItemsRes(version.name)
            assertNotNull("${version.name}의 문구가 없다", res)
            val lines = context.resources.getStringArray(res!!)
            assertTrue("${version.name}의 문구는 3~4줄이어야 한다: ${lines.size}", lines.size in 3..4)
        }
    }

    @Test
    fun aMinorReleaseHasPreparedText() {
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        val version = requireNotNull(ReleaseVersion.parse(installed)) { "versionName을 읽지 못했다: $installed" }.copy(rc = null)
        if (version.patch != 0 || version < ReleaseVersion(0, 2, 0)) return
        assertTrue("중간번호 릴리스 ${version.name}의 새 기능 문구가 없다(WHATS_NEW_VERSIONS)", version in WHATS_NEW_VERSIONS)
    }
}
