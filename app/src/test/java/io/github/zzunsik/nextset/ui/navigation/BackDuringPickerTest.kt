package io.github.zzunsik.nextset.ui.navigation

import android.app.DatePickerDialog
import android.content.DialogInterface
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.finishedWorkout
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.ui.history.EXERCISE_HISTORY_LIST_TAG
import io.github.zzunsik.nextset.ui.history.REPORT_LIST_TAG
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.ROUTINE_EDIT_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.ROUTINE_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.TargetField
import io.github.zzunsik.nextset.ui.routine.routineTargetFieldTag
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.WORKOUT_LIST_TAG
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
import org.robolectric.shadows.ShadowDialog

/**
 * 종목 고르기를 열거나 닫는 전환 중에도 뒤로 가기가 누른 때 바로 먹는다(#238). 고르기를 여는 세 화면(루틴 편집, 운동 중, 기록 상세)에서 본다.
 *
 * - 열리는 중의 시스템 뒤로 가기는 고르기만 닫는다.
 * - "n개 추가"로 닫히는 중의 화면 뒤로 버튼은 부른 화면을 나간다. 고른 종목은 저장된다.
 * - 뒤로 버튼으로 닫히는 고르기의 뒤로 버튼은 두 번 눌린 것이라 부른 화면을 닫지 않는다(#103).
 * - 같은 기록 상세가 스택에 두 번 있어도 위의 것만 다룬다.
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 시계를 멈춰 전환 중간에 누른다. 이름과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class BackDuringPickerTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db
    private var externalOpen by mutableStateOf<ExternalOpen?>(null)

    /** 늘 있는 끝난 운동. 기록에 [BENCH]를 더하면 이 운동의 값으로 채운 세트가 들어간다. */
    private var finishedId = 0L

    private val home = hasTestTag(HOME_LIST_TAG)
    private val routineTab = hasTestTag(ROUTINE_LIST_TAG)
    private val addPast by lazy { button(R.string.history_add_past) }

    /** 세 화면의 "종목 추가" 버튼. 문구가 같다. */
    private val addExercise by lazy { button(R.string.workout_add_exercise) }

    /** 고르기를 연 화면. 종목이 많아져 "종목 추가"가 목록 아래로 밀려도 보이는 것으로 찾는다. */
    private lateinit var caller: SemanticsMatcher
    private val pickerTitle by lazy { hasText(string(R.string.exercise_picker_title)) }
    private val backButton by lazy { hasContentDescription(string(R.string.navigate_back)) and hasClickAction() }
    private val padClose by lazy { hasContentDescription(string(R.string.number_pad_close)) }
    private val benchRow = hasText("테스트 벤치") and isToggleable()
    private val benchWeight = hasContentDescription("테스트 벤치 1세트 무게", substring = true) and hasClickAction()
    private val routineWeight by lazy { hasTestTag(routineTargetFieldTag(newRoutineItemId(), TargetField.WEIGHT)) }
    private val addOne = hasText("1개 추가") and hasClickAction()
    private val newRoutine = SemanticsMatcher("새 루틴 버튼") { node ->
        node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } == listOf("새 루틴")
    } and hasClickAction()

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button(id: Int) = hasText(string(id)) and hasClickAction()

    private fun tab(id: Int) = hasText(string(id)) and isSelectable()

    private fun show(workouts: WorkoutRepository = db.workouts) {
        finishedId = runBlocking { db.finishedWorkout(at(0), mapOf(BENCH to listOf(wr(60_000, 10)))) }
        compose.setContent {
            NextSetTheme {
                NextSetNavDisplay(
                    settingsRepository = db.settings,
                    licenseRepository = FakeLicenseRepository(),
                    exerciseRepository = db.exercises,
                    workoutRepository = workouts,
                    routineRepository = db.routines,
                    backupRepository = FakeBackupRepository(),
                    externalOpen = externalOpen,
                    onExternalOpenHandled = { externalOpen = null },
                )
            }
        }
        waitFor(home)
    }

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(matcher.description, TIMEOUT) { count(matcher) > 0 }

    private fun waitGone(matcher: SemanticsMatcher) =
        compose.waitUntil("${matcher.description} 사라짐", TIMEOUT) { count(matcher) == 0 }

    /** 지금 그려진 버튼의 클릭 동작을 부른다. 프레임을 넘기지 않는다. */
    private fun tap(matcher: SemanticsMatcher) = clickOf(matcher).let { compose.runOnUiThread { it() } }

    private fun clickOf(matcher: SemanticsMatcher): () -> Unit {
        val action = compose.onNode(matcher).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        return { action() }
    }

    private fun systemBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** 데이터베이스를 쓰고 화면 상태가 따라올 시간을 준다. 시계를 멈췄으면 프레임은 그리지 않는다. */
    private fun settle() = repeat(15) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    private fun stopClock() {
        compose.mainClock.autoAdvance = false
    }

    private fun resumeClock() {
        compose.mainClock.autoAdvance = true
        settle()
    }

    private fun advanceFrames(frames: Int) = repeat(frames) {
        compose.mainClock.advanceTimeByFrame()
        settle()
    }

    private fun inProgress(): Workout? = runBlocking { db.workouts.observeInProgressWorkout().first() }

    /** 처음부터 있던 [finishedId]를 뺀 끝난 운동. */
    private fun records(): List<Workout> =
        runBlocking { db.workouts.observeFinishedWorkouts().first() }.filter { it.id != finishedId }

    private fun exerciseIds(workout: Workout?) = workout?.exercises?.map { it.exercise.id }

    private fun routineNames() = runBlocking { db.routines.observeRoutines().first() }.map { it.name }

    /** 새 루틴의 종목. */
    private fun newRoutineItems() = runBlocking {
        db.routines.observeRoutine(db.routines.observeRoutines().first().last().id).first()!!.exercises
    }

    private fun newRoutineItemId() = newRoutineItems().single().id

    private fun routineExercises() = newRoutineItems().map { it.exercise.id }

    // --- 고르기를 여는 세 화면

    private fun openRoutineEditor() {
        runBlocking { db.routines.addRoutine("가슴") }
        show()
        caller = hasTestTag(ROUTINE_EDIT_LIST_TAG)
        tap(tab(R.string.nav_routines))
        waitFor(routineTab)
        waitGone(home)
        tap(newRoutine)
        waitFor(addExercise)
        waitGone(routineTab)
        settle()
        assertEquals(listOf("가슴", "새 루틴"), routineNames())
    }

    private fun openWorkout(workouts: WorkoutRepository = db.workouts) {
        show(workouts)
        caller = hasText(string(R.string.workout_finish))
        tap(button(R.string.home_start_empty))
        waitFor(addExercise)
        waitGone(home)
        settle()
        assertTrue("빈 운동을 만들었다", inProgress() != null)
    }

    private fun openRecord(workouts: WorkoutRepository = db.workouts) {
        show(workouts)
        caller = hasText(string(R.string.report_edit_done))
        tap(tab(R.string.nav_history))
        waitFor(addPast)
        waitGone(home)
        tap(addPast)
        settle()
        val dialog = ShadowDialog.getLatestDialog() as DatePickerDialog
        compose.runOnUiThread { dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick() }
        waitFor(button(R.string.history_add_past_blank))
        tap(button(R.string.history_add_past_blank))
        waitFor(addExercise)
        waitGone(addPast)
        settle()
        assertEquals("빈 기록을 만들었다", 1, records().size)
    }

    // --- 고르기 여닫기

    /** 고르기가 그려졌고 부른 화면도 아직 그려져 있는 때까지 전환한다. */
    private fun openPickerHalfway() {
        stopClock()
        tap(addExercise)
        advanceFrames(FRAMES_HALFWAY)
        assertBothScreensAreDrawn()
    }

    private fun assertBothScreensAreDrawn() {
        assertEquals("종목 고르기가 그려져 있다", 1, count(pickerTitle))
        assertEquals("부른 화면이 그려져 있다", 1, count(caller))
    }

    private fun openPicker() {
        tap(addExercise)
        waitFor(benchRow)
        waitGone(caller)
        settle()
    }

    private fun pickBench() {
        openPicker()
        tap(benchRow)
        waitFor(addOne)
        settle()
    }

    /** "1개 추가"를 누르고 고르기와 부른 화면이 함께 그려진 때까지 전환한다. */
    private fun addAndReturnHalfway() {
        stopClock()
        tap(addOne)
        advanceFrames(FRAMES_HALFWAY)
        assertBothScreensAreDrawn()
    }

    /** 고르기의 뒤로 버튼 자리. 세 화면과 고르기의 뒤로 버튼은 같은 자리에 있다. */
    private fun backButtonPosition(): Offset = compose.onNode(backButton).fetchSemanticsNode().boundsInRoot.center

    /** 화면의 [position]을 손가락으로 누른다. 겹쳐 그려진 화면 가운데 어느 것이 받는지는 실제 앱과 같다. */
    private fun touch(position: Offset) {
        compose.onRoot().performTouchInput { click(position) }
        settle()
    }

    private fun assertBackOnCaller() {
        assertEquals("종목 고르기가 닫혔다", 0, count(pickerTitle))
        assertEquals("부른 화면이 보인다", 1, count(caller))
    }

    // --- 고르기가 열리는 중의 시스템 뒤로 가기

    private fun assertSystemBackClosesTheOpeningPicker() {
        openPickerHalfway()
        systemBack()
        resumeClock()
        assertBackOnCaller()
    }

    @Test
    fun systemBackWhileThePickerOpensReturnsToTheRoutine() {
        openRoutineEditor()
        assertSystemBackClosesTheOpeningPicker()
        assertEquals("새 루틴은 남는다", listOf("가슴", "새 루틴"), routineNames())
    }

    @Test
    fun systemBackWhileThePickerOpensReturnsToTheWorkout() {
        openWorkout()
        val id = inProgress()!!.id
        assertSystemBackClosesTheOpeningPicker()
        assertEquals("운동은 남는다", id, inProgress()?.id)
    }

    @Test
    fun systemBackWhileThePickerOpensReturnsToTheRecord() {
        openRecord()
        val id = records().single().id
        assertSystemBackClosesTheOpeningPicker()
        assertEquals("기록은 남는다", listOf(id), records().map { it.id })
    }

    /** 고르기가 아직 한 프레임도 그려지지 않았다. */
    private fun assertSystemBackClosesTheUndrawnPicker() {
        stopClock()
        tap(addExercise)
        systemBack()
        resumeClock()
        assertBackOnCaller()
    }

    @Test
    fun systemBackBeforeThePickerIsDrawnReturnsToTheRoutine() {
        openRoutineEditor()
        assertSystemBackClosesTheUndrawnPicker()
        assertEquals(listOf("가슴", "새 루틴"), routineNames())
    }

    @Test
    fun systemBackBeforeThePickerIsDrawnReturnsToTheWorkout() {
        openWorkout()
        assertSystemBackClosesTheUndrawnPicker()
        assertTrue(inProgress() != null)
    }

    @Test
    fun systemBackBeforeThePickerIsDrawnReturnsToTheRecord() {
        openRecord()
        assertSystemBackClosesTheUndrawnPicker()
        assertEquals(1, records().size)
    }

    /** 고르기가 그려지기 전에 부른 화면의 뒤로 버튼을 눌렀다. 새로 누른 것이라 고르기를 닫는다. */
    @Test
    fun backButtonBeforeThePickerIsDrawnReturnsToTheWorkout() {
        openWorkout()
        stopClock()
        tap(addExercise)
        tap(backButton)
        resumeClock()
        assertBackOnCaller()
        assertTrue(inProgress() != null)
    }

    /** 시스템 뒤로 가기는 누를 때마다 한 화면씩 닫는다(#237과 같다). 빈 운동과 빈 기록은 부른 화면을 나갈 때 버린다. */
    @Test
    fun twoSystemBacksWhileThePickerOpensLeaveTheRecordToo() {
        openRecord()
        openPickerHalfway()
        systemBack()
        systemBack()
        resumeClock()
        assertEquals("기록 목록이 보인다", 1, count(addPast))
        assertEquals(emptyList<Workout>(), records())
    }

    // --- 숫자판이 열린 채 고르기를 연다. 숫자판의 뒤로 가기가 먼저 받는다

    /** [listTag] 화면의 [field] 칸을 눌러 숫자판을 연 뒤 고르기를 열고 닫는다. */
    private fun assertSystemBackClosesThePickerOverThePad(listTag: String, field: SemanticsMatcher) {
        waitFor(field)
        compose.onNodeWithTag(listTag).performScrollToNode(field)
        tap(field)
        waitFor(padClose)
        settle()
        compose.onNodeWithTag(listTag).performScrollToNode(addExercise)
        settle()
        openPickerHalfway()
        systemBack()
        resumeClock()
        assertBackOnCaller()
    }

    @Test
    fun systemBackClosesThePickerOverAnOpenPadInTheRoutine() {
        openRoutineEditor()
        pickBench()
        tap(addOne)
        waitFor(caller)
        waitGone(pickerTitle)
        settle()
        assertSystemBackClosesThePickerOverThePad(ROUTINE_EDIT_LIST_TAG, routineWeight)
        assertEquals(listOf(BENCH), routineExercises())
    }

    @Test
    fun systemBackClosesThePickerOverAnOpenPadInTheWorkout() {
        openWorkout()
        runBlocking { db.workouts.addExercise(inProgress()!!.id, BENCH) }
        assertSystemBackClosesThePickerOverThePad(WORKOUT_LIST_TAG, benchWeight)
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    @Test
    fun systemBackClosesThePickerOverAnOpenPadInTheRecord() {
        openRecord()
        runBlocking { db.workouts.addExercise(records().single().id, BENCH) }
        assertSystemBackClosesThePickerOverThePad(REPORT_LIST_TAG, benchWeight)
        assertEquals(listOf(BENCH), exerciseIds(records().single()))
    }

    // --- "1개 추가"로 돌아오는 중의 화면 뒤로 버튼

    private fun touchBackWhileReturning() {
        pickBench()
        val position = backButtonPosition()
        addAndReturnHalfway()
        touch(position)
        resumeClock()
        assertEquals("종목 고르기가 닫혔다", 0, count(pickerTitle))
        assertEquals("부른 화면을 나갔다", 0, count(caller))
    }

    @Test
    fun backButtonWhileReturningToTheRoutineLeavesIt() {
        openRoutineEditor()
        touchBackWhileReturning()
        assertEquals("루틴 탭이 보인다", 1, count(routineTab))
        assertEquals("고른 종목이 저장됐다", listOf(BENCH), routineExercises())
    }

    @Test
    fun backButtonWhileReturningToTheWorkoutLeavesIt() {
        openWorkout()
        touchBackWhileReturning()
        assertEquals("홈이 보인다", 1, count(home))
        assertEquals("고른 종목이 저장됐다", listOf(BENCH), exerciseIds(inProgress()))
    }

    @Test
    fun backButtonWhileReturningToTheRecordLeavesIt() {
        openRecord()
        touchBackWhileReturning()
        assertEquals("기록 목록이 보인다", 1, count(addPast))
        assertEquals("고른 종목이 저장됐다", listOf(BENCH), exerciseIds(records().single()))
    }

    /** 부른 화면이 그려지기 전에 눌렀다. 고른 종목을 저장한 뒤 나가고, 여러 번 눌러도 부른 화면 하나만 나간다. */
    private fun pressBackBeforeTheCallerIsDrawn() {
        pickBench()
        stopClock()
        val add = clickOf(addOne)
        val back = clickOf(backButton)
        compose.runOnUiThread {
            add()
            repeat(3) { back() }
        }
        resumeClock()
        assertEquals("부른 화면을 나갔다", 0, count(caller))
    }

    @Test
    fun backButtonBeforeTheRoutineIsDrawnSavesAndLeavesOnlyIt() {
        openRoutineEditor()
        pressBackBeforeTheCallerIsDrawn()
        assertEquals("루틴 탭이 보인다", 1, count(routineTab))
        assertEquals(listOf(BENCH), routineExercises())
    }

    @Test
    fun backButtonBeforeTheWorkoutIsDrawnSavesAndLeavesOnlyIt() {
        openWorkout()
        pressBackBeforeTheCallerIsDrawn()
        assertEquals("홈이 보인다", 1, count(home))
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    @Test
    fun backButtonBeforeTheRecordIsDrawnSavesAndLeavesOnlyIt() {
        openRecord()
        pressBackBeforeTheCallerIsDrawn()
        assertEquals("기록 목록이 보인다", 1, count(addPast))
        assertEquals(listOf(BENCH), exerciseIds(records().single()))
    }

    /** 뒤로 버튼을 누른 뒤 부른 화면이 그려지기 전에 시스템 뒤로 가기로 닫혔다. 다시 연 화면은 저절로 나가지 않는다. */
    @Test
    fun workoutReopenedAfterAnUnusedBackPressStaysOpen() {
        openWorkout()
        pickBench()
        stopClock()
        val add = clickOf(addOne)
        val back = clickOf(backButton)
        compose.runOnUiThread {
            add()
            back()
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        resumeClock()
        assertEquals("홈이 보인다", 1, count(home))
        tap(button(R.string.home_resume))
        // 고른 종목이 이미 저장돼 있어 "종목 추가"는 목록 아래에 있다(#251).
        waitFor(caller)
        settle()
        assertBackOnCaller()
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(addExercise)
        assertEquals(1, count(addExercise))
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    // --- 뒤로 버튼을 두 번 눌렀다(#103)

    private fun touchBackTwice() {
        openPicker()
        val position = backButtonPosition()
        stopClock()
        touch(position)
        advanceFrames(FRAMES_HALFWAY)
        assertBothScreensAreDrawn()
        touch(position)
        resumeClock()
        assertBackOnCaller()
    }

    @Test
    fun backButtonPressedTwiceKeepsTheRoutine() {
        openRoutineEditor()
        touchBackTwice()
        assertEquals(listOf("가슴", "새 루틴"), routineNames())
    }

    @Test
    fun backButtonPressedTwiceKeepsTheWorkout() {
        openWorkout()
        touchBackTwice()
        assertTrue(inProgress() != null)
    }

    @Test
    fun backButtonPressedTwiceKeepsTheRecord() {
        openRecord()
        touchBackTwice()
        assertEquals(1, records().size)
    }

    // --- 저장을 기다리는 나가기 뒤에 고르기를 열었다가 닫는다. 나가기는 취소됐으므로 부른 화면에 머문다

    /** 앞선 저장이 [gate]를 기다리는 동안 뒤로 가기, "종목 추가", 뒤로 가기를 차례로 누른다. */
    private fun leaveThenOpenAndCloseThePicker(gate: CompletableDeferred<Unit>) {
        waitFor(addExercise)
        stopClock()
        systemBack()
        tap(addExercise)
        advanceFrames(FRAMES_HALFWAY)
        systemBack()
        gate.complete(Unit)
        resumeClock()
        assertBackOnCaller()
    }

    /** [PULL_UP]을 더하는 저장만 [gate]가 열릴 때까지 기다린다. */
    private fun slowToAdd(gate: CompletableDeferred<Unit>) = object : WorkoutRepository by db.workouts {
        override suspend fun addExercise(workoutId: Long, exerciseId: String, setCount: Int): Long {
            gate.await()
            return db.workouts.addExercise(workoutId, exerciseId, setCount)
        }
    }

    @Test
    fun openingThePickerCancelsAPendingLeaveOfTheWorkout() {
        val gate = CompletableDeferred<Unit>()
        openWorkout(slowToAdd(gate))
        pickBench()
        tap(addOne)
        waitGone(pickerTitle)
        settle()
        leaveThenOpenAndCloseThePicker(gate)
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    @Test
    fun openingThePickerCancelsAPendingLeaveOfTheRecord() {
        val gate = CompletableDeferred<Unit>()
        openRecord(slowToAdd(gate))
        pickBench()
        tap(addOne)
        waitGone(pickerTitle)
        settle()
        leaveThenOpenAndCloseThePicker(gate)
        assertEquals(listOf(BENCH), exerciseIds(records().single()))
    }

    // --- "1개 추가"로 닫힌 고르기를 전환 중에 다시 열었다. 다시 연 고르기는 뒤로 가기로 닫혔으므로 뒤로 버튼은 두 번 눌린 것이다

    /** 다시 연 고르기를 시스템 뒤로 가기로 닫은 뒤 사라지는 고르기의 뒤로 버튼을 누른다. 부른 화면에 머문다. */
    private fun reopenWhileReturning() {
        pickBench()
        val back = clickOf(backButton)
        addAndReturnHalfway()
        tap(addExercise)
        advanceFrames(2)
        systemBack()
        advanceFrames(2)
        compose.runOnUiThread { back() }
        resumeClock()
        assertBackOnCaller()
    }

    @Test
    fun backButtonOfAReopenedPickerKeepsTheRoutine() {
        openRoutineEditor()
        reopenWhileReturning()
        assertEquals(listOf(BENCH), routineExercises())
    }

    @Test
    fun backButtonOfAReopenedPickerKeepsTheWorkout() {
        openWorkout()
        reopenWhileReturning()
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    // --- 스택이 [기록, 종목별 기록, 같은 기록]이다. 두 기록 상세의 키가 같다

    private val exerciseHistory = hasTestTag(EXERCISE_HISTORY_LIST_TAG)
    private val recordRow by lazy { button(R.string.workout_empty_title) }
    private val benchHeader = hasText("테스트 벤치") and hasClickAction()

    /** 두 목록 모두 새 기록이 위에 있다. 첫 줄이 [finishedId]다. */
    private fun tapNewestRecord() {
        val action = compose.onAllNodes(recordRow).onFirst().fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread { action() }
    }

    /** 아래의 기록 상세를 연다. 더 오래된 기록이 있어 [BENCH]를 또 더하면 그 값으로 채운 세트가 들어간다. */
    private fun openFinishedRecord() {
        runBlocking { db.finishedWorkout(at(-10_000), mapOf(BENCH to listOf(wr(50_000, 10)))) }
        show()
        tap(tab(R.string.nav_history))
        waitFor(recordRow)
        waitGone(home)
        tapNewestRecord()
        waitFor(benchHeader)
        waitGone(addPast)
        settle()
    }

    /** 종목별 기록을 거쳐 위의 기록 상세를 연다. */
    private fun openTheSameRecordAgain() {
        openFinishedRecord()
        tap(benchHeader)
        waitFor(exerciseHistory)
        waitGone(benchHeader)
        settle()
        tapNewestRecord()
        waitFor(benchHeader)
        waitGone(exerciseHistory)
        settle()
    }

    /** 위의 기록 상세를 수정 상태로 바꾼다. */
    private fun editTheSameRecordAgain() {
        openTheSameRecordAgain()
        caller = hasText(string(R.string.report_edit_done))
        tap(button(R.string.report_edit))
        waitFor(caller)
        settle()
        compose.onNodeWithTag(REPORT_LIST_TAG).performScrollToNode(addExercise)
        settle()
    }

    private fun assertOnExerciseHistory() {
        assertEquals("종목별 기록이 보인다", 1, count(exerciseHistory))
        assertEquals("기록 상세가 닫혔다", 0, count(hasTestTag(REPORT_LIST_TAG)))
    }

    private fun finishedExercises() =
        exerciseIds(runBlocking { db.workouts.observeFinishedWorkouts().first() }.single { it.id == finishedId })

    @Test
    fun backButtonTouchedTwiceClosesOnlyTheUpperRecord() {
        openTheSameRecordAgain()
        val position = backButtonPosition()
        stopClock()
        touch(position)
        advanceFrames(FRAMES_HALFWAY)
        assertEquals("사라지는 기록 상세가 아직 그려져 있다", 1, count(benchHeader))
        touch(position)
        resumeClock()
        assertOnExerciseHistory()
    }

    private fun backButtons() = compose.onAllNodes(backButton).fetchSemanticsNodes()

    /** 아래의 기록 상세가 사라지기 전에 위의 기록 상세가 열리면 두 화면이 화면 상태를 함께 쓴다. 그래도 한 화면만 닫는다. */
    @Test
    fun backButtonPressedTwiceRightAfterReopeningClosesOnlyTheUpperRecord() {
        openFinishedRecord()
        val below = backButtons().single().id
        stopClock()
        tap(benchHeader)
        advanceFrames(FRAMES_HALFWAY)
        val exerciseHistoryBack = backButtons().single { it.id != below }.id
        tapNewestRecord()
        advanceFrames(FRAMES_HALFWAY)
        val back = backButtons().single { it.id != exerciseHistoryBack }.config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread { back() }
        advanceFrames(2)
        compose.runOnUiThread { back() }
        resumeClock()
        assertOnExerciseHistory()
    }

    /** 이미 닫힌 화면이 받은 시스템 뒤로 가기는 버튼과 같이 아무것도 하지 않는다. 같은 키가 한 번만 있을 때와 같다. */
    @Test
    fun twoSystemBacksWhileTheUpperRecordClosesStayOnTheExerciseHistory() {
        openTheSameRecordAgain()
        stopClock()
        systemBack()
        advanceFrames(FRAMES_HALFWAY)
        assertEquals("사라지는 기록 상세가 아직 그려져 있다", 1, count(benchHeader))
        systemBack()
        resumeClock()
        assertOnExerciseHistory()
    }

    /** 밑의 기록 상세도 돌아온 뒤에는 그대로 움직인다. */
    @Test
    fun theLowerRecordWorksAfterTheUpperOneIsClosed() {
        openTheSameRecordAgain()
        systemBack()
        settle()
        systemBack()
        settle()
        caller = hasText(string(R.string.report_edit_done))
        tap(button(R.string.report_edit))
        waitFor(caller)
        settle()
        compose.onNodeWithTag(REPORT_LIST_TAG).performScrollToNode(addExercise)
        assertSystemBackClosesTheOpeningPicker()
        systemBack()
        settle()
        assertEquals("기록 목록이 보인다", 1, count(addPast))
    }

    @Test
    fun systemBackWhileThePickerOpensReturnsToTheUpperRecord() {
        editTheSameRecordAgain()
        assertSystemBackClosesTheOpeningPicker()
        systemBack()
        settle()
        assertOnExerciseHistory()
        assertEquals(listOf(BENCH), finishedExercises())
    }

    @Test
    fun systemBackBeforeThePickerIsDrawnReturnsToTheUpperRecord() {
        editTheSameRecordAgain()
        assertSystemBackClosesTheUndrawnPicker()
        systemBack()
        settle()
        assertOnExerciseHistory()
    }

    @Test
    fun backButtonWhileReturningToTheUpperRecordLeavesOnlyIt() {
        editTheSameRecordAgain()
        touchBackWhileReturning()
        assertOnExerciseHistory()
        assertEquals("고른 종목이 저장됐다", listOf(BENCH, BENCH), finishedExercises())
    }

    @Test
    fun backButtonBeforeTheUpperRecordIsDrawnSavesAndLeavesOnlyIt() {
        editTheSameRecordAgain()
        pressBackBeforeTheCallerIsDrawn()
        assertOnExerciseHistory()
        assertEquals(listOf(BENCH, BENCH), finishedExercises())
    }

    // --- 고른 종목을 지키는 `leave`와 저장(PR #250 검증의 4번, 5번)

    /** 고르기가 열리는 전환 중이라 부른 화면이 그려져 있다. "1개 추가" 직후의 뒤로 가기를 부른 화면의 `leave`가 바로 받는다. */
    private fun pickDuringTheTransitionAndGoBack() {
        openPickerHalfway()
        tap(benchRow)
        advanceFrames(2)
        tap(addOne)
        systemBack()
        resumeClock()
        assertEquals("부른 화면을 나갔다", 0, count(caller))
    }

    @Test
    fun workoutLeaveSavesPickedExercisesFirst() {
        openWorkout()
        pickDuringTheTransitionAndGoBack()
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    @Test
    fun recordLeaveSavesPickedExercisesFirst() {
        openRecord()
        pickDuringTheTransitionAndGoBack()
        assertEquals(listOf(BENCH), exerciseIds(records().singleOrNull()))
    }

    /** 저장이 느려 운동 중 화면이 사라진 뒤에야 끝난다. 그래도 저장을 마치고, 그 전에 손대지 않은 운동으로 보지 않는다. */
    @Test
    fun exerciseSavedAfterTheWorkoutScreenIsGoneIsKept() {
        val gate = CompletableDeferred<Unit>()
        openWorkout(slowToAdd(gate))
        pickBench()
        tap(addOne)
        waitFor(caller)
        waitGone(pickerTitle)
        settle()
        assertEquals("아직 저장되지 않았다", emptyList<String>(), exerciseIds(inProgress()))
        compose.runOnUiThread { externalOpen = ExternalOpen.Summary(finishedId) }
        settle()
        waitGone(caller)
        gate.complete(Unit)
        settle()
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    private companion object {
        const val TIMEOUT = 5_000L

        /** 전환(700ms)의 중간. 두 화면이 함께 그려져 있다. */
        const val FRAMES_HALFWAY = 10
    }
}
