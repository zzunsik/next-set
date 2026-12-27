package io.github.zzunsik.nextset.data.update

import io.github.zzunsik.nextset.domain.repository.ReleaseRepository
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * GitHub의 최신 릴리스 태그를 읽는다(UPD-03). 앱에서 네트워크에 접속하는 곳은 이 파일 하나다(DATA-02).
 * `NetworkAccessTest`가 다른 파일에서 접속하는 코드를 찾는다.
 *
 * `releases/latest` 페이지는 최신 정식 릴리스의 `releases/tag/<태그>`로 넘겨 준다(302). 넘겨 주는 주소(`Location`)만 읽고
 * 따라가지 않는다. GitHub API(`api.github.com`)는 인증 없는 요청 수에 한도가 있어 쓰지 않는다(#113).
 * 요청은 본문 없는 HEAD 하나이고 기록과 설정을 싣지 않는다. 새 HTTP 라이브러리 없이 [HttpURLConnection]을 쓴다.
 * `User-Agent`는 고정값 [USER_AGENT]로 정한다. 정하지 않으면 Android 기본값에 기기 모델과 OS 버전이 실린다(#182).
 * HTTP 프록시를 거치면 플랫폼이 프록시로 보내는 CONNECT에 이 헤더 대신 시스템 속성 `http.agent`를 싣는다. 그래서 연결을 만들기
 * 전에 속성도 같은 값으로 정한다(#198). 속성은 프로세스 전체가 함께 쓰지만 앱에서 접속하는 곳이 여기뿐이라 되돌리지 않는다.
 *
 * @param open 주소로 연결을 만든다. 테스트가 네트워크 없이 응답을 꾸밀 때 바꾼다.
 */
internal class GitHubReleaseRepository(
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReleaseRepository {
    override suspend fun latestReleaseTag(): String? = withContext(dispatcher) {
        System.setProperty(HTTP_AGENT_PROPERTY, USER_AGENT)
        val connection = try {
            open(URL(LATEST_URL))
        } catch (_: IOException) {
            return@withContext null
        }
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "HEAD"
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", USER_AGENT)
            if (connection.responseCode !in 300..399) return@withContext null
            tagFromLocation(connection.getHeaderField("Location"))
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val LATEST_URL = "https://github.com/zzunsik/next-set/releases/latest"
        /** 기기·OS·앱 버전을 담지 않는 고정값이다(DATA-02). */
        const val USER_AGENT = "next-set"
        private const val HTTP_AGENT_PROPERTY = "http.agent"
        private const val TAG_PREFIX = "https://github.com/zzunsik/next-set/releases/tag/"
        private const val TIMEOUT_MILLIS = 10_000
        private val TAG = Regex("^[A-Za-z0-9._-]{1,64}$")

        /** 넘겨 준 주소가 이 저장소의 릴리스 태그 주소면 태그다. 아니면 null이다. */
        fun tagFromLocation(location: String?): String? {
            if (location == null || !location.startsWith(TAG_PREFIX)) return null
            return location.removePrefix(TAG_PREFIX).takeIf(TAG::matches)
        }
    }
}
