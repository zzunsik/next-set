package io.github.zzunsik.nextset.ui.routine

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.TestExercises.SQUAT
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 앱의 화면 이동 그대로 루틴 탭을 쓴다(RTN-05, RTN-06, #220). 저장소는 메모리 데이터베이스의 진짜 구현이다.
 * 루틴 이름은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class RoutineListNavigationTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** 메모리 데이터베이스. Compose 규칙보다 바깥이라 화면이 사라진 뒤에 닫힌다. */
    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db

    private fun show() {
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

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(matcher.description, TIMEOUT) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) = compose.waitUntil(what, TIMEOUT) { condition() }

    private fun tab(name: String) = hasText(name) and isSelectable()

    private fun select(name: String) = compose.onNode(tab(name)).performClick()

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun seedThree(): List<Long> = runBlocking {
        listOf("가슴" to BENCH, "등" to PULL_UP, "하체" to SQUAT).map { (name, exercise) ->
            db.routines.addRoutine(name).also { db.routines.addRoutineExercise(it, exercise, 2) }
        }
    }

    private fun openTab() {
        select("루틴")
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
    }

    private fun names() = runBlocking { db.routines.observeRoutines().first() }.map { it.name }

    /** 화면에 그려진 루틴 행의 순번과 이름. 위에서부터. */
    private fun rows(): List<String> = compose.onAllNodes(hasText("종목 1개", substring = true)).fetchSemanticsNodes()
        .sortedBy { it.positionInRoot.y }
        .map { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().take(2).joinToString(" ") { it.text } }

    private fun menu(routine: String, item: String) {
        compose.onNodeWithContentDescription("$routine 메뉴").performClick()
        compose.onNodeWithText(item).performClick()
    }

    /** 데이터베이스를 읽고 목록이 움직일 시간을 준다. 데이터베이스는 Compose가 기다리지 않는 스레드에서 돈다. */
    private fun settle() = repeat(20) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    @Test
    fun tabShowsRoutinesAndBackReturnsHome() {
        seedThree()
        show()
        openTab()
        assertEquals(listOf("01 가슴", "02 등", "03 하체"), rows())
        back()
        waitFor(hasTestTag(HOME_LIST_TAG))
        compose.onNodeWithTag(ROUTINE_LIST_TAG).assertDoesNotExist()
    }

    @Test
    fun rowOpensTheEditorAndBackReturnsToTheTab() {
        seedThree()
        show()
        openTab()
        compose.onNodeWithText("등").performClick()
        waitFor(hasSetTextAction() and hasText("등"))
        compose.onNodeWithText("루틴 편집").assertIsDisplayed()
        compose.onNode(tab("루틴")).assertDoesNotExist()
        assertNull("운동을 시작하지 않는다", runBlocking { db.workouts.observeInProgressWorkout().first() })

        back()
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        compose.onNode(tab("루틴")).assertIsDisplayed()
        compose.onNodeWithTag(HOME_LIST_TAG).assertDoesNotExist()
    }

    @Test
    fun pinningMovesTheMarkAndTheHomeCard() {
        seedThree()
        show()
        openTab()
        waitFor(hasText("가슴") and hasText("다음 루틴 · 종목 1개"))
        menu("하체", "맨 위에 올리기")
        waitFor(hasText("하체") and hasText("직접 고름 · 종목 1개"))
        compose.onNodeWithText("다음 루틴", substring = true).assertDoesNotExist()

        select("홈")
        waitFor(hasText("직접 고름"))
        compose.onNodeWithContentDescription("맨 위 루틴 하체 메뉴").assertIsDisplayed()

        openTab()
        menu("하체", "자동 순서로")
        waitFor(hasText("가슴") and hasText("다음 루틴 · 종목 1개"))
        compose.onNodeWithText("직접 고름", substring = true).assertDoesNotExist()
    }

    @Test
    fun topMarkStaysWhileAWorkoutIsInProgress() {
        val (chest) = seedThree()
        runBlocking { db.workouts.startFromRoutine(chest, at(0)) }
        show()
        waitFor(hasText("이어서 하기"))
        openTab()
        waitFor(hasText("가슴") and hasText("다음 루틴 · 종목 1개"))
    }

    @Test
    fun movedOrderIsSavedAndSharedWithHome() {
        seedThree()
        show()
        openTab()
        compose.onNodeWithText("순서 편집").performClick()
        val moveUp = compose.onNodeWithText("하체").fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "위로 옮기기" }
        compose.runOnIdle { moveUp.action() }
        waitUntil("순서를 저장한다") { names() == listOf("가슴", "하체", "등") }

        select("홈")
        waitFor(hasTestTag(HOME_LIST_TAG))
        listOf("01" to "가슴", "02" to "하체", "03" to "등").forEach { (number, name) ->
            compose.onNodeWithTag(HOME_LIST_TAG).performScrollToNode(hasText(number) and hasText(name))
        }
    }

    @Test
    fun reorderingSurvivesTheEditorButNotAnotherTab() {
        seedThree()
        show()
        openTab()
        compose.onNodeWithText("순서 편집").performClick()
        compose.onNodeWithText("등").performClick()
        waitFor(hasSetTextAction())
        back()
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        compose.onNodeWithText("완료").assertIsDisplayed()
        compose.onNodeWithContentDescription("등 지우기").assertIsDisplayed()

        select("기록")
        waitFor(hasText("지난 운동 적기"))
        openTab()
        compose.onNodeWithText("순서 편집").assertIsDisplayed()
        compose.onNodeWithText("완료").assertDoesNotExist()
    }

    @Test
    fun deletingWhileReorderingAsksAndEndsAtOneRoutine() {
        runBlocking { listOf("가슴", "등").forEach { db.routines.addRoutine(it) } }
        show()
        openTab()
        compose.onNodeWithText("순서 편집").performClick()
        compose.onNodeWithContentDescription("등 지우기").performClick()
        waitFor(hasText("이 루틴을 지울까요? 운동 기록은 남아요."))
        compose.onNodeWithText("취소").performClick()
        waitUntil("물음이 닫힌다") { compose.onAllNodes(hasText("취소")).fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf("가슴", "등"), names())

        compose.onNodeWithContentDescription("등 지우기").performClick()
        waitFor(hasText("취소"))
        compose.onNodeWithText("지우기").performClick()
        waitFor(hasContentDescription("가슴 메뉴"))
        assertEquals(listOf("가슴"), names())
        compose.onNodeWithText("완료").assertDoesNotExist()
        compose.onNodeWithText("순서 편집").assertDoesNotExist()
    }

    // 새 루틴(RTN-01, #211)

    private fun seedMany() = runBlocking { (1..20).forEach { db.routines.addRoutine("루틴 $it") } }

    @Test
    fun newRoutineReturnsToTheTabWithItsRowShown() {
        seedMany()
        show()
        openTab()
        compose.onNodeWithText("새 루틴").performClick()
        waitFor(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput("전신")
        back()
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        waitFor(hasText("21") and hasText("전신"))
        settle()
        compose.onNode(hasText("21") and hasText("전신")).assertIsDisplayed()
    }

    @Test
    fun leavingANewRoutineBlankLeavesNothingAndKeepsThePlace() {
        seedMany()
        show()
        openTab()
        compose.onNodeWithTag(ROUTINE_LIST_TAG).performScrollToNode(hasText("루틴 10"))
        val before = compose.onNodeWithText("루틴 10").getUnclippedBoundsInRoot().top
        compose.onNodeWithText("새 루틴").performClick()
        waitFor(hasSetTextAction())
        back()
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        settle()
        assertEquals((1..20).map { "루틴 $it" }, names())
        assertEquals(before, compose.onNodeWithText("루틴 10").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun tappingNewRoutineTwiceCreatesOne() {
        seedThree()
        show()
        openTab()
        val tap = compose.onNodeWithText("새 루틴").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread {
            tap()
            tap()
        }
        waitFor(hasSetTextAction())
        settle()
        assertEquals(listOf("가슴", "등", "하체", "새 루틴"), names())
    }

    @Test
    fun emptyTabCreatesTheFirstRoutine() {
        show()
        select("루틴")
        compose.waitUntil("루틴 탭의 빈 상태", TIMEOUT) { compose.onAllNodes(hasTestTag(HOME_LIST_TAG)).fetchSemanticsNodes().isEmpty() }
        waitFor(hasText("아직 루틴이 없어요."))
        compose.onNodeWithText("루틴 만들기").performClick()
        waitFor(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput("전신")
        back()
        waitFor(hasText("01") and hasText("전신"))
        compose.onNode(tab("루틴")).assertIsDisplayed()
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
