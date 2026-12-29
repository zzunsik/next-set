package io.github.zzunsik.nextset.ui.routine

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * "새 루틴"을 저장하는 사이 다른 화면으로 가거나 화면이 사라져 루틴 편집을 열지 못하면, 만든 빈 루틴이 남지 않는다(#223).
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 저장이 끝나는 때는 [SlowRoutineRepository]로 정한다.
 * 루틴 이름은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class NewRoutineNotOpenedTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db
    private val slow by lazy { SlowRoutineRepository(db.routines) }

    /** 루틴을 저장한 뒤 [finish]를 부를 때까지 식별자를 돌려주지 않는 저장소. */
    private class SlowRoutineRepository(private val real: RoutineRepository) : RoutineRepository by real {
        val saved = CompletableDeferred<Long>()
        private val gate = CompletableDeferred<Unit>()

        override suspend fun addRoutine(name: String): Long {
            val id = real.addRoutine(name)
            saved.complete(id)
            gate.await()
            return id
        }

        fun finish() = gate.complete(Unit)
    }

    /** 액티비티의 화면을 그린다. 액티비티를 다시 만든 뒤에도 부를 수 있게 규칙의 setContent를 쓰지 않는다. */
    private fun show() {
        compose.runOnUiThread {
            compose.activity.setContent {
                NextSetTheme {
                    NextSetNavDisplay(
                        settingsRepository = db.settings,
                        licenseRepository = FakeLicenseRepository(),
                        exerciseRepository = db.exercises,
                        workoutRepository = db.workouts,
                        routineRepository = slow,
                        backupRepository = FakeBackupRepository(),
                    )
                }
            }
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(matcher.description, TIMEOUT) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitUntilGone(matcher: SemanticsMatcher) {
        compose.waitUntil("${matcher.description} 없음", TIMEOUT) { compose.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }
    }

    private fun clickOf(matcher: SemanticsMatcher): () -> Unit {
        waitFor(matcher)
        val action = compose.onNode(matcher).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        return { action() }
    }

    /** [matchers]를 간격 없이 차례로 누른다. */
    private fun tapTogether(vararg matchers: SemanticsMatcher) {
        val clicks = matchers.map(::clickOf)
        compose.runOnUiThread { clicks.forEach { it() } }
        awaitSaved()
    }

    private fun awaitSaved() = compose.waitUntil("새 루틴이 저장된다", TIMEOUT) {
        // 저장은 메인 스레드에서 시작한다. 노드를 찾지 않는 조건은 메인 스레드의 일을 돌리지 않아 직접 돌린다.
        compose.waitForIdle()
        slow.saved.isCompleted
    }

    private fun tab(name: String) = hasText(name) and isSelectable()

    private val newRoutine = hasText("새 루틴") and hasClickAction()

    private fun seedTwo() = runBlocking {
        listOf("가슴" to BENCH, "등" to PULL_UP).forEach { (name, exercise) ->
            db.routines.addRoutineExercise(db.routines.addRoutine(name), exercise, 2)
        }
    }

    private fun openHome() {
        seedTwo()
        show()
        waitFor(hasTestTag(HOME_LIST_TAG))
        compose.onNodeWithTag(HOME_LIST_TAG).performScrollToNode(newRoutine)
    }

    private fun openRoutineTab() {
        seedTwo()
        show()
        val select = clickOf(tab("루틴"))
        compose.runOnUiThread { select() }
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        // 화면 전환이 끝나 홈의 "새 루틴"이 사라진 뒤에 누른다.
        waitUntilGone(hasTestTag(HOME_LIST_TAG))
    }

    private fun names() = runBlocking { db.routines.observeRoutines().first() }.map { it.name }

    /** 데이터베이스를 쓰고 화면이 따라올 시간을 준다. 데이터베이스는 Compose가 기다리지 않는 스레드에서 돈다. */
    private fun settle() = repeat(20) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    private fun finishSaving() {
        slow.finish()
        settle()
    }

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        show()
    }

    @Test
    fun homeTabTappedTogetherLeavesNoBlankRoutine() {
        openHome()
        tapTogether(newRoutine, tab("기록"))
        finishSaving()
        assertEquals(listOf("가슴", "등"), names())
    }

    @Test
    fun routineTabRowTappedTogetherLeavesNoBlankRoutine() {
        openRoutineTab()
        tapTogether(newRoutine, hasText("등") and hasClickAction())
        finishSaving()
        assertEquals(listOf("가슴", "등"), names())
        // 함께 누른 루틴의 편집은 그대로 열린다.
        waitFor(hasSetTextAction() and hasText("등"))
    }

    @Test
    fun rowTappedJustBeforeNewRoutineLeavesNoBlankRoutine() {
        openRoutineTab()
        tapTogether(hasText("등") and hasClickAction(), newRoutine)
        finishSaving()
        assertEquals(listOf("가슴", "등"), names())
        waitFor(hasSetTextAction() and hasText("등"))
    }

    /**
     * 저장이 먼저 끝나 편집이 스택에 올라갔지만 아직 그려지지 않아, 남아 있는 하단 바의 탭이 눌린다.
     * 탭 이동이 편집을 닫으면 편집이 빈 루틴을 버릴 기회가 없다.
     */
    @Test
    fun tabTappedBeforeTheOpenedEditorIsDrawnKeepsTheEditor() {
        openHome()
        val select = clickOf(tab("기록"))
        val create = clickOf(newRoutine)
        slow.finish()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { create() }
        // 프레임을 그리지 않고 저장과 화면 이동만 끝낸다.
        settle()
        compose.runOnUiThread { select() }
        compose.mainClock.autoAdvance = true
        settle()

        assertEquals("새 루틴의 편집이 열려 있다", 1, compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor(hasTestTag(HOME_LIST_TAG))
        settle()
        assertEquals(listOf("가슴", "등"), names())
    }

    /** 다른 탭으로 가면 루틴 화면의 상태가 사라진다. 루틴은 저장됐지만 식별자를 아직 받지 못한 때다. */
    @Test
    fun routineScreenGoneWhileSavingLeavesNoBlankRoutine() {
        openRoutineTab()
        val leave = clickOf(tab("설정"))
        tapTogether(newRoutine)
        compose.runOnUiThread { leave() }
        waitUntilGone(hasTestTag(ROUTINE_LIST_TAG))
        settle()
        finishSaving()
        assertEquals(listOf("가슴", "등"), names())
    }

    @Test
    fun homeRecreatedWhileSavingLeavesNoBlankRoutine() {
        openHome()
        tapTogether(newRoutine)
        recreate()
        waitFor(hasTestTag(HOME_LIST_TAG))
        finishSaving()
        assertNoBlankUnlessItsEditorIsOpen()
    }

    @Test
    fun routineTabRecreatedWhileSavingLeavesNoBlankRoutine() {
        openRoutineTab()
        tapTogether(newRoutine)
        recreate()
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        finishSaving()
        assertNoBlankUnlessItsEditorIsOpen()
    }

    /** 앱을 끝내면(액티비티 종료) 홈의 상태도 사라진다. */
    @Test
    fun activityFinishedWhileSavingLeavesNoBlankRoutine() {
        openHome()
        tapTogether(newRoutine)
        compose.activityRule.scenario.close()
        slow.finish()
        waitForNames(listOf("가슴", "등"))
    }

    /** 편집을 열지 못했어도 그 사이 이름이 붙은 루틴은 지우지 않는다. */
    @Test
    fun routineNamedMeanwhileIsKept() {
        openHome()
        tapTogether(newRoutine, tab("기록"))
        runBlocking { db.routines.renameRoutine(slow.saved.await(), "전신") }
        finishSaving()
        assertEquals(listOf("가슴", "등", "전신"), names())
    }

    /** 이름이 "새 루틴" 그대로여도 종목이 들어 있으면 지우지 않는다. */
    @Test
    fun routineWithExercisesAddedMeanwhileIsKept() {
        openHome()
        tapTogether(newRoutine, tab("기록"))
        runBlocking { db.routines.addRoutineExercise(slow.saved.await(), BENCH, 2) }
        finishSaving()
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    /** 저장이 늦어도 화면이 그대로면 편집이 열리고 루틴이 남는다. */
    @Test
    fun slowSaveStillOpensTheEditor() {
        openRoutineTab()
        tapTogether(newRoutine)
        finishSaving()
        waitFor(hasSetTextAction())
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    /** 다시 만든 화면에서 편집이 열렸으면 새 루틴이 있어도 된다. 편집 없이 목록에 남으면 안 된다. */
    private fun assertNoBlankUnlessItsEditorIsOpen() {
        val editorOpen = compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        assertEquals(if (editorOpen) listOf("가슴", "등", "새 루틴") else listOf("가슴", "등"), names())
    }

    private fun waitForNames(expected: List<String>) {
        val deadline = System.nanoTime() + TIMEOUT * 1_000_000
        while (names() != expected && System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertEquals(expected, names())
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
