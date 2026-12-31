package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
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
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.ROUTINE_EDIT_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.ROUTINE_LIST_TAG
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "루틴에서 빼기"의 저장이 끝나기 전에 종목 설정을 나가도, 빠진 종목의 "되돌리기"가 루틴 편집에 한 번 뜬다(#246).
 * 그 편집을 나갔으면 다른 루틴이나 다시 연 편집에는 뜨지 않는다.
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 빼기가 끝나는 때는 저장소의 문([remove])으로 만든다. 이름은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class RemoveThenLeaveTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db

    private val remove = CompletableDeferred<Unit>()
    private val external = mutableStateOf<ExternalOpen?>(null)
    private var chestId = 0L

    private val routines by lazy {
        object : RoutineRepository by db.routines {
            override suspend fun removeRoutineExercise(routineExerciseId: Long) {
                remove.await()
                db.routines.removeRoutineExercise(routineExerciseId)
            }
        }
    }

    private val home = hasTestTag(HOME_LIST_TAG)
    private val routineTab = hasTestTag(ROUTINE_LIST_TAG)
    private val editor = hasTestTag(ROUTINE_EDIT_LIST_TAG)
    private val chest = hasText("가슴") and hasClickAction() and hasSetTextAction().not()
    private val back = hasText("등") and hasClickAction()
    private val benchHeader = hasText("테스트 벤치") and hasClickAction()
    private val removeButton by lazy { button(R.string.routine_exercise_remove) }
    private val undo by lazy { button(R.string.action_undo) }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button(id: Int) = hasText(string(id)) and hasClickAction()

    private fun show() = compose.runOnUiThread { compose.activity.setContent { App() } }

    @Composable
    private fun App() {
        NextSetTheme {
            NextSetNavDisplay(
                settingsRepository = db.settings,
                licenseRepository = FakeLicenseRepository(),
                exerciseRepository = db.exercises,
                workoutRepository = db.workouts,
                routineRepository = routines,
                backupRepository = FakeBackupRepository(),
                externalOpen = external.value,
                onExternalOpenHandled = { external.value = null },
            )
        }
    }

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(matcher.description, TIMEOUT) { count(matcher) > 0 }

    private fun waitGone(matcher: SemanticsMatcher) =
        compose.waitUntil("${matcher.description} 사라짐", TIMEOUT) { count(matcher) == 0 }

    private fun tap(matcher: SemanticsMatcher) {
        val action = compose.onNode(matcher).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread { action() }
    }

    private fun goBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun settle() = repeat(15) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    /** 회전이나 테마 전환. */
    private fun recreate() {
        compose.activityRule.scenario.recreate()
        show()
        settle()
    }

    /** 전환을 끝내지 않고 두 화면이 함께 그려진 때까지만 간다. */
    private fun advanceHalfway() = repeat(3) {
        compose.mainClock.advanceTimeByFrame()
        settle()
    }

    private fun holdTransitions() {
        compose.mainClock.autoAdvance = false
    }

    private fun finishTransitions() {
        compose.mainClock.autoAdvance = true
        settle()
    }

    private fun finishRemoving() {
        remove.complete(Unit)
        settle()
    }

    private fun chestExercises() = runBlocking { db.routines.observeRoutine(chestId).first()!! }.exercises.map { it.exercise.id }

    /** 종목은 빠졌고 "되돌리기"가 떠 있다. 누르면 종목이 하나만 돌아오고 다시 뜨지 않는다. */
    private fun assertUndoneOnce() {
        assertEquals("종목이 빠졌다", listOf(PULL_UP), chestExercises())
        assertEquals("편집에 되돌리기가 하나 떴다", listOf(1, 1), listOf(count(editor), count(undo)))
        tap(undo)
        settle()
        assertEquals("같은 자리에 하나만 돌아왔다", listOf(BENCH, PULL_UP), chestExercises())
        assertEquals("되돌리기가 사라졌다", 0, count(undo))
        goBack()
        settle()
        tap(chest)
        waitFor(editor)
        settle()
        assertEquals("다시 연 편집에는 뜨지 않는다", 0, count(undo))
    }

    /** 스택이 [홈, 루틴, 루틴 편집, 종목 설정]이다. */
    @Before
    fun openExerciseSettings() {
        runBlocking {
            chestId = db.routines.addRoutine("가슴")
            db.routines.addRoutineExercise(chestId, BENCH, 2)
            db.routines.addRoutineExercise(chestId, PULL_UP, 3)
            db.routines.addRoutineExercise(db.routines.addRoutine("등"), PULL_UP, 3)
        }
        show()
        waitFor(home)
        openRoutineTab()
        tap(chest)
        waitFor(editor)
        waitGone(routineTab)
        settle()
        tap(benchHeader)
        waitFor(removeButton)
        waitGone(editor)
        settle()
    }

    private fun openRoutineTab() {
        tap(hasText(string(R.string.nav_routines)) and isSelectable())
        waitFor(routineTab)
        waitGone(home)
        settle()
    }

    @Test
    fun undoAppearsWhenTheRemovalEndsDuringTheTransition() {
        holdTransitions()
        tap(removeButton)
        goBack()
        advanceHalfway()
        finishRemoving()
        finishTransitions()
        assertUndoneOnce()
    }

    /** 종목 설정의 ViewModel이 이미 없어졌다. */
    @Test
    fun undoAppearsWhenTheRemovalEndsAfterTheTransition() {
        tap(removeButton)
        goBack()
        settle()
        finishRemoving()
        assertUndoneOnce()
    }

    @Test
    fun undoAppearsWhenTheEditorIsRecreatedBeforeTheRemovalEnds() {
        holdTransitions()
        tap(removeButton)
        goBack()
        advanceHalfway()
        compose.mainClock.autoAdvance = true
        recreate()
        finishRemoving()
        assertUndoneOnce()
    }

    @Test
    fun undoAppearsOnceWhenRemovedTwiceAcrossRecreationAndBack() {
        tap(removeButton)
        tap(removeButton)
        recreate()
        goBack()
        settle()
        recreate()
        finishRemoving()
        assertUndoneOnce()
    }

    /** 종목 설정을 전환 중에 다시 열었다. 늦은 빼기는 그 화면을 닫지 않고, 편집으로 돌아가면 "되돌리기"가 뜬다. */
    @Test
    fun undoWaitsWhileTheSettingsAreOpenedAgain() {
        holdTransitions()
        tap(removeButton)
        goBack()
        advanceHalfway()
        tap(benchHeader)
        advanceHalfway()
        finishRemoving()
        finishTransitions()
        assertEquals("다시 연 종목 설정이 남아 있다", 0, count(editor))
        goBack()
        settle()
        assertUndoneOnce()
    }

    /** 회전보다 빼기가 먼저 끝나 예전 화면에 알림 줄이 이미 떴다. 다시 만들어진 편집에 이어서 뜬다. */
    @Test
    fun undoStaysWhenTheEditorIsRecreatedWhileItIsShown() {
        tap(removeButton)
        finishRemoving()
        assertEquals("되돌리기가 떴다", listOf(1, 1), listOf(count(editor), count(undo)))
        recreate()
        assertUndoneOnce()
    }

    /** 알림 줄이 뜬 편집에서 다른 화면을 열면 알림 줄은 끝난다. 돌아와도 다시 뜨지 않는다. */
    @Test
    fun undoDoesNotReturnAfterAnotherScreenWasOpened() {
        tap(removeButton)
        finishRemoving()
        assertEquals("되돌리기가 떴다", listOf(1, 1), listOf(count(editor), count(undo)))
        tap(button(R.string.routine_add_exercise))
        waitGone(editor)
        settle()
        goBack()
        waitFor(editor)
        settle()
        assertEquals("돌아온 편집", listOf(1, 0), listOf(count(editor), count(undo)))
    }

    /** 이미 되돌린 종목의 "되돌리기"가 다시 만들어진 편집에 또 뜨지 않는다. 두 번 누르면 종목이 두 번 들어간다. */
    @Test
    fun undoDoesNotAppearAgainAfterRecreation() {
        tap(removeButton)
        goBack()
        settle()
        finishRemoving()
        tap(undo)
        settle()
        recreate()
        assertEquals("하나만 돌아왔다", listOf(BENCH, PULL_UP), chestExercises())
        assertEquals("다시 만들어진 편집", listOf(1, 0), listOf(count(editor), count(undo)))
    }

    // --- 루틴 편집까지 나갔다

    /** 다시 연 종목 설정에 가려진 편집이 값을 받기 전에 알림이 스택을 비웠다. */
    @Test
    fun undoNotYetShownIsDroppedWithTheEditor() {
        holdTransitions()
        tap(removeButton)
        goBack()
        advanceHalfway()
        tap(benchHeader)
        advanceHalfway()
        finishRemoving()
        finishTransitions()
        compose.runOnUiThread { external.value = ExternalOpen.ChooseFinishTime(9_999) }
        waitFor(home)
        settle()
        openRoutineTab()
        tap(chest)
        waitFor(editor)
        settle()
        assertEquals("종목이 빠졌다", listOf(PULL_UP), chestExercises())
        assertEquals("다시 연 편집", listOf(1, 0), listOf(count(editor), count(undo)))
    }

    @Test
    fun undoDoesNotAppearInTheEditorOpenedLater() {
        tap(removeButton)
        goBack()
        settle()
        goBack()
        settle()
        finishRemoving()
        tap(chest)
        waitFor(editor)
        settle()
        assertEquals("종목이 빠졌다", listOf(PULL_UP), chestExercises())
        assertEquals("다시 연 편집", listOf(1, 0), listOf(count(editor), count(undo)))
    }

    /** 앞 편집의 ViewModel을 이어 쓴다. */
    @Test
    fun undoDoesNotAppearInTheEditorOpenedAgainDuringTheTransition() {
        tap(removeButton)
        goBack()
        settle()
        holdTransitions()
        goBack()
        advanceHalfway()
        tap(chest)
        advanceHalfway()
        finishRemoving()
        finishTransitions()
        assertEquals("종목이 빠졌다", listOf(PULL_UP), chestExercises())
        assertEquals("다시 연 편집", listOf(1, 0), listOf(count(editor), count(undo)))
    }

    @Test
    fun undoDoesNotAppearInAnotherRoutine() {
        tap(removeButton)
        goBack()
        settle()
        goBack()
        settle()
        tap(back)
        waitFor(editor)
        settle()
        finishRemoving()
        assertEquals("종목이 빠졌다", listOf(PULL_UP), chestExercises())
        assertEquals("다른 루틴의 편집", listOf(1, 0), listOf(count(editor), count(undo)))
    }

    /** 종목 설정이 열린 채 알림이 스택을 비웠다. 편집은 그려져 있지 않았다. */
    @Test
    fun undoDoesNotAppearAfterANotificationRemovedTheEditor() {
        tap(removeButton)
        compose.runOnUiThread { external.value = ExternalOpen.ChooseFinishTime(9_999) }
        waitFor(home)
        settle()
        openRoutineTab()
        tap(chest)
        waitFor(editor)
        settle()
        finishRemoving()
        assertEquals("종목이 빠졌다", listOf(PULL_UP), chestExercises())
        assertEquals("다시 연 편집", listOf(1, 0), listOf(count(editor), count(undo)))
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
