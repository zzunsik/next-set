package io.github.zzunsik.nextset.ui.history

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
import androidx.compose.ui.text.AnnotatedString
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 기록이 없을 때의 "홈으로"는 기록 화면이 스택의 맨 위일 때만 움직인다(#239).
 * 홈으로 가는 전환 중에는 사라지는 기록 화면이 아직 그려져 있어 "홈으로"가 또 눌린다. 그사이 연 화면을 닫으면 안 된다.
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 시계를 멈춰 한 전환 안에서 이어 누른다. 이름은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class HistoryGoHomeTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db

    private val home = hasTestTag(HOME_LIST_TAG)
    private val nameField = hasSetTextAction()
    private val goHome by lazy { button(R.string.history_go_home) }
    private val startEmpty by lazy { button(R.string.home_start_empty) }
    private val finishWorkout by lazy { hasText(string(R.string.workout_finish)) }
    private val licenses by lazy { hasText(string(R.string.settings_licenses)) }

    /** 머리의 "새 루틴" 버튼. 목록의 "새 루틴" 행에는 보조 줄이 함께 있다. */
    private val newRoutine = SemanticsMatcher("새 루틴 버튼") { node ->
        node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } == listOf("새 루틴")
    } and hasClickAction()

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button(id: Int) = hasText(string(id)) and hasClickAction()

    private fun tab(id: Int) = hasText(string(id)) and isSelectable()

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(matcher.description, TIMEOUT) { count(matcher) > 0 }

    /** 지금 그려진 버튼의 클릭 동작을 부른다. 프레임을 넘기지 않는다. */
    private fun tap(matcher: SemanticsMatcher) {
        val action = compose.onNode(matcher).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread { action() }
    }

    private fun type(name: String) {
        val setText = compose.onNode(nameField).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        compose.runOnUiThread { setText(AnnotatedString(name)) }
    }

    /** 데이터베이스를 쓰고 화면 상태가 따라올 시간을 준다. 시계를 멈췄으면 프레임은 그리지 않는다. */
    private fun settle() = repeat(15) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    private fun resumeClock() {
        compose.mainClock.autoAdvance = true
        settle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    private fun names() = runBlocking { db.routines.observeRoutines().first() }.map { it.name }

    private fun inProgressId() = runBlocking { db.workouts.observeInProgressWorkout().first() }?.id

    /** 기록이 없는 기록 탭을 연다. 홈은 사라졌다. */
    private fun openEmptyHistory() {
        runBlocking { db.routines.addRoutineExercise(db.routines.addRoutine("가슴"), BENCH, 2) }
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
        waitFor(home)
        tap(tab(R.string.nav_history))
        waitFor(goHome)
        compose.waitUntil(TIMEOUT) { count(home) == 0 }
    }

    /** "홈으로"를 누르고 홈의 [next]가 그려질 때까지만 전환한다. 기록 화면도 아직 그려져 있다. */
    private fun goHomeUntilDrawn(next: SemanticsMatcher) {
        compose.mainClock.autoAdvance = false
        tap(goHome)
        advanceUntil(next)
        assertGoHomeIsStillDrawn()
    }

    private fun advanceUntil(matcher: SemanticsMatcher) {
        repeat(MAX_FRAMES) {
            if (count(matcher) > 0) return
            compose.mainClock.advanceTimeByFrame()
            settle()
        }
        assertEquals("${matcher.description}가 전환 안에 나온다", 1, count(matcher))
    }

    private fun assertGoHomeIsStillDrawn() = assertEquals("사라지는 기록 화면의 \"홈으로\"가 아직 있다", 1, count(goHome))

    /** "홈으로" → 홈의 "새 루틴" → 사라지는 중인 "홈으로"를 한 전환 안에서 누른다. */
    private fun tapGoHomeAgainOverANewRoutine() {
        openEmptyHistory()
        goHomeUntilDrawn(newRoutine)
        tap(newRoutine)
        settle()
        assertEquals("새 루틴이 저장됐다", listOf("가슴", "새 루틴"), names())
        assertGoHomeIsStillDrawn()
        tap(goHome)
        resumeClock()
    }

    @Test
    fun goHomeOpensHome() {
        openEmptyHistory()
        tap(goHome)
        settle()
        assertEquals("홈이 보인다", 1, count(home))
        assertEquals("기록 화면은 사라진다", 0, count(goHome))
    }

    @Test
    fun staleGoHomeKeepsTheNewRoutineEditorAndLeavesNoBlankRoutine() {
        tapGoHomeAgainOverANewRoutine()
        assertEquals("새 루틴의 편집이 열려 있다. 남은 루틴 ${names()}", 1, count(nameField))
        back()
        assertEquals("뒤로 가면 홈이다", 1, count(home))
        assertEquals("빈 새 루틴이 남지 않는다", listOf("가슴"), names())
    }

    @Test
    fun routineNamedAfterAStaleGoHomeIsKept() {
        tapGoHomeAgainOverANewRoutine()
        assertEquals("새 루틴의 편집이 열려 있다. 남은 루틴 ${names()}", 1, count(nameField))
        type("전신")
        settle()
        back()
        assertEquals(listOf("가슴", "전신"), names())
    }

    @Test
    fun goHomeTwiceStaysOnAWorkingHome() {
        openEmptyHistory()
        goHomeUntilDrawn(newRoutine)
        tap(goHome)
        resumeClock()
        assertEquals("홈이 보인다", 1, count(home))
        tap(newRoutine)
        settle()
        assertEquals("새 루틴의 편집이 열린다", 1, count(nameField))
    }

    @Test
    fun staleGoHomeKeepsTheTabOpenedFromTheBottomBar() {
        openEmptyHistory()
        goHomeUntilDrawn(newRoutine)
        tap(tab(R.string.nav_settings))
        settle()
        assertGoHomeIsStillDrawn()
        tap(goHome)
        resumeClock()
        assertEquals("설정에 머문다", 1, count(licenses))
        assertEquals("홈으로 가지 않는다", 0, count(home))
    }

    @Test
    fun staleGoHomeKeepsTheStartedWorkoutOpen() {
        openEmptyHistory()
        goHomeUntilDrawn(startEmpty)
        tap(startEmpty)
        settle()
        val started = inProgressId()
        assertNotNull("빈 운동이 시작됐다", started)
        assertGoHomeIsStillDrawn()
        tap(goHome)
        resumeClock()
        assertEquals("운동 중 화면에 머문다", 1, count(finishWorkout))
        assertEquals("운동이 그대로 진행 중이다", started, inProgressId())
    }

    private companion object {
        const val TIMEOUT = 5_000L
        const val MAX_FRAMES = 20
    }
}
