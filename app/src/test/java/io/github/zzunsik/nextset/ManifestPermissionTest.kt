package io.github.zzunsik.nextset

import android.content.pm.PackageManager
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 앱이 요청하는 권한은 `config/allowed-permissions.txt`와 정확히 같다(DATA-02).
 * 인터넷은 새 버전 확인에만 쓴다(#131). 의존성이 다른 권한을 끌어오거나 권한이 빠지면 실패한다.
 * Robolectric은 병합된 매니페스트를 읽는다. 릴리스 빌드의 매니페스트와 APK는 CI가 같은 목록으로 따로 검사한다.
 */
@RunWith(RobolectricTestRunner::class)
class ManifestPermissionTest {
    @Test
    fun requestsExactlyTheAllowedPermissions() {
        val app = RuntimeEnvironment.getApplication()
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions.orEmpty().toSortedSet()

        assertEquals(allowedPermissions().toSortedSet(), requested)
    }

    @Test
    fun allowListContainsInternetOnlyForUpdateCheck() {
        assertTrue(android.Manifest.permission.INTERNET in allowedPermissions())
    }

    private fun allowedPermissions(): List<String> {
        val file = File("../config/allowed-permissions.txt")
        assertTrue("허용 목록을 찾지 못했다: ${file.absolutePath}", file.isFile)
        // 허용 목록의 ${applicationId}는 검사하는 빌드의 패키지 이름이다(디버그는 .debug가 붙는다, #176).
        val applicationId = RuntimeEnvironment.getApplication().packageName
        return file.readLines().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.replace("\${applicationId}", applicationId) }
    }
}
