package io.github.zzunsik.nextset.ui.routine

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.ui.text.AnnotatedString
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.domain.model.RoutineDetail
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.navigation.ExternalOpen
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "새 루틴"을 누른 때부터 돌아올 때까지 앞 화면(홈, 루틴 탭)에 만드는 중인 루틴이 보이지 않고,
 * 작성 화면은 첫 프레임부터 본문이 있다(#244). 돌아온 뒤에는 남은 루틴이 계속 숨어 있지 않다.
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 저장소가 느린 때는 [GatedRoutineRepository]로 만든다. 이름은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class NewRoutineFrontScreenTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db
    private var externalOpen by mutableStateOf<ExternalOpen?>(null)
    private val gated by lazy { GatedRoutineRepository(db.routines) }

    /** 문을 닫아 두면 그 일이 문이 열릴 때까지 끝나지 않는 저장소. 처음에는 모두 열려 있다. */
    private class GatedRoutineRepository(private val real: RoutineRepository) : RoutineRepository by real {
        /** 루틴은 저장했지만 식별자를 돌려주지 않는다. */
        var created = CompletableDeferred(Unit)

        /** 루틴 하나를 읽지 못한다. */
        var read = CompletableDeferred(Unit)

        /** 빈 루틴을 버리기 전이다. */
        var discard = CompletableDeferred(Unit)

        /** 이름을 저장하기 전이다. 뒤에 부른 저장과 버리기도 기다린다. */
        var rename = CompletableDeferred(Unit)

        override suspend fun renameRoutine(id: Long, name: String) {
            rename.await()
            real.renameRoutine(id, name)
        }

        override suspend fun addRoutine(name: String): Long = real.addRoutine(name).also { created.await() }

        override fun observeRoutine(id: Long): Flow<RoutineDetail?> = flow {
            read.await()
            emitAll(real.observeRoutine(id))
        }

        override suspend fun discardIfBlank(id: Long, placeholderName: String): Boolean {
            discard.await()
            return real.discardIfBlank(id, placeholderName)
        }
    }

    private fun show() = compose.runOnUiThread {
        compose.activity.setContent {
            NextSetTheme {
                NextSetNavDisplay(
                    settingsRepository = db.settings,
                    licenseRepository = FakeLicenseRepository(),
                    exerciseRepository = db.exercises,
                    workoutRepository = db.workouts,
                    routineRepository = gated,
                    backupRepository = FakeBackupRepository(),
                    externalOpen = externalOpen,
                    onExternalOpenHandled = { externalOpen = null },
                )
            }
        }
    }

    private fun openHome(vararg routines: Pair<String, String>) {
        runBlocking {
            routines.forEach { (name, exercise) -> db.routines.addRoutineExercise(db.routines.addRoutine(name), exercise, 2) }
        }
        show()
        waitFor(newRoutine)
    }

    private fun openRoutineTab(vararg routines: Pair<String, String>) {
        openHome(*routines)
        tap(hasText("루틴") and isSelectable())
        compose.waitUntil(TIMEOUT) { count(hasTestTag(HOME_LIST_TAG)) == 0 }
        waitFor(newRoutine)
    }

    /** 머리의 "새 루틴"이나 빈 상태의 "루틴 만들기". 목록의 행에는 보조 줄이 함께 있다. */
    private val newRoutine = SemanticsMatcher("새 루틴 버튼") { node ->
        node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } in listOf(listOf("새 루틴"), listOf("루틴 만들기"))
    } and hasClickAction()

    /** 종목이 없는 루틴의 행이나 카드. 미리 넣은 루틴에는 종목이 하나씩 있어 만드는 중인 루틴만 걸린다. */
    private val blankRoutine = hasText("종목 0개", substring = true)
    private val nameField = hasSetTextAction()
    private val addExercise by lazy { hasText(compose.activity.getString(R.string.routine_add_exercise)) }
    private val empty by lazy { hasText(compose.activity.getString(R.string.home_empty)) }

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(matcher.description, TIMEOUT) { count(matcher) > 0 }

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

    private fun names() = runBlocking { db.routines.observeRoutines().first() }.map { it.name }

    /** 화면에 있는 글자 모두. */
    private fun texts() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
        .map { node -> node.config[SemanticsProperties.Text].map { it.text } }

    /** 저장은 끝났지만 식별자를 받지 못한 동안 앞 화면이 누르기 전과 같다. 받으면 작성 화면이 열린다. */
    private fun assertFrontUnchangedWhileSaving() {
        val before = texts()
        val saved = names()
        gated.created = CompletableDeferred()
        tap(newRoutine)
        settle()
        assertEquals("루틴은 저장됐다", saved + "새 루틴", names())
        assertEquals("앞 화면이 누르기 전과 같다", before, texts())
        gated.created.complete(Unit)
        waitFor(nameField)
        settle()
        assertEquals(saved + "새 루틴", names())
    }

    /** 만들기를 누르고 작성 화면이 다 열릴 때까지 프레임마다 앞 화면을 본다. */
    private fun assertBlankRoutineNeverShownWhileOpening(isEmpty: Boolean) {
        compose.mainClock.autoAdvance = false
        tap(newRoutine)
        settle()
        var overlapped = false
        repeat(TRANSITION_FRAMES) { frame ->
            compose.mainClock.advanceTimeByFrame()
            if (frame < 5) settle() else compose.waitForIdle()
            assertEquals("프레임 $frame: 만드는 중인 루틴", 0, count(blankRoutine))
            if (count(newRoutine) > 0 && count(nameField) > 0) {
                overlapped = true
                assertEquals("프레임 $frame: 빈 상태 문구", if (isEmpty) 1 else 0, count(empty))
            }
        }
        assertEquals("앞 화면과 작성 화면이 함께 그려진 프레임을 봤다", true, overlapped)
        compose.mainClock.autoAdvance = true
        settle()
        assertEquals("작성 화면만 남았다", listOf(0, 1), listOf(count(newRoutine), count(nameField)))
    }

    // --- 앞 화면

    @Test
    fun emptyHomeStaysTheSameWhileSaving() {
        openHome()
        assertFrontUnchangedWhileSaving()
    }

    @Test
    fun homeWithRoutinesStaysTheSameWhileSaving() {
        openHome(*TWO)
        assertFrontUnchangedWhileSaving()
    }

    @Test
    fun emptyRoutineTabStaysTheSameWhileSaving() {
        openRoutineTab()
        assertFrontUnchangedWhileSaving()
    }

    @Test
    fun routineTabWithRoutinesStaysTheSameWhileSaving() {
        openRoutineTab(*TWO)
        assertFrontUnchangedWhileSaving()
    }

    @Test
    fun emptyHomeNeverShowsTheNewRoutineWhileTheEditorOpens() {
        openHome()
        assertBlankRoutineNeverShownWhileOpening(isEmpty = true)
    }

    @Test
    fun homeWithRoutinesNeverShowsTheNewRoutineWhileTheEditorOpens() {
        openHome(*TWO)
        assertBlankRoutineNeverShownWhileOpening(isEmpty = false)
    }

    @Test
    fun emptyRoutineTabNeverShowsTheNewRoutineWhileTheEditorOpens() {
        openRoutineTab()
        assertBlankRoutineNeverShownWhileOpening(isEmpty = true)
    }

    @Test
    fun routineTabWithRoutinesNeverShowsTheNewRoutineWhileTheEditorOpens() {
        openRoutineTab(*TWO)
        assertBlankRoutineNeverShownWhileOpening(isEmpty = false)
    }

    // --- 작성 화면

    /** 저장소가 루틴을 돌려주지 않아도 이름 칸과 "종목 추가"가 있다. */
    @Test
    fun newRoutineEditorHasItsBodyBeforeTheRoutineIsRead() {
        openHome(*TWO)
        gated.read = CompletableDeferred()
        tap(newRoutine)
        settle()
        assertEquals("이름 칸과 종목 추가", listOf(1, 1), listOf(count(nameField), count(addExercise)))
        gated.read.complete(Unit)
        settle()
        assertEquals("읽은 뒤에도 같다", listOf(1, 1), listOf(count(nameField), count(addExercise)))
    }

    /** 이름을 넣은 새 루틴이 복원되면 읽기 전에 빈 이름 칸을 보이지 않는다. */
    @Test
    fun restoredEditorDoesNotShowANamedRoutineAsBlank() {
        openHome(*TWO)
        tap(newRoutine)
        waitFor(nameField)
        type("전신")
        settle()
        gated.read = CompletableDeferred()
        compose.runOnUiThread { compose.activity.viewModelStore.clear() }
        recreate()
        settle()
        assertEquals("읽기 전에는 이름 칸이 없다", 0, count(nameField))
        gated.read.complete(Unit)
        waitFor(nameField and hasText("전신"))
    }

    /** 빈 새 루틴은 나갈 때 버린다. 버린 뒤에도 닫히는 전환 동안 본문이 남아 있다. */
    @Test
    fun blankEditorKeepsItsBodyWhileItCloses() {
        openRoutineTab(*TWO)
        tap(newRoutine)
        waitFor(nameField)
        settle()
        compose.mainClock.autoAdvance = false
        back()
        settle()
        assertEquals("루틴을 버렸다", TWO.map { it.first }, names())
        compose.mainClock.advanceTimeBy(100)
        settle()
        compose.mainClock.advanceTimeByFrame()
        assertEquals("앞 화면과 함께 그려진 작성 화면의 이름 칸과 종목 추가", listOf(1, 1, 1), listOf(count(newRoutine), count(nameField), count(addExercise)))
    }

    /** 알림이 빈 편집을 닫고 다른 화면을 열 때도, 버린 뒤 닫히는 전환 동안 본문이 남아 있다. */
    @Test
    fun blankEditorKeepsItsBodyWhileANotificationClosesIt() {
        val workoutId = runBlocking {
            db.workouts.startEmpty(at(60)).also { id ->
                db.workouts.addExercise(id, BENCH)
                db.workouts.observeWorkout(id).first()!!.exercises.single().sets.forEach { db.workouts.completeSet(it.id, at(70)) }
                db.workouts.finishWorkout(id, at(100))
            }
        }
        openBlankEditor()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { externalOpen = ExternalOpen.Summary(workoutId) }
        repeat(5) {
            compose.mainClock.advanceTimeByFrame()
            settle()
        }
        assertEquals("루틴을 버렸다", TWO.map { it.first }, names())
        assertEquals("닫히는 작성 화면의 이름 칸과 종목 추가", listOf(1, 1), listOf(count(nameField), count(addExercise)))
        compose.mainClock.autoAdvance = true
        settle()
        assertEquals("작성 화면이 닫혔다", 0, count(nameField))
    }

    // --- 이미 버린 루틴의 작성 화면이 살아 있는 것처럼 보이지 않는다

    /** 버리는 중에 누른 "종목 추가"는 곧 없어질 루틴의 종목 고르기를 열지 않는다. 버리고 나면 작성 화면이 닫힌다. */
    @Test
    fun addingAnExerciseWhileTheBlankRoutineIsDiscardedDoesNotKeepADeadEditor() {
        openBlankEditor()
        gated.discard = CompletableDeferred()
        back()
        settle()
        tap(addExercise and hasClickAction())
        settle()
        gated.discard.complete(Unit)
        settle()
        assertEquals("루틴을 버렸다", TWO.map { it.first }, names())
        assertEquals("루틴 탭만 남았다", listOf(1, 0, 0), listOf(count(newRoutine), count(nameField), count(benchRow)))
        assertFollowsTheRepository()
    }

    /** 뒤로 간 뒤 버리기 전에 종목 고르기가 열렸으면 나가지 않은 것이다. 루틴을 버리지 않고, 고른 종목과 이름이 저장된다. */
    @Test
    fun exercisePickedAfterGoingBackBeforeTheDiscardIsKept() {
        openBlankEditor()
        gated.rename = CompletableDeferred()
        type("전")
        type("")
        back()
        settle()
        tap(addExercise and hasClickAction())
        waitFor(benchRow)
        gated.rename.complete(Unit)
        settle()
        assertEquals("가려진 편집의 루틴은 남는다", TWO.map { it.first } + "새 루틴", names())
        tap(benchRow)
        waitFor(addOne)
        tap(addOne)
        waitFor(nameField)
        settle()
        type("전신")
        settle()
        assertEquals(TWO.map { it.first } + "전신", names())
        val saved = runBlocking { db.routines.observeRoutine(db.routines.observeRoutines().first().last().id).first()!! }
        assertEquals("고른 종목이 저장됐다", listOf(BENCH), saved.exercises.map { it.exercise.id })
    }

    /** 뒤로 간 뒤 종목을 고르고 돌아올 때까지도 저장이 밀려 있었다. 밀려 있던 나가기가 고른 종목이 든 루틴을 버리지 않는다. */
    @Test
    fun exercisePickedBeforeTheDelayedLeaveRunsIsKept() {
        openBlankEditor()
        gated.rename = CompletableDeferred()
        type("전")
        type("")
        back()
        settle()
        tap(addExercise and hasClickAction())
        waitFor(benchRow)
        tap(benchRow)
        waitFor(addOne)
        tap(addOne)
        waitFor(nameField)
        settle()
        gated.rename.complete(Unit)
        settle()
        assertEquals("편집이 열려 있다", 1, count(nameField))
        assertEquals(TWO.map { it.first } + "새 루틴", names())
        val saved = runBlocking { db.routines.observeRoutine(db.routines.observeRoutines().first().last().id).first()!! }
        assertEquals("고른 종목이 저장됐다", listOf(BENCH), saved.exercises.map { it.exercise.id })
    }

    /** 종목 고르기에 가려 버리지 않은 빈 새 루틴도, 돌아와서 나가면 버린다(#223, #233). */
    @Test
    fun blankRoutineKeptUnderThePickerIsDiscardedWhenLeavingLater() {
        openBlankEditor()
        gated.rename = CompletableDeferred()
        type("전")
        type("")
        back()
        settle()
        tap(addExercise and hasClickAction())
        waitFor(benchRow)
        gated.rename.complete(Unit)
        settle()
        back()
        waitFor(nameField)
        settle()
        assertEquals("아직 편집 중이다", TWO.map { it.first } + "새 루틴", names())
        back()
        settle()
        assertEquals(TWO.map { it.first }, names())
        assertEquals("루틴 탭만 남았다", listOf(1, 0, 0), listOf(count(newRoutine), count(nameField), count(benchRow)))
    }

    /** 복원된 편집의 루틴이 이미 없으면 저장되지 않을 이름 칸과 "종목 추가"를 보이지 않는다. 뒤로 가면 닫힌다. */
    @Test
    fun restoredEditorOfADiscardedRoutineHasNoBody() {
        openBlankEditor()
        compose.runOnUiThread { compose.activity.viewModelStore.clear() }
        runBlocking { db.routines.deleteRoutine(db.routines.observeRoutines().first().last().id) }
        recreate()
        settle()
        assertEquals("이름 칸과 종목 추가", listOf(0, 0), listOf(count(nameField), count(addExercise)))
        back()
        waitFor(newRoutine)
        settle()
        assertEquals(TWO.map { it.first }, names())
    }

    // --- 돌아온 앞 화면

    /** 전환 중에 [afterMs]만에 돌아온다. */
    private fun openAndGoBack(afterMs: Long, beforeBack: () -> Unit = {}) {
        compose.mainClock.autoAdvance = false
        tap(newRoutine)
        settle()
        if (afterMs > 0) compose.mainClock.advanceTimeBy(afterMs)
        beforeBack()
        back()
        compose.mainClock.autoAdvance = true
        settle()
    }

    /** 앞 화면이 붙들고 있던 값을 놓아, 그 뒤에 바뀐 목록을 그린다. */
    private fun assertFollowsTheRepository() {
        runBlocking { db.routines.addRoutineExercise(db.routines.addRoutine("하체"), BENCH, 2) }
        waitFor(hasText("하체"))
    }

    private fun assertBlankIsNotShownAfterGoingBackAtOnce(afterMs: Long) {
        gated.discard = CompletableDeferred()
        openAndGoBack(afterMs)
        assertEquals("아직 버리지 않은 빈 루틴", 0, count(blankRoutine))
        gated.discard.complete(Unit)
        settle()
        assertEquals(TWO.map { it.first }, names())
        assertEquals(0, count(blankRoutine))
        assertEquals(1, count(newRoutine))
        assertFollowsTheRepository()
    }

    @Test
    fun routineTabDoesNotShowTheBlankRoutineAfterGoingBackBeforeTheEditorIsDrawn() {
        openRoutineTab(*TWO)
        assertBlankIsNotShownAfterGoingBackAtOnce(0)
    }

    @Test
    fun homeFollowsTheRepositoryAfterGoingBackDuringTheTransition() {
        openHome(*TWO)
        openAndGoBack(100)
        assertEquals(TWO.map { it.first }, names())
        assertEquals(0, count(blankRoutine))
        assertFollowsTheRepository()
    }

    @Test
    fun routineNamedBeforeGoingBackDuringTheTransitionIsShown() {
        openRoutineTab(*TWO)
        openAndGoBack(100) { runBlocking { db.routines.renameRoutine(db.routines.observeRoutines().first().last().id, "전신") } }
        waitFor(hasText("전신"))
        assertEquals(TWO.map { it.first } + "전신", names())
    }

    @Test
    fun namedRoutineIsShownAfterRotatingTheEditorAndGoingBack() {
        openHome()
        tap(newRoutine)
        waitFor(nameField)
        type("전신")
        settle()
        recreate()
        waitFor(nameField)
        back()
        waitFor(hasTestTag(HOME_LIST_TAG))
        waitFor(hasText("01") and hasText("전신"))
        assertEquals(0, count(empty))
    }

    /** 저장하는 사이 다른 탭에 갔다 온 앞 화면도 버린 루틴을 보이지 않고 목록을 따라간다. */
    @Test
    fun homeFollowsTheRepositoryWhenTheEditorCouldNotOpen() {
        openHome(*TWO)
        gated.created = CompletableDeferred()
        compose.mainClock.autoAdvance = false
        tap(newRoutine)
        tap(hasText("기록") and isSelectable())
        settle()
        gated.created.complete(Unit)
        settle()
        compose.mainClock.advanceTimeBy(50)
        back()
        compose.mainClock.autoAdvance = true
        settle()
        assertEquals(TWO.map { it.first }, names())
        assertEquals(0, count(blankRoutine))
        assertFollowsTheRepository()
    }

    /** 루틴 탭에서 빈 새 루틴의 작성 화면을 연다. */
    private fun openBlankEditor() {
        openRoutineTab(*TWO)
        tap(newRoutine)
        waitFor(nameField)
        settle()
        assertEquals(TWO.map { it.first } + "새 루틴", names())
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private val benchRow = hasText("테스트 벤치") and isToggleable()
    private val addOne = hasText("1개 추가") and hasClickAction()

    private fun type(text: String) {
        val set = compose.onNode(nameField).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        compose.runOnUiThread { set(AnnotatedString(text)) }
    }

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        show()
    }

    private companion object {
        const val TIMEOUT = 5_000L
        const val TRANSITION_FRAMES = 60
        val TWO = arrayOf("가슴" to BENCH, "등" to PULL_UP)
    }
}
