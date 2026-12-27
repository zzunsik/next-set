package io.github.zzunsik.nextset.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.zzunsik.nextset.domain.model.RestEndSound
import io.github.zzunsik.nextset.domain.model.ThemeMode
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 설정의 "운동 중 소리"(SET-05, #155, #191). */
class SettingsRestEndSoundViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun choosingRestEndSoundSavesIt() = runTest {
        val repository = FakeSettingsRepository()
        val viewModel = SettingsViewModel(repository)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect() }
        assertEquals(RestEndSound.FOLLOW_RINGER, viewModel.uiState.value?.restEndSound)

        viewModel.onRestEndSoundChange(RestEndSound.ALWAYS)

        assertEquals(RestEndSound.ALWAYS, repository.observeSettings().first().restEndSound)
        assertEquals(RestEndSound.ALWAYS, viewModel.uiState.value?.restEndSound)
    }
}

@RunWith(RobolectricTestRunner::class)
class SettingsRestEndSoundScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun rowShowsTheValueAndDialogChoosesOne() {
        val chosen = mutableListOf<RestEndSound>()
        compose.setContent {
            NextSetTheme {
                SettingsScreen(
                    state = SettingsUiState(defaultRestSeconds = 120, themeMode = ThemeMode.SYSTEM),
                    versionName = "0.2.0",
                    onDefaultRestChange = {},
                    onThemeModeChange = {},
                    onOpenLicenses = {},
                    onOpenSourceCode = {},
                    onRestEndSoundChange = { chosen += it },
                )
            }
        }
        compose.onNodeWithText("운동 중 소리").assertExists()
        compose.onNodeWithText("벨소리 모드 따르기").performScrollTo().performClick()
        compose.onNodeWithText("휴식 타이머와 세트 타이머의 모든 소리에 적용돼요. 항상 울리기는 무음·진동 모드에서도 알람 음량으로 울려요. 방해 금지 모드에서는 울리지 않아요.").assertExists()
        compose.onNodeWithText("항상 울리기").performClick()
        assertEquals(listOf(RestEndSound.ALWAYS), chosen)
    }
}
