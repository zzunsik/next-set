package io.github.zzunsik.nextset

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 네트워크에 접속하는 코드는 `data/update/GitHubReleaseRepository.kt` 하나에만 둔다(DATA-02, #131).
 * 인터넷 권한은 앱 전체에 주어지므로, 다른 곳에서 접속하는 코드가 생기면 권한 검사로는 잡지 못한다. 소스를 읽어 막는다.
 */
class NetworkAccessTest {
    @Test
    fun onlyTheReleaseRepositoryTouchesTheNetwork() {
        val root = File("src/main/java/io/github/zzunsik/nextset")
        assertTrue("소스 폴더를 찾지 못했다: ${root.absolutePath}", root.isDirectory)

        val users = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file -> file.readLines().any(::touchesNetwork) }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .toSortedSet()

        assertEquals(sortedSetOf(ALLOWED), users)
    }

    @Test
    fun detectsNetworkCode() {
        listOf(
            "import java.net.HttpURLConnection",
            "import java.net.URL",
            "import java.net.Socket",
            "import javax.net.ssl.HttpsURLConnection",
            "import okhttp3.OkHttpClient",
            "val c = java.net.URL(x).openConnection()",
            "val c = url.openStream()",
        ).forEach { assertTrue(it, touchesNetwork(it)) }
        listOf(
            "import java.net.URI",
            "import android.net.Uri",
            "uriHandler.openUri(url)",
        ).forEach { assertTrue(it, !touchesNetwork(it)) }
    }

    private fun touchesNetwork(line: String): Boolean {
        val text = line.trim()
        if (text.startsWith("//") || text.startsWith("*")) return false
        return NETWORK.any { it.containsMatchIn(text) }
    }

    private companion object {
        const val ALLOWED = "data/update/GitHubReleaseRepository.kt"

        val NETWORK = listOf(
            Regex("""\bjava\.net\.(?!URI\b|URISyntaxException\b)"""),
            Regex("""\bjavax\.net\."""),
            Regex("""\bokhttp3?\b"""),
            Regex("""\bHttps?URLConnection\b"""),
            Regex("""\.openConnection\("""),
            Regex("""\.openStream\("""),
            Regex("""\bSocket\("""),
        )
    }
}
