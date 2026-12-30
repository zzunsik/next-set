package io.github.zzunsik.nextset.ui.navigation

import android.app.DatePickerDialog
import android.content.DialogInterface
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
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
import io.github.zzunsik.nextset.data.repository.finishedWorkout
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.SetTimer
import io.github.zzunsik.nextset.domain.rest.SetTimerFinished
import io.github.zzunsik.nextset.domain.rest.SetTimerState
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
import org.robolectric.shadows.ShadowLooper

/**
 * "지난 운동 적기"의 빈 기록과 "빈 운동"은 화면이 어떻게 닫혀도 남지 않고, 넣은 내용이 있으면 어떤 순서로도 남는다(#236).
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 시계를 멈춰 화면이 그려지기 전과 전환 중간에 닫는다. 이름과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class UntouchedRecordTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db
    private var externalOpen by mutableStateOf<ExternalOpen?>(null)
    private val setTimer = FakeSetTimer()

    /** 늘 있는 끝난 운동. 알림이 이 운동의 요약을 연다. */
    private var finishedId = 0L

    private val home = hasTestTag(HOME_LIST_TAG)
    private val startEmpty by lazy { button(R.string.home_start_empty) }
    private val addPast by lazy { button(R.string.history_add_past) }
    private val blankRecord by lazy { button(R.string.history_add_past_blank) }
    private val blankRecordRow by lazy { hasText(string(R.string.workout_empty_title)) and hasClickAction() and hasText("0세트", substring = true) }
    private val addExercise by lazy { button(R.string.workout_add_exercise) }
    private val finishWorkout by lazy { hasText(string(R.string.workout_finish)) }
    private val noteField = hasSetTextAction()
    private val benchRow = hasText("테스트 벤치") and isToggleable()
    private val addOne = hasText("1개 추가") and hasClickAction()

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button(id: Int) = hasText(string(id)) and hasClickAction()

    private fun tab(id: Int) = hasText(string(id)) and isSelectable()

    private fun show(workouts: WorkoutRepository = db.workouts) {
        finishedId = runBlocking { db.finishedWorkout(at(0), mapOf(BENCH to listOf(wr(60_000, 10)))) }
        compose.setContent(content(workouts))
        waitFor(home)
    }

    /** 저장된 상태를 되찾으려면 다시 만든 액티비티도 같은 자리의 내용을 그려야 한다([recreate]). */
    private fun content(workouts: WorkoutRepository): @Composable () -> Unit = { App(workouts) }

    @Composable
    private fun App(workouts: WorkoutRepository) {
        NextSetTheme {
            NextSetNavDisplay(
                settingsRepository = db.settings,
                licenseRepository = FakeLicenseRepository(),
                exerciseRepository = db.exercises,
                workoutRepository = workouts,
                routineRepository = db.routines,
                backupRepository = FakeBackupRepository(),
                setTimer = setTimer,
                externalOpen = externalOpen,
                onExternalOpenHandled = { externalOpen = null },
            )
        }
    }

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(matcher.description, TIMEOUT) { count(matcher) > 0 }

    /** 지금 그려진 버튼의 클릭 동작을 부른다. 프레임을 넘기지 않는다. */
    private fun tap(matcher: SemanticsMatcher) {
        val action = compose.onNode(matcher).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread { action() }
    }

    /** 메모 칸을 연다. 친 글자는 바로 저장된다. */
    private fun openNote() {
        tap(button(R.string.report_note_add))
        waitFor(noteField)
        settle()
    }

    private fun type(text: String) {
        val setText = compose.onNode(noteField).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        compose.runOnUiThread { setText(AnnotatedString(text)) }
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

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

    private fun inProgress(): Workout? = runBlocking { db.workouts.observeInProgressWorkout().first() }

    /** 처음부터 있던 [finishedId]를 뺀 끝난 운동. */
    private fun records(): List<Workout> =
        runBlocking { db.workouts.observeFinishedWorkouts().first() }.filter { it.id != finishedId }

    /** 화면이 사라진 뒤에도 메인 스레드를 돌리며 [condition]을 기다린다. */
    private fun idleUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TIMEOUT * 1_000_000
        while (!condition() && System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
    }

    private fun openHistory(workouts: WorkoutRepository = db.workouts) {
        show(workouts)
        tap(tab(R.string.nav_history))
        waitFor(addPast)
        compose.waitUntil(TIMEOUT) { count(home) == 0 }
    }

    /** "지난 운동 적기"에서 오늘을 골라 "빈 기록"을 고르는 대화상자까지 연다. */
    private fun chooseToday() {
        tap(addPast)
        settle()
        val dialog = ShadowDialog.getLatestDialog() as DatePickerDialog
        compose.runOnUiThread { dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick() }
        waitFor(blankRecord)
    }

    private fun openBlankRecord(workouts: WorkoutRepository = db.workouts) {
        openHistory(workouts)
        chooseToday()
        tap(blankRecord)
        waitFor(addExercise)
        compose.waitUntil(TIMEOUT) { count(addPast) == 0 }
        settle()
        assertEquals("빈 기록을 만들었다", 1, records().size)
    }

    private fun openEmptyWorkout(workouts: WorkoutRepository = db.workouts) {
        show(workouts)
        tap(startEmpty)
        waitFor(finishWorkout)
        compose.waitUntil(TIMEOUT) { count(home) == 0 }
        settle()
        assertTrue("빈 운동을 만들었다", inProgress() != null)
    }

    private fun openPicker() {
        tap(addExercise)
        waitFor(benchRow)
        compose.waitUntil(TIMEOUT) { count(addExercise) == 0 }
        settle()
    }

    private fun pickBench() {
        openPicker()
        tap(benchRow)
        waitFor(addOne)
        settle()
    }

    /** 종목 고르기가 그려졌고 아래 화면도 아직 그려져 있는 때까지 전환한다. */
    private fun openPickerHalfway() {
        stopClock()
        tap(addExercise)
        repeat(10) {
            compose.mainClock.advanceTimeByFrame()
            settle()
        }
        assertEquals("종목 고르기가 그려졌다", 1, count(benchRow))
        assertEquals("아래 화면이 아직 그려져 있다", 1, count(addExercise))
    }

    private fun notify(open: ExternalOpen) = compose.runOnUiThread { externalOpen = open }

    private fun openSummaryFromNotification() {
        notify(ExternalOpen.Summary(finishedId))
        settle()
    }

    private fun closeApp() {
        compose.runOnUiThread { compose.activity.finish() }
        compose.activityRule.scenario.close()
    }

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        compose.runOnUiThread { compose.activity.setContent(content = content(db.workouts)) }
        settle()
    }

    private fun exerciseIds(workout: Workout?) = workout?.exercises?.map { it.exercise.id }

    // --- 빈 기록

    @Test
    fun backBeforeTheRecordIsDrawnLeavesNoBlankRecord() {
        openHistory()
        chooseToday()
        stopClock()
        tap(blankRecord)
        settle()
        assertEquals("기록이 저장됐다", 1, records().size)
        back()
        resumeClock()
        assertEquals(emptyList<Workout>(), records())
        assertEquals("기록 목록이 보인다", 1, count(addPast))
    }

    /** 기록을 저장하는 사이에 뒤로 가 기록 탭이 닫혔다. 저장이 끝나도 열 화면이 없다. */
    @Test
    fun backWhileTheRecordIsBeingSavedLeavesNoBlankRecord() {
        val gate = CompletableDeferred<Unit>()
        openHistory(object : WorkoutRepository by db.workouts {
            override suspend fun addPastWorkout(startedAt: Instant, finishedAt: Instant, routineId: Long?): Long =
                db.workouts.addPastWorkout(startedAt, finishedAt, routineId).also { gate.await() }
        })
        chooseToday()
        stopClock()
        tap(blankRecord)
        settle()
        back()
        gate.complete(Unit)
        resumeClock()
        assertEquals("홈이 보인다", 1, count(home))
        assertEquals(emptyList<Workout>(), records())
    }

    /** 저장이 끝나기 전에 기록 탭이 전환까지 마치고 사라졌다. */
    @Test
    fun recordSavedAfterTheHistoryTabIsGoneIsNotLeft() {
        val gate = CompletableDeferred<Unit>()
        openHistory(object : WorkoutRepository by db.workouts {
            override suspend fun addPastWorkout(startedAt: Instant, finishedAt: Instant, routineId: Long?): Long =
                db.workouts.addPastWorkout(startedAt, finishedAt, routineId).also { gate.await() }
        })
        chooseToday()
        tap(blankRecord)
        settle()
        back()
        compose.waitUntil(TIMEOUT) { count(home) == 1 && count(addPast) == 0 }
        settle()
        gate.complete(Unit)
        settle()
        assertEquals(emptyList<Workout>(), records())
    }

    @Test
    fun repeatedBacksFromThePickerLeaveNoBlankRecord() {
        openBlankRecord()
        openPicker()
        stopClock()
        back()
        back()
        resumeClock()
        assertEquals("기록 목록이 보인다", 1, count(addPast))
        assertEquals(emptyList<Workout>(), records())
    }

    @Test
    fun notificationOverABlankRecordLeavesNoBlankRecord() {
        openBlankRecord()
        openSummaryFromNotification()
        assertEquals(emptyList<Workout>(), records())
    }

    @Test
    fun notificationOverThePickerLeavesNoBlankRecord() {
        openBlankRecord()
        openPicker()
        openSummaryFromNotification()
        assertEquals(emptyList<Workout>(), records())
    }

    @Test
    fun closingTheAppLeavesNoBlankRecord() {
        openBlankRecord()
        closeApp()
        idleUntil { records().isEmpty() }
        assertEquals(emptyList<Workout>(), records())
    }

    // --- 빈 운동

    /** 스택에 홈만 있던 동안에는 앱이 뒤로 가기를 받지 않아, 화면이 그려지기 전의 뒤로 가기가 앱을 닫는다. */
    @Test
    fun backBeforeTheWorkoutIsDrawnLeavesNothingInProgress() {
        show()
        stopClock()
        tap(startEmpty)
        settle()
        assertTrue("운동이 저장됐다", inProgress() != null)
        back()
        assertTrue("앱이 닫힌다", compose.activity.isFinishing)
        compose.activityRule.scenario.close()
        idleUntil { inProgress() == null }
        assertEquals(null, inProgress())
    }

    /** 운동을 저장하는 사이에 뒤로 가 앱이 닫히는 중이다. 화면은 아직 있지만 운동을 열지 않고 버린다. */
    @Test
    fun closingWhileTheWorkoutIsBeingSavedLeavesNothingInProgress() {
        val gate = CompletableDeferred<Unit>()
        show(object : WorkoutRepository by db.workouts {
            override suspend fun startEmpty(now: Instant): Long = db.workouts.startEmpty(now).also { gate.await() }
        })
        tap(startEmpty)
        settle()
        assertTrue("운동이 저장됐다", inProgress() != null)
        compose.runOnUiThread {
            compose.activity.finish()
            gate.complete(Unit)
        }
        settle()
        idleUntil { inProgress() == null }
        assertEquals(null, inProgress())
    }

    /** 앱이 닫힌 뒤에야 운동의 저장이 끝난다. */
    @Test
    fun workoutSavedAfterTheAppIsClosedIsNotLeft() {
        val gate = CompletableDeferred<Unit>()
        show(object : WorkoutRepository by db.workouts {
            override suspend fun startEmpty(now: Instant): Long = db.workouts.startEmpty(now).also { gate.await() }
        })
        tap(startEmpty)
        settle()
        closeApp()
        assertTrue("운동이 저장됐다", inProgress() != null)
        gate.complete(Unit)
        idleUntil { inProgress() == null }
        assertEquals(null, inProgress())
    }

    /** 운동을 저장하는 사이에 하단 탭을 눌렀다. 운동을 열지 못하면 "진행 중" 카드도 남지 않는다. */
    @Test
    fun workoutNotOpenedBecauseATabWasTappedIsNotLeft() {
        val gate = CompletableDeferred<Unit>()
        show(object : WorkoutRepository by db.workouts {
            override suspend fun startEmpty(now: Instant): Long = db.workouts.startEmpty(now).also { gate.await() }
        })
        stopClock()
        tap(startEmpty)
        settle()
        tap(tab(R.string.nav_settings))
        gate.complete(Unit)
        resumeClock()
        assertEquals(0, count(finishWorkout))
        assertEquals(null, inProgress())
    }

    @Test
    fun repeatedBacksFromThePickerLeaveNothingInProgress() {
        openEmptyWorkout()
        openPicker()
        stopClock()
        back()
        back()
        resumeClock()
        assertEquals("홈이 보인다", 1, count(home))
        assertEquals("진행 중 카드가 없다", 0, count(button(R.string.home_resume)))
        assertEquals(null, inProgress())
    }

    @Test
    fun notificationOverAnUntouchedWorkoutLeavesNothingInProgress() {
        openEmptyWorkout()
        openSummaryFromNotification()
        assertEquals(null, inProgress())
    }

    @Test
    fun notificationOverThePickerLeavesNothingInProgress() {
        openEmptyWorkout()
        openPicker()
        openSummaryFromNotification()
        assertEquals(null, inProgress())
    }

    // --- 넣은 내용이 있는 기록

    /** 메모를 치자마자(저장이 끝나기 전에) 알림으로 들어온다. */
    @Test
    fun recordWithANoteTypedJustBeforeTheNotificationIsKept() {
        openBlankRecord()
        openNote()
        stopClock()
        type("지어낸 메모")
        notify(ExternalOpen.Summary(finishedId))
        resumeClock()
        assertEquals(listOf("지어낸 메모"), records().map { it.note })
    }

    /** 저장이 느려 화면이 사라진 뒤에야 끝난다. 그래도 저장을 마치고, 그 전에 비었다고 보지 않는다. */
    @Test
    fun noteSavedAfterTheScreenIsGoneIsKept() {
        val gate = CompletableDeferred<Unit>()
        openBlankRecord(object : WorkoutRepository by db.workouts {
            override suspend fun updateWorkoutNote(workoutId: Long, note: String?) {
                gate.await()
                db.workouts.updateWorkoutNote(workoutId, note)
            }
        })
        openNote()
        type("지어낸 메모")
        openSummaryFromNotification()
        compose.waitUntil(TIMEOUT) { count(addExercise) == 0 }
        gate.complete(Unit)
        settle()
        assertEquals(listOf("지어낸 메모"), records().map { it.note })
    }

    @Test
    fun recordWithANoteIsKeptWhenTheAppIsClosed() {
        openBlankRecord()
        openNote()
        type("지어낸 메모")
        settle()
        closeApp()
        Thread.sleep(500)
        ShadowLooper.idleMainLooper()
        assertEquals(listOf("지어낸 메모"), records().map { it.note })
    }

    /** 날짜나 시간만 고친 기록도 사용자가 넣은 것이다. */
    @Test
    fun recordWithOnlyItsTimeChangedIsKept() {
        openBlankRecord()
        val record = records().single()
        runBlocking { db.workouts.updateWorkoutTimes(record.id, record.startedAt, record.finishedAt!!.plusSeconds(600)) }
        settle()
        openSummaryFromNotification()
        assertEquals(listOf(record.id), records().map { it.id })
    }

    /** 완료하지 않은 세트에 값만 적었다. */
    @Test
    fun recordWithAnIncompleteSetIsKept() {
        openBlankRecord()
        val record = records().single()
        runBlocking { db.workouts.addExercise(record.id, PULL_UP) }
        settle()
        openSummaryFromNotification()
        assertEquals(listOf(PULL_UP), exerciseIds(records().singleOrNull()))
    }

    /** "1개 추가"를 누른 직후 뒤로 갔다. 고른 종목은 아직 저장되지 않았다. 다시 열면 들어온다. */
    @Test
    fun recordWithJustPickedExercisesIsKeptWhenGoingBack() {
        openBlankRecord()
        pickBench()
        stopClock()
        tap(addOne)
        back()
        resumeClock()
        assertEquals("기록 목록이 보인다", 1, count(addPast))
        val record = records().single()
        tap(hasText(string(R.string.workout_empty_title)) and hasClickAction() and hasText("0세트", substring = true))
        settle()
        assertEquals(listOf(BENCH), exerciseIds(records().single { it.id == record.id }))
    }

    @Test
    fun recordWithJustPickedExercisesIsKeptWhenANotificationOpens() {
        openBlankRecord()
        pickBench()
        stopClock()
        tap(addOne)
        notify(ExternalOpen.Summary(finishedId))
        resumeClock()
        assertEquals(1, records().size)
    }

    /** 메모만 치고 바로 뒤로 갔다(#252). 기록이 목록에 보인다. */
    @Test
    fun recordWithOnlyANoteIsKeptWhenGoingBack() {
        openBlankRecord()
        openNote()
        type("지어낸 메모")
        back()
        waitFor(addPast)
        settle()
        assertEquals(listOf("지어낸 메모"), records().map { it.note })
        assertEquals("목록에 보인다", 1, count(blankRecordRow))
    }

    /** 새 기록에서 지난 기록이 없는 종목을 고르고 "1개 추가"를 누른다. 시계는 멈춘 채다. */
    private fun addPullUpToBlankRecord() {
        openBlankRecord()
        openPicker()
        tap(hasText("테스트 풀업") and isToggleable())
        waitFor(addOne)
        settle()
        stopClock()
        tap(addOne)
    }

    /** 목록에서 기록을 열어 종목이 보이는지 보고 그냥 나간다. 그래도 종목이 남는다. */
    private fun reopenAndLeaveKeepsPullUp() {
        assertEquals("기록 목록이 보인다", 1, count(addPast))
        tap(blankRecordRow)
        waitFor(hasText("테스트 풀업"))
        compose.waitUntil(TIMEOUT) { count(addPast) == 0 }
        settle()
        back()
        waitFor(addPast)
        settle()
        assertEquals(listOf(PULL_UP), exerciseIds(records().singleOrNull()))
    }

    /** 고르기에서 돌아오는 전환 중에, 기록 상세가 그려진 뒤 뒤로 갔다(#252). */
    @Test
    fun recordWithANewExerciseIsKeptWhenGoingBackWhileReturning() {
        addPullUpToBlankRecord()
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            settle()
        }
        assertEquals("기록 상세가 그려졌다", 1, count(addExercise))
        back()
        resumeClock()
        assertEquals(listOf(PULL_UP), exerciseIds(records().singleOrNull()))
        reopenAndLeaveKeepsPullUp()
    }

    /** 기록 상세가 다시 그려지기 전에 뒤로 갔다(#252). 고른 종목은 다시 열 때 들어오고, 그 뒤로는 그냥 나가도 남는다. */
    @Test
    fun recordWithAJustPickedNewExerciseIsKeptWhenGoingBack() {
        addPullUpToBlankRecord()
        back()
        resumeClock()
        reopenAndLeaveKeepsPullUp()
    }

    /** 원래 있던 기록은 비어 있어도 지우지 않는다. */
    @Test
    fun existingBlankRecordIsKept() {
        val old = runBlocking { db.workouts.addPastWorkout(at(10), at(70)) }
        openHistory()
        tap(hasText(string(R.string.workout_empty_title)) and hasClickAction() and hasText("0세트", substring = true))
        compose.waitUntil(TIMEOUT) { count(addPast) == 0 }
        openSummaryFromNotification()
        assertEquals(listOf(old), records().map { it.id })
    }

    // --- 넣은 내용이 있는 운동

    @Test
    fun workoutStartedJustBeforeTheNotificationIsKept() {
        openEmptyWorkout()
        stopClock()
        tap(button(R.string.workout_start))
        notify(ExternalOpen.Summary(finishedId))
        resumeClock()
        assertEquals(true, inProgress()?.isStarted)
    }

    @Test
    fun workoutWithJustPickedExercisesIsKeptWhenGoingBack() {
        openEmptyWorkout()
        pickBench()
        stopClock()
        tap(addOne)
        back()
        resumeClock()
        assertEquals("홈이 보인다", 1, count(home))
        tap(button(R.string.home_resume))
        waitFor(finishWorkout)
        settle()
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    /** 세트 타이머가 먼저 돌기 시작하고 운동 시작은 그 뒤에 저장된다(알림의 '타이머 시작'). 그사이에 버리지 않는다. */
    @Test
    fun workoutWithARunningSetTimerIsKept() {
        openEmptyWorkout()
        val id = inProgress()!!.id
        compose.runOnUiThread { setTimer.state.value = SetTimerState(id, setId = 1, endsAt = 60_000, totalMillis = 60_000, alertSeconds = null) }
        openSummaryFromNotification()
        assertEquals(id, inProgress()?.id)
    }

    /** 종목 고르기 밑에 있던 운동을 알림이 다시 연다. 닫힌 화면과 새로 연 화면이 같은 운동이다. */
    @Test
    fun workoutReopenedByTheNotificationIsKept() {
        openEmptyWorkout()
        val id = inProgress()!!.id
        openPicker()
        notify(ExternalOpen.FinishWorkout(id))
        settle()
        assertEquals(id, inProgress()?.id)
        assertEquals("운동 중 화면이 보인다", 1, count(finishWorkout))
    }

    @Test
    fun workoutIsKeptWhenTheActivityIsRecreated() {
        openEmptyWorkout()
        val id = inProgress()!!.id
        recreate()
        assertEquals(id, inProgress()?.id)
        assertEquals("운동 중 화면이 보인다", 1, count(finishWorkout))
    }

    // --- 종목 고르기가 열리는 전환 중의 뒤로 가기. 아래 화면이 아직 그려져 있어 뒤로 가기를 받는다

    @Test
    fun backWhileThePickerOpensDoesNotDiscardTheWorkoutBelow() {
        openEmptyWorkout()
        val id = inProgress()!!.id
        openPickerHalfway()
        back()
        resumeClock()
        assertEquals(id, inProgress()?.id)
        // 뒤로 가기가 고르기를 닫았으므로(#238) 다시 연다.
        openPicker()
        tap(benchRow)
        waitFor(addOne)
        tap(addOne)
        waitFor(finishWorkout)
        settle()
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    @Test
    fun backWhileThePickerOpensDoesNotDiscardTheRecordBelow() {
        openBlankRecord()
        val id = records().single().id
        openPickerHalfway()
        back()
        resumeClock()
        assertEquals(listOf(id), records().map { it.id })
        // 뒤로 가기가 고르기를 닫았으므로(#238) 다시 연다.
        openPicker()
        tap(benchRow)
        waitFor(addOne)
        tap(addOne)
        waitFor(addExercise)
        settle()
        assertEquals(listOf(BENCH), exerciseIds(records().single()))
    }

    /** 상태만 바꿀 수 있는 세트 타이머. */
    private class FakeSetTimer : SetTimer {
        override val state = MutableStateFlow<SetTimerState?>(null)
        override val finished: Flow<SetTimerFinished> = emptyFlow()

        override fun now(): Long = 0

        override fun start(workoutId: Long, setId: Long, seconds: Int, alertSeconds: Int) = Unit

        override fun stop(): SetTimerState? = null

        override fun stopForSet(setId: Long) = Unit

        override fun cancel() = Unit
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
