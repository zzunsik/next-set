package io.github.zzunsik.nextset.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 홈의 새 버전 안내 줄과 확인 대화상자(UPD-05). */
@RunWith(RobolectricTestRunner::class)
class HomeUpdateDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val opened = mutableListOf<String>()
    private val skipped = mutableListOf<String>()

    private fun show(uriHandler: UriHandler = handler { opened += it }) {
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                NextSetTheme {
                    HomeScreen(
                        state = HomeSamples.many.copy(update = "0.2.0"),
                        now = HomeSamples.now,
                        today = HomeSamples.today,
                        actions = HomeActions(onSkipUpdate = { skipped += it }),
                    )
                }
            }
        }
    }

    private fun handler(open: (String) -> Unit) = object : UriHandler {
        override fun openUri(uri: String) = open(uri)
    }

    @Test
    fun noticeOpensTheReleasePageAfterTheBackupReminder() {
        show()
        compose.onNodeWithText("새 버전 0.2.0이 나왔어요.").performClick()
        compose.onNodeWithText("설정 > 백업에서 백업 파일을 내보내 두세요", substring = true).assertIsDisplayed()

        compose.onNodeWithText("받으러 가기").performClick()

        assertEquals(listOf("https://github.com/zzunsik/next-set/releases/tag/v0.2.0"), opened)
        compose.onNodeWithText("받으러 가기").assertDoesNotExist()
    }

    @Test
    fun skipHidesThisVersion() {
        show()
        compose.onNodeWithText("새 버전 0.2.0이 나왔어요.").performClick()
        compose.onNodeWithText("이 버전 건너뛰기").performClick()

        assertEquals(listOf("0.2.0"), skipped)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun closeDoesNothing() {
        show()
        compose.onNodeWithText("새 버전 0.2.0이 나왔어요.").performClick()
        compose.onNodeWithText("닫기").performClick()

        assertEquals(emptyList<String>(), skipped)
        assertEquals(emptyList<String>(), opened)
        compose.onNodeWithText("새 버전 0.2.0이 나왔어요.").assertIsDisplayed()
    }

    @Test
    fun withoutABrowserShowsTheLinkMessage() {
        show(handler { throw IllegalArgumentException("no activity") })
        compose.onNodeWithText("새 버전 0.2.0이 나왔어요.").performClick()
        compose.onNodeWithText("받으러 가기").performClick()

        compose.onNodeWithText("주소를 열 브라우저를 찾지 못했어요.", substring = true).assertIsDisplayed()
    }
}
