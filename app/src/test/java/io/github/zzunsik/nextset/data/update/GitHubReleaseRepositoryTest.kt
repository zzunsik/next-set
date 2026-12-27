package io.github.zzunsik.nextset.data.update

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 최신 릴리스 태그 읽기(UPD-03, UPD-06). 네트워크 없이 응답을 꾸민 연결로 본다. */
class GitHubReleaseRepositoryTest {
    private class FakeConnection(
        url: URL,
        private val code: Int,
        private val location: String?,
        private val failure: IOException? = null,
    ) : HttpURLConnection(url) {
        var disconnected = false

        override fun getResponseCode(): Int {
            failure?.let { throw it }
            return code
        }

        override fun getHeaderField(name: String?): String? = if (name == "Location") location else null

        override fun connect() = Unit

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy(): Boolean = false
    }

    private var opened: FakeConnection? = null
    private var savedHttpAgent: String? = null

    /** `http.agent`는 프로세스 전체가 함께 쓰므로 테스트가 끝나면 되돌린다. */
    @Before
    fun saveHttpAgent() {
        savedHttpAgent = System.getProperty("http.agent")
    }

    @After
    fun restoreHttpAgent() {
        val saved = savedHttpAgent
        if (saved == null) System.clearProperty("http.agent") else System.setProperty("http.agent", saved)
    }

    private fun repository(code: Int, location: String?, failure: IOException? = null) = GitHubReleaseRepository(
        open = { url -> FakeConnection(url, code, location, failure).also { opened = it } },
        dispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun readsTheTagFromTheRedirectWithoutFollowingIt() = runTest {
        val tag = repository(302, "https://github.com/zzunsik/next-set/releases/tag/v0.2.0").latestReleaseTag()

        assertEquals("v0.2.0", tag)
        val connection = opened!!
        assertEquals(GitHubReleaseRepository.LATEST_URL, connection.url.toString())
        assertEquals("HEAD", connection.requestMethod)
        assertFalse(connection.instanceFollowRedirects)
        assertFalse(connection.doOutput)
        assertTrue(connection.disconnected)
    }

    @Test
    fun noRedirectMeansNoRelease() = runTest {
        assertNull(repository(200, null).latestReleaseTag())
        assertNull(repository(404, null).latestReleaseTag())
        assertTrue(opened!!.disconnected)
    }

    @Test
    fun ignoresARedirectToAnotherPlace() = runTest {
        assertNull(repository(302, "https://github.com/zzunsik/next-set/releases").latestReleaseTag())
        assertNull(repository(302, "https://example.com/zzunsik/next-set/releases/tag/v9.9.9").latestReleaseTag())
        assertNull(repository(302, "https://github.com/zzunsik/next-set/releases/tag/v1.0.0/../../x").latestReleaseTag())
        assertNull(repository(302, null).latestReleaseTag())
    }

    @Test
    fun networkFailureIsNull() = runTest {
        assertNull(repository(0, null, IOException("offline")).latestReleaseTag())
        assertTrue(opened!!.disconnected)
        val unopened = GitHubReleaseRepository(open = { throw IOException("no route") }, dispatcher = Dispatchers.Unconfined)
        assertNull(unopened.latestReleaseTag())
    }

    @Test
    fun sendsAFixedUserAgentWithoutDeviceInfo() = runTest {
        repository(302, "https://github.com/zzunsik/next-set/releases/tag/v0.2.0").latestReleaseTag()

        // 정하지 않으면 Android 기본값 `Dalvik/2.1.0 (Linux; U; Android <버전>; <기기 모델> Build/<빌드>)`이 실린다(#182, DATA-02).
        val userAgent = opened!!.getRequestProperty("User-Agent")
        assertEquals("next-set", userAgent)
        for (deviceInfo in listOf("Dalvik", "Linux", "Android", "Build/")) {
            assertFalse("User-Agent에 $deviceInfo", userAgent.contains(deviceInfo))
        }
    }

    @Test
    fun fixesTheProxyUserAgentBeforeOpeningTheConnection() = runTest {
        // Android가 앱을 띄울 때 넣는 기본값의 꼴이다. 프록시로 가는 CONNECT에는 요청 헤더 대신 이 속성이 실린다(#198, DATA-02).
        System.setProperty("http.agent", "Dalvik/2.1.0 (Linux; U; Android 16; Test Model Build/TEST)")
        var agentWhenOpened: String? = null
        val repository = GitHubReleaseRepository(
            open = { url ->
                agentWhenOpened = System.getProperty("http.agent")
                FakeConnection(url, 302, "https://github.com/zzunsik/next-set/releases/tag/v0.2.0")
            },
            dispatcher = Dispatchers.Unconfined,
        )

        assertEquals("v0.2.0", repository.latestReleaseTag())
        assertEquals("next-set", agentWhenOpened)
    }
}
