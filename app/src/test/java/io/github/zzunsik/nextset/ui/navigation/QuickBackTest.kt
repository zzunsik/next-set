package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.ROUTINE_LIST_TAG
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 화면이 열리는 도중에 뒤로 갔을 때의 버튼(#232).
 *
 * 뒤로 돌아온 화면의 "새 루틴", "빈 운동", 루틴 시작은 바로 다시 눌린다. 두 번 눌러 둘이 생기지 않는 것(#103)은 그대로다.
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 시계를 멈춰 전환 중간에 누른다. 이름은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class QuickBackTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db

    /** 머리의 "새 루틴" 버튼. 목록의 "새 루틴" 행에는 보조 줄이 함께 있다. */
    private val newRoutine = texts("새 루틴 버튼") { it == listOf("새 루틴") } and hasClickAction()
    private val startEmpty by lazy { hasText(compose.activity.getString(R.string.home_start_empty)) and hasClickAction() }
    private val nameField = hasSetTextAction()

    private fun texts(name: String, predicate: (List<String>) -> Boolean) = SemanticsMatcher(name) { node ->
        predicate(node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text })
    }

    private fun show() {
        runBlocking {
            listOf("가슴" to BENCH, "등" to PULL_UP).forEach { (name, exercise) ->
                db.routines.addRoutineExercise(db.routines.addRoutine(name), exercise, 2)
            }
        }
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

    private fun openHome() {
        show()
        // "빈 운동"과 "새 루틴"이 한 화면에 함께 보인다.
        waitFor(startEmpty)
        waitFor(newRoutine)
    }

    private fun openRoutineTab() {
        show()
        tap(hasText("루틴") and isSelectable())
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        compose.waitUntil(TIMEOUT) { count(hasTestTag(HOME_LIST_TAG)) == 0 }
    }

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(matcher.description, TIMEOUT) { count(matcher) > 0 }

    /** 지금 그려진 버튼의 클릭 동작을 부른다. 프레임을 넘기지 않는다. */
    private fun tap(matcher: SemanticsMatcher) {
        val action = compose.onNode(matcher).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread { action() }
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** 데이터베이스를 쓰고 화면 상태가 따라올 시간을 준다. 시계를 멈췄으면 프레임은 그리지 않는다. */
    private fun settle() = repeat(15) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    /** [opening]을 하고 [afterMs]만큼만 전환한 뒤 뒤로 간다. 전환이 끝나지 않은 채로 돌아온다. 0이면 새 화면을 그리지 않고 뒤로 간다. */
    private fun openAndGoBack(afterMs: Long, opening: () -> Unit) {
        compose.mainClock.autoAdvance = false
        opening()
        settle()
        if (afterMs > 0) compose.mainClock.advanceTimeBy(afterMs)
        back()
        settle()
        compose.mainClock.advanceTimeBy(FRAME_MS * 2)
        settle()
    }

    private fun resumeClock() {
        compose.mainClock.autoAdvance = true
        settle()
    }

    private fun names() = runBlocking { db.routines.observeRoutines().first() }.map { it.name }

    private fun inProgressRoutine() = runBlocking { db.workouts.observeInProgressWorkout().first() }

    private fun assertNewRoutineOpensAgain(afterMs: Long) {
        openAndGoBack(afterMs) { tap(newRoutine) }
        tap(newRoutine)
        resumeClock()
        assertEquals("새 루틴의 편집이 다시 열린다", 1, count(nameField))
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    // --- #232 뒤로 돌아온 화면의 버튼

    @Test
    fun homeNewRoutineWorksRightAfterGoingBackEarlyInTheTransition() {
        openHome()
        assertNewRoutineOpensAgain(50)
    }

    @Test
    fun homeNewRoutineWorksRightAfterGoingBackLateInTheTransition() {
        openHome()
        assertNewRoutineOpensAgain(300)
    }

    @Test
    fun routineTabNewRoutineWorksRightAfterGoingBack() {
        openRoutineTab()
        assertNewRoutineOpensAgain(100)
    }

    @Test
    fun startEmptyWorksRightAfterGoingBackFromANewRoutine() {
        openHome()
        openAndGoBack(100) { tap(newRoutine) }
        tap(startEmpty)
        resumeClock()
        assertTrue("빈 운동이 시작된다", inProgressRoutine() != null)
        assertEquals("운동 중 화면이 열린다", 0, count(hasTestTag(HOME_LIST_TAG)))
    }

    @Test
    fun startingARoutineWorksRightAfterGoingBackFromAnEmptyWorkout() {
        openHome()
        openAndGoBack(100) { tap(startEmpty) }
        tap(hasText("등") and hasClickAction())
        resumeClock()
        assertEquals("등", inProgressRoutine()?.routineName)
        assertEquals("운동 중 화면이 열린다", 0, count(hasTestTag(HOME_LIST_TAG)))
    }

    @Test
    fun startEmptyWorksRightAfterGoingBackFromAStartedRoutine() {
        openHome()
        openAndGoBack(100) { tap(hasText("등") and hasClickAction()) }
        tap(startEmpty)
        resumeClock()
        val workout = inProgressRoutine()
        assertTrue("빈 운동이 시작된다", workout != null && workout.routineName == null)
        assertEquals("운동 중 화면이 열린다", 0, count(hasTestTag(HOME_LIST_TAG)))
    }

    /** 저장 중에도, 편집이 열리는 전환 중에도 두 번째 누르기는 받지 않는다(#103). 돌아온 뒤의 두 번 누르기도 같다. */
    @Test
    fun repeatedTapsStillCreateOneRoutine() {
        openHome()
        openAndGoBack(100) { tap(newRoutine) }
        tap(newRoutine)
        tap(newRoutine)
        settle()
        compose.mainClock.advanceTimeBy(100)
        tap(newRoutine)
        tap(startEmpty)
        resumeClock()
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
        assertEquals("전환 중에 누른 빈 운동은 시작하지 않는다", null, inProgressRoutine())
    }

    private companion object {
        const val TIMEOUT = 5_000L
        const val FRAME_MS = 16L
    }
}
