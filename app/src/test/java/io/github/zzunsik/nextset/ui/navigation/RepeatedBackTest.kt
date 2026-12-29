package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.ROUTINE_LIST_TAG
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 뒤로 가기가 화면이 다시 그려지기 전에 여러 번 와도 마지막 화면은 스택에 남는다(#237).
 * 스택이 비면 `NavDisplay`가 "backstack cannot be empty"로 앱을 멈춘다. 시계를 멈춰 다시 그리지 않은 채로 뒤로 간다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class RepeatedBackTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db

    private data class Key(val name: String) : NavKey

    private fun back(times: Int) = compose.runOnUiThread {
        repeat(times) { compose.activity.onBackPressedDispatcher.onBackPressed() }
    }

    private fun showStack(vararg names: String): MutableList<NavKey> {
        val stack = mutableStateListOf<NavKey>(*names.map(::Key).toTypedArray())
        compose.setContent {
            NextSetTheme {
                NextSetNavHost(backStack = stack, results = NavResults(), exerciseRepository = db.exercises) {
                    entry<Key> { Text(it.name) }
                }
            }
        }
        compose.waitForIdle()
        return stack
    }

    private fun assertBottomScreenIsLeft(times: Int, vararg names: String) {
        val stack = showStack(*names)
        compose.mainClock.autoAdvance = false
        back(times)
        assertEquals("마지막 화면은 남는다", listOf<NavKey>(Key(names.first())), stack.toList())
        assertFalse("앱이 닫히지 않는다", compose.activity.isFinishing)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(1, count(hasText(names.first())))
        back(1)
        assertTrue("다시 그려진 뒤의 뒤로 가기는 앱을 닫는다", compose.activity.isFinishing)
    }

    @Test
    fun threeBacksOverTwoScreensKeepTheBottomScreen() = assertBottomScreenIsLeft(3, "홈", "설정")

    @Test
    fun fourBacksOverThreeScreensKeepTheBottomScreen() = assertBottomScreenIsLeft(4, "홈", "설정", "라이선스")

    // --- 앱의 화면 이동

    private fun showApp() {
        compose.setContent {
            NextSetTheme {
                NextSetNavDisplay(
                    settingsRepository = db.settings,
                    licenseRepository = FakeLicenseRepository(),
                    exerciseRepository = db.exercises,
                    workoutRepository = db.workouts,
                    routineRepository = db.routines,
                    backupRepository = FakeBackupRepository(),
                )
            }
        }
        waitFor(hasTestTag(HOME_LIST_TAG))
    }

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(matcher.description, TIMEOUT) { count(matcher) > 0 }

    private fun tap(matcher: SemanticsMatcher) {
        val action = compose.onNode(matcher).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread { action() }
    }

    private fun openTab(name: String) {
        tap(hasText(name) and isSelectable())
        compose.waitUntil(TIMEOUT) { count(hasTestTag(HOME_LIST_TAG)) == 0 }
    }

    private fun settle() = repeat(15) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    /** 스택이 비었으면 다시 그릴 때 `NavDisplay`의 오류로 테스트가 끝난다. */
    private fun assertHomeIsShownAgain() {
        compose.mainClock.autoAdvance = true
        settle()
        assertFalse("앱이 닫히지 않는다", compose.activity.isFinishing)
        assertEquals("홈이 보인다", 1, count(hasTestTag(HOME_LIST_TAG)))
    }

    @Test
    fun repeatedBacksOnATabReturnToHome() {
        showApp()
        listOf("루틴", "기록", "설정").forEach { tab ->
            openTab(tab)
            compose.mainClock.autoAdvance = false
            back(4)
            assertHomeIsShownAgain()
        }
        back(1)
        assertTrue("홈에서 뒤로 가면 앱이 닫힌다", compose.activity.isFinishing)
    }

    /** 편집이 그려지기 전이라 편집의 `leave`가 아니라 스택이 뒤로 가기를 받는다. 뺀 편집의 빈 루틴은 버린다(#233). */
    @Test
    fun repeatedBacksBeforeANewRoutineIsDrawnLeaveNoBlankRoutine() {
        val before = listOf("가슴", "등")
        runBlocking { before.forEach { db.routines.addRoutine(it) } }
        showApp()
        openTab("루틴")
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        compose.mainClock.autoAdvance = false
        tap(newRoutine)
        settle()
        assertEquals("새 루틴이 저장됐다", before + "새 루틴", names())
        back(4)
        assertHomeIsShownAgain()
        assertEquals(0, count(hasSetTextAction()))
        assertEquals(before, names())
    }

    private val newRoutine = SemanticsMatcher("새 루틴 버튼") { node ->
        node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } == listOf("새 루틴")
    } and hasClickAction()

    private fun names() = runBlocking { db.routines.observeRoutines().first() }.map { it.name }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
