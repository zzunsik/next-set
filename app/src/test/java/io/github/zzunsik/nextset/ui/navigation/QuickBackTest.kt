package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.AnnotatedString
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.ROUTINE_LIST_TAG
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * 화면이 열리는 도중에 뒤로 가거나 알림으로 다른 화면이 열릴 때의 버튼과 빈 새 루틴(#232, #233).
 *
 * - 뒤로 돌아온 화면의 "새 루틴", "빈 운동", 루틴 시작은 바로 다시 눌린다. 두 번 눌러 둘이 생기지 않는 것(#103)은 그대로다.
 * - 새 루틴의 편집이 어떻게 닫혀도 빈 루틴이 남지 않는다. 이름이나 종목을 넣은 루틴과 원래 있던 루틴은 남는다.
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
    private var externalOpen by mutableStateOf<ExternalOpen?>(null)

    /** 머리의 "새 루틴" 버튼. 목록의 "새 루틴" 행에는 보조 줄이 함께 있다. */
    private val newRoutine = texts("새 루틴 버튼") { it == listOf("새 루틴") } and hasClickAction()
    private val newRoutineRow = texts("새 루틴 행") { it.size > 1 && "새 루틴" in it } and hasClickAction()
    private val startEmpty by lazy { hasText(compose.activity.getString(R.string.home_start_empty)) and hasClickAction() }
    private val nameField = hasSetTextAction()

    private fun texts(name: String, predicate: (List<String>) -> Boolean) = SemanticsMatcher(name) { node ->
        predicate(node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text })
    }

    private fun show(routines: RoutineRepository = db.routines) {
        runBlocking {
            listOf("가슴" to BENCH, "등" to PULL_UP).forEach { (name, exercise) ->
                db.routines.addRoutineExercise(db.routines.addRoutine(name), exercise, 2)
            }
        }
        compose.setContent(content(routines))
        waitFor(hasTestTag(HOME_LIST_TAG))
    }

    /** 저장된 상태를 되찾으려면 다시 만든 액티비티도 같은 자리의 내용을 그려야 한다([restartProcess]). */
    private fun content(routines: RoutineRepository): @Composable () -> Unit = { App(routines) }

    @Composable
    private fun App(routines: RoutineRepository) {
        NextSetTheme {
            NextSetNavDisplay(
                settingsRepository = db.settings,
                licenseRepository = FakeLicenseRepository(),
                exerciseRepository = db.exercises,
                workoutRepository = db.workouts,
                routineRepository = routines,
                backupRepository = FakeBackupRepository(),
                externalOpen = externalOpen,
                onExternalOpenHandled = { externalOpen = null },
            )
        }
    }

    private fun openHome() {
        show()
        // "빈 운동"과 "새 루틴"이 한 화면에 함께 보인다.
        waitFor(startEmpty)
        waitFor(newRoutine)
    }

    private fun openRoutineTab(routines: RoutineRepository = db.routines) {
        show(routines)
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

    private fun finishedWorkout(): Long = runBlocking {
        val id = db.workouts.startEmpty(at(60))
        val item = db.workouts.addExercise(id, BENCH)
        db.workouts.observeWorkout(id).first()!!.exercises.first { it.id == item }.sets.forEach { db.workouts.completeSet(it.id, at(70)) }
        db.workouts.finishWorkout(id, at(100))
        id
    }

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

    // --- #233 leave를 거치지 않고 닫힌 편집

    /** 스택에 홈만 있던 동안에는 앱이 뒤로 가기를 받지 않아, 편집이 그려지기 전의 뒤로 가기가 앱을 닫는다. */
    @Test
    fun homeBackBeforeTheEditorIsDrawnLeavesNoBlankRoutine() {
        openHome()
        openAndGoBack(0) { tap(newRoutine) }
        assertTrue("앱이 닫힌다", compose.activity.isFinishing)
        compose.activityRule.scenario.close()
        assertNamesBecome("가슴", "등")
    }

    /** 앱이 닫혀도 이름을 넣은 새 루틴은 남는다. */
    @Test
    fun namedRoutineIsKeptWhenTheAppIsClosed() {
        openNewRoutineEditor()
        type("새 루틴")
        settle()
        compose.runOnUiThread { compose.activity.finish() }
        compose.activityRule.scenario.close()
        Thread.sleep(500)
        assertNamesBecome("가슴", "등", "새 루틴")
    }

    @Test
    fun routineTabBackBeforeTheEditorIsDrawnLeavesNoBlankRoutine() {
        openRoutineTab()
        openAndGoBack(0) { tap(newRoutine) }
        resumeClock()
        assertEquals(0, count(nameField))
        assertEquals(listOf("가슴", "등"), names())
    }

    @Test
    fun routineTabNewRoutineWorksAfterGoingBackBeforeTheEditorIsDrawn() {
        openRoutineTab()
        assertNewRoutineOpensAgain(0)
    }

    /** 저장이 끝나기 전에 뒤로 가서 앱이 닫히는 중이다. 화면은 아직 있지만 편집을 열지 않고 버린다. */
    @Test
    fun activityFinishingWhileSavingLeavesNoBlankRoutine() {
        val gate = CompletableDeferred<Unit>()
        show(slowToReturn(gate))
        tap(newRoutine)
        settle()
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
        compose.runOnUiThread {
            compose.activity.finish()
            gate.complete(Unit)
        }
        assertNamesBecome("가슴", "등")
    }

    /** 화면이 사라진 뒤에도 메인 스레드를 돌리며 루틴이 [expected]가 되기를 기다린다. */
    private fun assertNamesBecome(vararg expected: String) {
        val deadline = System.nanoTime() + TIMEOUT * 1_000_000
        while (names() != expected.toList() && System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertEquals(expected.toList(), names())
    }

    /** 루틴을 저장한 뒤 [gate]가 열릴 때까지 식별자를 돌려주지 않는 저장소. */
    private fun slowToReturn(gate: CompletableDeferred<Unit>) = object : RoutineRepository by db.routines {
        override suspend fun addRoutine(name: String): Long = db.routines.addRoutine(name).also { gate.await() }
    }

    private fun openNewRoutineEditor() {
        openHome()
        tap(newRoutine)
        waitFor(nameField)
        settle()
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    private fun openFromNotification(open: ExternalOpen) {
        compose.runOnUiThread { externalOpen = open }
        settle()
        assertEquals("알림이 연 화면이 보인다", 0, count(nameField))
    }

    private fun type(name: String) {
        val setText = compose.onNode(nameField).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        compose.runOnUiThread { setText(AnnotatedString(name)) }
    }

    @Test
    fun summaryNotificationOverABlankEditorLeavesNoBlankRoutine() {
        val workoutId = finishedWorkout()
        openNewRoutineEditor()
        openFromNotification(ExternalOpen.Summary(workoutId))
        assertEquals(listOf("가슴", "등"), names())
    }

    @Test
    fun finishNotificationOverAnExercisePickerLeavesNoBlankRoutineAndKeepsTheWorkout() {
        openNewRoutineEditor()
        val workoutId = runBlocking { db.workouts.startEmpty(at(60)).also { db.workouts.addExercise(it, BENCH) } }
        tap(hasText(compose.activity.getString(R.string.routine_add_exercise)) and hasClickAction())
        settle()
        compose.runOnUiThread { externalOpen = ExternalOpen.FinishWorkout(workoutId) }
        settle()
        assertEquals(listOf("가슴", "등"), names())
        assertEquals("진행 중인 운동은 그대로다", workoutId, inProgressRoutine()?.id)
    }

    /** 이름을 치자마자(저장이 끝나기 전에) 알림으로 들어온다. */
    @Test
    fun routineNamedJustBeforeTheNotificationIsKept() {
        val workoutId = finishedWorkout()
        openNewRoutineEditor()
        compose.mainClock.autoAdvance = false
        type("전신")
        compose.runOnUiThread { externalOpen = ExternalOpen.Summary(workoutId) }
        resumeClock()
        assertEquals(listOf("가슴", "등", "전신"), names())
    }

    /** 사용자가 직접 친 이름이 처음 이름과 같아도 이름을 넣은 루틴이다. 뒤로 나갈 때와 같다. */
    @Test
    fun routineNamedLikeThePlaceholderIsKept() {
        val workoutId = finishedWorkout()
        openNewRoutineEditor()
        type("새 루틴")
        settle()
        openFromNotification(ExternalOpen.Summary(workoutId))
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    @Test
    fun newRoutineWithExercisesIsKept() {
        val workoutId = finishedWorkout()
        openNewRoutineEditor()
        runBlocking { db.routines.addRoutineExercise(db.routines.observeRoutines().first().last().id, BENCH, 2) }
        settle()
        openFromNotification(ExternalOpen.Summary(workoutId))
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    /** 원래 있던 루틴은 이름이 "새 루틴"이고 종목이 없어도 지우지 않는다. */
    @Test
    fun existingBlankRoutineIsKept() {
        val workoutId = finishedWorkout()
        runBlocking { db.routines.addRoutine("새 루틴") }
        openRoutineTab()
        compose.onNodeWithTag(ROUTINE_LIST_TAG).performScrollToNode(newRoutineRow)
        tap(newRoutineRow)
        waitFor(nameField)
        settle()
        openFromNotification(ExternalOpen.Summary(workoutId))
        assertEquals(listOf("새 루틴", "가슴", "등"), names())
    }

    /**
     * 저장된 새 루틴이 다른 탭의 목록에 먼저 나와 그 행으로 편집을 열었다. 식별자가 늦게 와도 열려 있는 편집의 루틴을 버리지 않는다.
     * 만들기를 누른 화면에는 그 행이 보이지 않는다(#244).
     */
    @Test
    fun newRoutineOpenedFromItsRowWhileSavingIsKept() {
        val gate = CompletableDeferred<Unit>()
        show(slowToReturn(gate))
        waitFor(newRoutine)
        tap(newRoutine)
        settle()
        assertEquals("만들기를 누른 홈에는 새 루틴 행이 없다", 0, count(newRoutineRow))
        tap(hasText("루틴") and isSelectable())
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        compose.waitUntil(TIMEOUT) { count(hasTestTag(HOME_LIST_TAG)) == 0 }
        tap(newRoutineRow)
        waitFor(nameField)
        gate.complete(Unit)
        settle()
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
        assertEquals(1, count(nameField))
    }

    // --- 종목 고르기에서 "n개 추가"를 누른 직후 닫힌 편집. 고른 종목은 편집이 다시 그려져야 저장된다(#233)

    /** 새 루틴의 편집에서 종목 고르기를 열어 [BENCH]를 골라 둔다. "1개 추가"는 아직 누르지 않았다. */
    private fun pickAnExerciseForANewRoutine(routines: RoutineRepository = db.routines) {
        show(routines)
        tap(newRoutine)
        waitFor(nameField)
        settle()
        openPicker()
        waitFor(benchRow)
        settle()
        tap(benchRow)
        waitFor(addOne)
    }

    private fun openPicker() = tap(hasText(string(R.string.routine_add_exercise)) and hasClickAction())

    /** 종목 고르기가 그려졌고 편집도 아직 그려져 있는 때까지 전환한다. */
    private fun advanceIntoTheTransition() {
        repeat(10) {
            compose.mainClock.advanceTimeByFrame()
            settle()
        }
        assertEquals("종목 고르기가 그려졌다", 1, count(benchRow))
        assertEquals("편집이 아직 그려져 있다", 1, count(hasText(string(R.string.routine_add_exercise)) and hasClickAction()))
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private val benchRow = hasText("테스트 벤치") and isToggleable()
    private val benchSettings = hasText("테스트 벤치") and hasClickAction() and !isToggleable()
    private val addOne = hasText("1개 추가") and hasClickAction()

    /** 마지막 루틴(새 루틴)의 종목 식별자. */
    private fun newRoutineExercises() = runBlocking {
        db.routines.observeRoutine(db.routines.observeRoutines().first().last().id).first()!!.exercises.map { it.exercise.id }
    }

    /** 뒤로 가기로 닫혀도 루틴이 남고, 그 루틴을 다시 열면 고른 종목이 들어온다. */
    @Test
    fun routineWithJustPickedExercisesIsKeptWhenGoingBack() {
        pickAnExerciseForANewRoutine()
        compose.mainClock.autoAdvance = false
        tap(addOne)
        back()
        resumeClock()
        assertEquals("편집이 닫힌다", 0, count(nameField))
        assertEquals(listOf("가슴", "등", "새 루틴"), names())

        tap(hasText("루틴") and isSelectable())
        waitFor(hasTestTag(ROUTINE_LIST_TAG))
        compose.onNodeWithTag(ROUTINE_LIST_TAG).performScrollToNode(newRoutineRow)
        tap(newRoutineRow)
        waitFor(nameField)
        settle()
        assertEquals("다시 열면 고른 종목이 들어온다", listOf(BENCH), newRoutineExercises())
    }

    @Test
    fun routineWithJustPickedExercisesIsKeptWhenANotificationOpens() {
        val workoutId = finishedWorkout()
        pickAnExerciseForANewRoutine()
        compose.mainClock.autoAdvance = false
        tap(addOne)
        compose.runOnUiThread { externalOpen = ExternalOpen.Summary(workoutId) }
        resumeClock()
        assertEquals("알림이 연 화면이 보인다", 0, count(nameField))
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    @Test
    fun routineWithJustPickedExercisesIsKeptWhenTheAppIsClosed() {
        pickAnExerciseForANewRoutine()
        compose.mainClock.autoAdvance = false
        tap(addOne)
        compose.runOnUiThread { compose.activity.finish() }
        compose.activityRule.scenario.close()
        Thread.sleep(500)
        assertNamesBecome("가슴", "등", "새 루틴")
    }

    /** 종목 고르기가 열리는 전환 중이라 편집이 아직 그려져 있다. 이때의 뒤로 가기는 편집의 `leave`가 받는다. */
    @Test
    fun routineWithExercisesPickedDuringTheTransitionIsKeptWhenGoingBack() {
        openNewRoutineEditor()
        compose.mainClock.autoAdvance = false
        openPicker()
        advanceIntoTheTransition()
        tap(benchRow)
        repeat(2) {
            compose.mainClock.advanceTimeByFrame()
            settle()
        }
        tap(addOne)
        back()
        resumeClock()
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
        assertEquals(listOf(BENCH), newRoutineExercises())
    }

    /** 더한 종목의 저장이 끝나기 전에 편집이 닫힌다. 저장을 마친 뒤에 비었는지 보므로 루틴도 종목도 남는다. */
    @Test
    fun exercisesStillBeingSavedAreKeptWhenANotificationOpens() {
        val workoutId = finishedWorkout()
        val gate = CompletableDeferred<Unit>()
        val slowToSave = object : RoutineRepository by db.routines {
            override suspend fun addRoutineExercise(routineId: Long, exerciseId: String, setCount: Int, target: Target): Long {
                gate.await()
                return db.routines.addRoutineExercise(routineId, exerciseId, setCount, target)
            }
        }
        pickAnExerciseForANewRoutine(slowToSave)
        tap(addOne)
        waitFor(nameField)
        settle()
        assertEquals("아직 저장되지 않았다", emptyList<String>(), newRoutineExercises())
        openFromNotification(ExternalOpen.Summary(workoutId))
        gate.complete(Unit)
        settle()
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
        assertEquals(listOf(BENCH), newRoutineExercises())
    }

    /** 종목 고르기가 열리는 전환 중의 뒤로 가기는 편집이 받는다. 편집을 나가는 것이 아니므로 루틴을 버리지 않는다. */
    @Test
    fun goingBackWhileThePickerOpensDoesNotDiscardTheRoutine() {
        openNewRoutineEditor()
        compose.mainClock.autoAdvance = false
        openPicker()
        advanceIntoTheTransition()
        back()
        resumeClock()
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
        // 뒤로 가기가 고르기를 닫았으므로(#238) 다시 연다.
        openPicker()
        waitFor(benchRow)
        tap(benchRow)
        waitFor(addOne)
        tap(addOne)
        waitFor(nameField)
        settle()
        assertEquals("고른 종목이 들어온다", listOf(BENCH), newRoutineExercises())
    }

    /** 하나뿐인 종목을 막 뺐고 "되돌리기"가 아직 보이지 않았다. 루틴을 다시 열어 되돌릴 수 있게 남긴다. */
    @Test
    fun routineWhoseExerciseWasJustRemovedIsKeptWhenANotificationOpens() {
        val workoutId = finishedWorkout()
        pickAnExerciseForANewRoutine()
        tap(addOne)
        waitFor(benchSettings)
        tap(benchSettings)
        val remove = hasText(string(R.string.routine_exercise_remove)) and hasClickAction()
        waitFor(remove)
        settle()
        compose.mainClock.autoAdvance = false
        tap(remove)
        settle()
        assertEquals(emptyList<String>(), newRoutineExercises())
        compose.runOnUiThread { externalOpen = ExternalOpen.Summary(workoutId) }
        resumeClock()
        assertEquals("알림이 연 화면이 보인다", 0, count(nameField))
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    // --- 프로세스가 죽었다 살아난 편집

    /** 화면 상태(ViewModel)를 모두 버리고 저장된 상태로 액티비티를 다시 만든다. */
    private fun restartProcess() {
        compose.runOnUiThread { compose.activity.viewModelStore.clear() }
        compose.activityRule.scenario.recreate()
        compose.runOnUiThread { compose.activity.setContent(content = content(db.routines)) }
        waitFor(nameField)
        settle()
    }

    /** 직접 "새 루틴"이라고 적은 이름은 저장소의 처음 이름과 같아 복원된 편집의 이름 칸이 비어 보인다. */
    @Test
    fun routineNamedLikeThePlaceholderIsKeptAfterTheProcessIsRestored() {
        val workoutId = finishedWorkout()
        openNewRoutineEditor()
        type("새 루틴")
        settle()
        restartProcess()
        openFromNotification(ExternalOpen.Summary(workoutId))
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    @Test
    fun routineNamedLikeThePlaceholderIsKeptWhenLeavingAfterTheProcessIsRestored() {
        openNewRoutineEditor()
        type("새 루틴")
        settle()
        restartProcess()
        back()
        settle()
        assertEquals("편집이 닫힌다", 0, count(nameField))
        assertEquals(listOf("가슴", "등", "새 루틴"), names())
    }

    @Test
    fun blankRoutineIsDiscardedAfterTheProcessIsRestored() {
        val workoutId = finishedWorkout()
        openNewRoutineEditor()
        restartProcess()
        openFromNotification(ExternalOpen.Summary(workoutId))
        assertEquals(listOf("가슴", "등"), names())
    }

    private companion object {
        const val TIMEOUT = 5_000L
        const val FRAME_MS = 16L
    }
}
