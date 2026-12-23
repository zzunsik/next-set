package io.github.zzunsik.nextset.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.domain.repository.ReleaseRepository
import io.github.zzunsik.nextset.domain.update.UpdateChecker
import io.github.zzunsik.nextset.ui.exercise.FakeExerciseRepository
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.routine.FakeRoutineRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 설정의 새 버전 행(UPD-02, UPD-05, UPD-06). 앱처럼 하단 내비게이션으로 설정을 연다. */
@RunWith(RobolectricTestRunner::class)
class SettingsUpdateCheckTest {
    @get:Rule(order = 1)
    val compose = createComposeRule()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = false)

    private val app = RuntimeEnvironment.getApplication()
    private val settings = FakeSettingsRepository()
    private val opened = mutableListOf<String>()

    private class FakeReleases(var tag: String?) : ReleaseRepository {
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun latestReleaseTag(): String? {
            gate?.await()
            return tag
        }
    }

    private val releases = FakeReleases("v0.2.0")

    private fun show() {
        compose.setContent {
            CompositionLocalProvider(
                LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) {
                        opened += uri
                    }
                },
            ) {
                NextSetTheme {
                    NextSetNavDisplay(
                        settingsRepository = settings,
                        licenseRepository = FakeLicenseRepository(),
                        exerciseRepository = FakeExerciseRepository(),
                        workoutRepository = dbRule.db.workouts,
                        routineRepository = FakeRoutineRepository(),
                        backupRepository = FakeBackupRepository(),
                        installedVersionName = "0.1.0",
                        updateChecker = UpdateChecker(settings, releases, "0.1.0"),
                    )
                }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(HOME_LIST_TAG)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(app.getString(R.string.nav_settings)).performClick()
    }

    /** 알림 줄이 행을 덮고 있을 수 있어 누르기 대신 클릭 동작을 직접 부른다. */
    private fun checkNow() {
        compose.onNodeWithText(app.getString(R.string.settings_update_check)).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun waitForText(text: String, substring: Boolean = false) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun availableVersionLeadsToTheReleasePage() {
        show()
        checkNow()

        waitForText("새 버전 0.2.0이 있어요.")
        compose.onNodeWithText("보기").performClick()
        // 설정에서 연 대화상자에는 건너뛰기가 없다.
        compose.onNodeWithText("이 버전 건너뛰기").assertDoesNotExist()
        compose.onNodeWithText("받으러 가기").performClick()

        assertEquals(listOf("https://github.com/zzunsik/next-set/releases/tag/v0.2.0"), opened)
    }

    @Test
    fun upToDateAndFailureAreShownAsMessages() {
        releases.tag = "v0.1.0"
        show()
        checkNow()
        waitForText("지금 버전이 최신이에요.")

        releases.tag = null
        checkNow()
        waitForText("새 버전을 확인하지 못했어요.", substring = true)
    }

    @Test
    fun rowShowsCheckingAndIgnoresTapsMeanwhile() {
        val gate = CompletableDeferred<Unit>()
        releases.gate = gate
        show()
        checkNow()

        compose.onNodeWithText(app.getString(R.string.settings_update_checking)).assertIsDisplayed()
        gate.complete(Unit)
        waitForText("새 버전 0.2.0이 있어요.")
        compose.onNodeWithText(app.getString(R.string.settings_update_checking)).assertDoesNotExist()
    }

    @Test
    fun autoCheckCanBeTurnedOff() {
        show()
        compose.onNodeWithText(app.getString(R.string.settings_update_auto)).performScrollTo().performClick()
        compose.onNodeWithText(app.getString(R.string.settings_update_auto_note)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.settings_update_auto_off)).performClick()

        compose.waitUntil(5_000) { settings.settings.value?.updateCheckEnabled == false }
        assertFalse(settings.settings.value!!.updateCheckEnabled)
    }
}
