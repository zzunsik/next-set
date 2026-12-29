package io.github.zzunsik.nextset.ui.settings

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import io.github.zzunsik.nextset.domain.model.ThemeMode
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 타이머 소리가 미디어 음량을 따르면서 "운동 중 소리" 설정을 없앴다(#214). */
@RunWith(RobolectricTestRunner::class)
class SettingsWorkoutSoundTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun thereIsNoWorkoutSoundRow() {
        compose.setContent {
            NextSetTheme {
                SettingsScreen(
                    state = SettingsUiState(defaultRestSeconds = 120, themeMode = ThemeMode.SYSTEM),
                    versionName = "0.2.1",
                    onDefaultRestChange = {},
                    onThemeModeChange = {},
                    onOpenLicenses = {},
                    onOpenSourceCode = {},
                )
            }
        }
        compose.onNodeWithText("세트 타이머 알림").assertIsDisplayed()
        for (gone in listOf("운동 중 소리", "휴식 끝 소리", "벨소리 모드 따르기", "항상 울리기")) {
            compose.onAllNodesWithText(gone).assertCountEquals(0)
        }
    }
}
