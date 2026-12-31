package io.github.zzunsik.nextset.ui.navigation

import android.app.DatePickerDialog
import android.content.DialogInterface
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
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
import io.github.zzunsik.nextset.data.repository.finishedWorkout
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.RoutineDetail
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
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
import org.robolectric.shadows.ShadowDialog

/**
 * 나가기가 저장이나 버리기를 기다리는 사이 회전이나 테마 전환으로 액티비티가 다시 만들어져도, 새로 그려진 화면이 닫힌다(#246).
 * 넣은 내용은 어떤 순서로도 지워지지 않는다.
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 기다리는 때는 저장소의 문([routines], [workouts])으로 만든다. 이름은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class LeaveAcrossRecreationTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db

    private var rename = CompletableDeferred(Unit)
    private var discard = CompletableDeferred(Unit)
    private var delete = CompletableDeferred(Unit)
    private var note = CompletableDeferred(Unit)

    /** 문을 닫아 두면 그 일이 문이 열릴 때까지 끝나지 않는 저장소. 처음에는 모두 열려 있다. */
    private val routines by lazy {
        object : RoutineRepository by db.routines {
            override suspend fun renameRoutine(id: Long, name: String) {
                rename.await()
                db.routines.renameRoutine(id, name)
            }

            override suspend fun discardIfBlank(id: Long, placeholderName: String): Boolean {
                discard.await()
                return db.routines.discardIfBlank(id, placeholderName)
            }

            override suspend fun deleteRoutine(id: Long) {
                delete.await()
                db.routines.deleteRoutine(id)
            }

            override suspend fun removeRoutineExercise(routineExerciseId: Long) {
                delete.await()
                db.routines.removeRoutineExercise(routineExerciseId)
            }
        }
    }

    private val workouts by lazy {
        object : WorkoutRepository by db.workouts {
            override suspend fun discardWorkoutIfUntouched(workoutId: Long): Boolean {
                discard.await()
                return db.workouts.discardWorkoutIfUntouched(workoutId)
            }

            override suspend fun deleteRecordIfBlank(workoutId: Long): Boolean {
                discard.await()
                return db.workouts.deleteRecordIfBlank(workoutId)
            }

            override suspend fun discardWorkout(workoutId: Long) {
                delete.await()
                db.workouts.discardWorkout(workoutId)
            }

            override suspend fun updateWorkoutNote(workoutId: Long, note: String?) {
                this@LeaveAcrossRecreationTest.note.await()
                db.workouts.updateWorkoutNote(workoutId, note)
            }
        }
    }

    private val home = hasTestTag(HOME_LIST_TAG)
    private val newRoutine = SemanticsMatcher("새 루틴 버튼") { node ->
        node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } == listOf("새 루틴")
    } and hasClickAction()
    private val textField = hasSetTextAction()
    private val routineAdd by lazy { button(R.string.routine_add_exercise) }
    private val workoutAdd by lazy { button(R.string.workout_add_exercise) }
    private val finishWorkout by lazy { hasText(string(R.string.workout_finish)) }
    private val addPast by lazy { button(R.string.history_add_past) }
    private val benchRow = hasText("테스트 벤치") and isToggleable()
    private val addOne = hasText("1개 추가") and hasClickAction()

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button(id: Int) = hasText(string(id)) and hasClickAction()

    private fun tab(id: Int) = hasText(string(id)) and isSelectable()

    private fun show() = compose.runOnUiThread { compose.activity.setContent { App() } }

    @Composable
    private fun App() {
        NextSetTheme {
            NextSetNavDisplay(
                settingsRepository = db.settings,
                licenseRepository = FakeLicenseRepository(),
                exerciseRepository = db.exercises,
                workoutRepository = workouts,
                routineRepository = routines,
                backupRepository = FakeBackupRepository(),
            )
        }
    }

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(matcher.description, TIMEOUT) { count(matcher) > 0 }

    private fun tap(matcher: SemanticsMatcher) {
        val action = compose.onNode(matcher).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread { action() }
    }

    private fun type(text: String) {
        val set = compose.onNode(textField).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        compose.runOnUiThread { set(AnnotatedString(text)) }
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** 데이터베이스를 쓰고 화면 상태가 따라올 시간을 준다. */
    private fun settle() = repeat(15) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    /** 회전이나 테마 전환. 화면 상태(ViewModel)는 남고 뒤로 가기 스택은 저장된 것에서 복원된다. */
    private fun recreate() {
        compose.activityRule.scenario.recreate()
        show()
        settle()
    }

    /** 프로세스가 죽었다 살아난 것. 화면 상태도 사라지고, 기다리던 일도 끊긴다. */
    private fun restoreProcess() {
        compose.runOnUiThread { compose.activity.viewModelStore.clear() }
        recreate()
    }

    private fun names() = runBlocking { db.routines.observeRoutines().first() }.map { it.name }

    private fun lastRoutine(): RoutineDetail =
        runBlocking { db.routines.observeRoutine(db.routines.observeRoutines().first().last().id).first()!! }

    private fun exercisesOfLastRoutine() = lastRoutine().exercises.map { it.exercise.id }

    private fun inProgress(): Workout? = runBlocking { db.workouts.observeInProgressWorkout().first() }

    private fun records(): List<Workout> = runBlocking { db.workouts.observeFinishedWorkouts().first() }

    // --- 루틴 편집

    private fun openRoutineTab() {
        runBlocking { db.routines.addRoutineExercise(db.routines.addRoutine("가슴"), BENCH, 2) }
        show()
        waitFor(newRoutine)
        tap(tab(R.string.nav_routines))
        compose.waitUntil(TIMEOUT) { count(home) == 0 }
        waitFor(newRoutine)
    }

    private fun openNewRoutine() {
        openRoutineTab()
        tap(newRoutine)
        waitFor(textField)
        compose.waitUntil(TIMEOUT) { count(newRoutine) == 0 }
        settle()
        assertEquals(listOf("가슴", "새 루틴"), names())
    }

    private fun openExistingRoutine() {
        openRoutineTab()
        tap(hasText("가슴") and hasClickAction())
        waitFor(textField)
        compose.waitUntil(TIMEOUT) { count(newRoutine) == 0 }
        settle()
    }

    private fun pickBench(add: SemanticsMatcher) {
        tap(add)
        waitFor(benchRow)
        settle()
        tap(benchRow)
        waitFor(addOne)
        tap(addOne)
        waitFor(add)
        settle()
    }

    private fun assertOnRoutineTab() =
        assertEquals("루틴 탭만 남았다", listOf(1, 0), listOf(count(tab(R.string.nav_routines)), count(textField)))

    @Test
    fun blankNewRoutineClosesAfterRotation() {
        openNewRoutine()
        discard = CompletableDeferred()
        back()
        settle()
        recreate()
        discard.complete(Unit)
        settle()
        assertEquals("루틴을 버렸다", listOf("가슴"), names())
        assertOnRoutineTab()
    }

    @Test
    fun newRoutineWithOnlyAnExerciseClosesAfterRotation() {
        openNewRoutine()
        pickBench(routineAdd)
        discard = CompletableDeferred()
        back()
        settle()
        recreate()
        discard.complete(Unit)
        settle()
        assertOnRoutineTab()
        assertEquals(listOf("가슴", "새 루틴"), names())
        assertEquals(listOf(BENCH), exercisesOfLastRoutine())
    }

    @Test
    fun namedRoutineClosesAfterRotation() {
        openNewRoutine()
        rename = CompletableDeferred()
        type("전신")
        back()
        settle()
        recreate()
        rename.complete(Unit)
        settle()
        assertOnRoutineTab()
        assertEquals(listOf("가슴", "전신"), names())
    }

    @Test
    fun existingRoutineClosesAfterRotation() {
        openExistingRoutine()
        rename = CompletableDeferred()
        type("가슴 2")
        back()
        settle()
        recreate()
        rename.complete(Unit)
        settle()
        assertOnRoutineTab()
        assertEquals(listOf("가슴 2"), names())
        assertEquals(listOf(BENCH), exercisesOfLastRoutine())
    }

    /** 두 번 뒤로 가고 두 번 다시 만들어져도 편집 하나만 닫힌다(#103). */
    @Test
    fun twoBacksAcrossRotationsCloseOnlyTheEditor() {
        openNewRoutine()
        discard = CompletableDeferred()
        back()
        recreate()
        back()
        recreate()
        discard.complete(Unit)
        settle()
        assertOnRoutineTab()
        assertEquals(listOf("가슴"), names())
        back()
        waitFor(home)
    }

    /** 두 번째 나가기에는 버릴 루틴이 이미 없다. 그래도 닫히는 동안 본문이 먼저 비지 않는다(#244). */
    @Test
    fun editorKeepsItsBodyWhileItClosesAfterTwoBacks() {
        openNewRoutine()
        discard = CompletableDeferred()
        back()
        back()
        settle()
        compose.mainClock.autoAdvance = false
        discard.complete(Unit)
        settle()
        compose.mainClock.advanceTimeBy(100)
        settle()
        compose.mainClock.advanceTimeByFrame()
        assertEquals("앞 화면과 함께 그려진 편집의 본문", listOf(1, 1, 1), listOf(count(newRoutine), count(textField), count(routineAdd)))
        compose.mainClock.autoAdvance = true
        settle()
        assertOnRoutineTab()
        assertEquals(listOf("가슴"), names())
    }

    /** 닫힌 뒤 다시 연 편집은 저절로 닫히지 않고 적은 것이 저장된다. */
    @Test
    fun editorOpenedAfterTheDelayedCloseStaysOpen() {
        openNewRoutine()
        discard = CompletableDeferred()
        back()
        recreate()
        discard.complete(Unit)
        settle()
        tap(newRoutine)
        waitFor(textField)
        settle()
        type("전신")
        settle()
        assertEquals("편집이 열려 있다", 1, count(textField))
        assertEquals(listOf("가슴", "전신"), names())
    }

    /** 다시 만들어진 화면에서 종목 고르기를 열었으면 나가지 않은 것이다. 고르기를 닫지 않고, 고른 종목과 이름이 저장된다(#244). */
    @Test
    fun pickerOpenedAfterRotationIsNotClosed() {
        openNewRoutine()
        rename = CompletableDeferred()
        type("전")
        type("")
        back()
        settle()
        recreate()
        tap(routineAdd)
        waitFor(benchRow)
        rename.complete(Unit)
        settle()
        assertEquals("종목 고르기가 그대로 있다", 1, count(benchRow))
        tap(benchRow)
        waitFor(addOne)
        tap(addOne)
        waitFor(textField)
        settle()
        type("전신")
        settle()
        assertEquals("편집이 열려 있다", 1, count(textField))
        assertEquals(listOf("가슴", "전신"), names())
        assertEquals(listOf(BENCH), exercisesOfLastRoutine())
    }

    /** 저장소가 버리기를 거부해도 눌리지 않는 편집이 남지 않는다. 종목을 더하고 이름을 적을 수 있다. */
    @Test
    fun editorWorksAgainWhenTheDiscardIsRefused() {
        openNewRoutine()
        discard = CompletableDeferred()
        back()
        settle()
        recreate()
        discard.completeExceptionally(IllegalArgumentException("지어낸 거부"))
        settle()
        discard = CompletableDeferred(Unit)
        assertEquals("편집이 남았다", 1, count(textField))
        pickBench(routineAdd)
        type("전신")
        settle()
        assertEquals(listOf("가슴", "전신"), names())
        assertEquals(listOf(BENCH), exercisesOfLastRoutine())
    }

    @Test
    fun deletedRoutineClosesAfterRotation() {
        openExistingRoutine()
        delete = CompletableDeferred()
        tap(button(R.string.routine_delete))
        waitFor(button(R.string.action_delete))
        tap(button(R.string.action_delete))
        settle()
        recreate()
        delete.complete(Unit)
        settle()
        assertEquals(emptyList<String>(), names())
        assertEquals("루틴 탭으로 돌아왔다", 1, count(tab(R.string.nav_routines)))
    }

    // --- 이미 없는 루틴의 편집(#244)

    /** 닫히는 동안에도 이름 칸과 "종목 추가"를 되살리지 않는다. */
    @Test
    fun editorOfAMissingRoutineHasNoBodyWhileItCloses() {
        openNewRoutine()
        compose.runOnUiThread { compose.activity.viewModelStore.clear() }
        runBlocking { db.routines.deleteRoutine(db.routines.observeRoutines().first().last().id) }
        recreate()
        assertEquals("본문이 없다", listOf(0, 0), listOf(count(textField), count(routineAdd)))
        discard = CompletableDeferred()
        back()
        settle()
        // 기다리는 사이 화면 상태를 다시 계산하게 한다.
        runBlocking { db.settings.setDefaultRestSeconds(90) }
        settle()
        assertEquals("버리기를 기다리는 동안 본문이 없다", listOf(0, 0), listOf(count(textField), count(routineAdd)))
        compose.mainClock.autoAdvance = false
        discard.complete(Unit)
        repeat(TRANSITION_FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(2)
            assertEquals("닫히는 전환 동안 본문이 없다", listOf(0, 0), listOf(count(textField), count(routineAdd)))
        }
        compose.mainClock.autoAdvance = true
        settle()
        assertOnRoutineTab()
    }

    // --- 종목 설정

    /** "루틴에서 빼기"를 기다리는 사이 다시 만들어져도 종목 설정이 닫히고, 편집이 "되돌리기"를 보인다. */
    @Test
    fun removedExerciseCanBeUndoneAfterRotation() {
        openExistingRoutine()
        tap(hasText("테스트 벤치") and hasClickAction())
        waitFor(button(R.string.routine_exercise_remove))
        settle()
        delete = CompletableDeferred()
        tap(button(R.string.routine_exercise_remove))
        settle()
        recreate()
        delete.complete(Unit)
        waitFor(button(R.string.action_undo))
        assertEquals(emptyList<String>(), exercisesOfLastRoutine())
        tap(button(R.string.action_undo))
        settle()
        assertEquals(listOf(BENCH), exercisesOfLastRoutine())
    }

    // --- 운동 중

    private fun openEmptyWorkout() {
        show()
        waitFor(home)
        tap(button(R.string.home_start_empty))
        waitFor(finishWorkout)
        compose.waitUntil(TIMEOUT) { count(home) == 0 }
        settle()
    }

    private fun assertOnHome() = assertEquals("홈만 남았다", listOf(1, 0), listOf(count(home), count(workoutAdd)))

    @Test
    fun untouchedWorkoutClosesAfterRotation() {
        openEmptyWorkout()
        discard = CompletableDeferred()
        back()
        settle()
        recreate()
        discard.complete(Unit)
        settle()
        assertEquals("운동을 버렸다", null, inProgress())
        assertOnHome()
    }

    @Test
    fun touchedWorkoutClosesAfterRotation() {
        openEmptyWorkout()
        pickBench(workoutAdd)
        discard = CompletableDeferred()
        back()
        settle()
        recreate()
        discard.complete(Unit)
        settle()
        assertOnHome()
        assertEquals(listOf(BENCH), inProgress()?.exercises?.map { it.exercise.id })
    }

    /** 버리는 중에 누른 "종목 추가"는 곧 없어질 운동의 종목 고르기를 열지 않는다. */
    @Test
    fun pickerDoesNotOpenOverAWorkoutBeingDiscarded() {
        openEmptyWorkout()
        discard = CompletableDeferred()
        back()
        settle()
        recreate()
        tap(workoutAdd)
        settle()
        discard.complete(Unit)
        settle()
        assertEquals(null, inProgress())
        assertOnHome()
    }

    @Test
    fun workoutWorksAgainWhenTheDiscardIsRefused() {
        openEmptyWorkout()
        discard = CompletableDeferred()
        back()
        settle()
        recreate()
        discard.completeExceptionally(IllegalArgumentException("지어낸 거부"))
        settle()
        discard = CompletableDeferred(Unit)
        pickBench(workoutAdd)
        assertEquals(listOf(BENCH), inProgress()?.exercises?.map { it.exercise.id })
        tap(finishWorkout and hasClickAction())
        waitFor(hasText(string(R.string.finish_no_completed)))
    }

    /** 끝내기와 버리기의 이동은 이벤트로 온다. 다시 만들어진 화면도 받는다. */
    @Test
    fun confirmedDiscardClosesAfterRotation() {
        openEmptyWorkout()
        pickBench(workoutAdd)
        tap(finishWorkout and hasClickAction())
        waitFor(button(R.string.finish_discard))
        delete = CompletableDeferred()
        tap(button(R.string.finish_discard))
        settle()
        recreate()
        delete.complete(Unit)
        settle()
        assertEquals(null, inProgress())
        assertOnHome()
    }

    // --- 새 기록

    private fun openBlankRecord() {
        runBlocking { db.finishedWorkout(at(0), mapOf(PULL_UP to listOf(wr(0, 10)))) }
        show()
        waitFor(home)
        tap(tab(R.string.nav_history))
        waitFor(addPast)
        compose.waitUntil(TIMEOUT) { count(home) == 0 }
        tap(addPast)
        settle()
        val dialog = ShadowDialog.getLatestDialog() as DatePickerDialog
        compose.runOnUiThread { dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick() }
        waitFor(button(R.string.history_add_past_blank))
        tap(button(R.string.history_add_past_blank))
        waitFor(workoutAdd)
        compose.waitUntil(TIMEOUT) { count(addPast) == 0 }
        settle()
        assertEquals("빈 기록을 만들었다", 2, records().size)
    }

    private fun assertOnHistory() =
        assertEquals("기록 목록만 남았다", listOf(1, 0), listOf(count(addPast), count(workoutAdd)))

    @Test
    fun blankRecordClosesAfterRotation() {
        openBlankRecord()
        discard = CompletableDeferred()
        back()
        settle()
        recreate()
        discard.complete(Unit)
        settle()
        assertEquals("빈 기록을 지웠다", 1, records().size)
        assertOnHistory()
    }

    /** 지우는 중에 누른 "종목 추가"는 곧 없어질 기록의 종목 고르기를 열지 않는다. */
    @Test
    fun pickerDoesNotOpenOverARecordBeingDeleted() {
        openBlankRecord()
        discard = CompletableDeferred()
        back()
        settle()
        recreate()
        tap(workoutAdd)
        settle()
        assertEquals("종목 고르기가 열리지 않았다", 0, count(benchRow))
        discard.complete(Unit)
        settle()
        assertEquals(1, records().size)
        assertOnHistory()
    }

    @Test
    fun recordWithANoteClosesAfterRotation() {
        openBlankRecord()
        tap(button(R.string.report_note_add))
        waitFor(textField)
        settle()
        note = CompletableDeferred()
        type("지어낸 메모")
        back()
        settle()
        recreate()
        note.complete(Unit)
        settle()
        assertOnHistory()
        assertEquals(listOf("지어낸 메모"), records().mapNotNull { it.note })
    }

    // --- 프로세스 복원

    /** 버리기 전에 프로세스가 죽으면 빈 편집이 돌아온다. 적은 것이 저장되고, 뒤로 가면 닫힌다. */
    @Test
    fun blankRoutineRestoredWithTheProcessCanBeEdited() {
        openNewRoutine()
        discard = CompletableDeferred()
        back()
        settle()
        restoreProcess()
        discard = CompletableDeferred(Unit)
        waitFor(textField)
        type("전신")
        settle()
        assertEquals(listOf("가슴", "전신"), names())
        back()
        settle()
        assertOnRoutineTab()
        assertEquals(listOf("가슴", "전신"), names())
    }

    @Test
    fun routineWithOnlyAnExerciseSurvivesTheProcess() {
        openNewRoutine()
        pickBench(routineAdd)
        discard = CompletableDeferred()
        back()
        settle()
        restoreProcess()
        discard.complete(Unit)
        back()
        settle()
        assertOnRoutineTab()
        assertEquals(listOf("가슴", "새 루틴"), names())
        assertEquals(listOf(BENCH), exercisesOfLastRoutine())
    }

    @Test
    fun workoutsSurviveTheProcessOnlyWhenTouched() {
        openEmptyWorkout()
        pickBench(workoutAdd)
        discard = CompletableDeferred()
        back()
        settle()
        restoreProcess()
        discard.complete(Unit)
        back()
        settle()
        assertOnHome()
        assertEquals(listOf(BENCH), inProgress()?.exercises?.map { it.exercise.id })
    }

    @Test
    fun untouchedWorkoutRestoredWithTheProcessIsDiscardedOnBack() {
        openEmptyWorkout()
        discard = CompletableDeferred()
        back()
        settle()
        restoreProcess()
        discard.complete(Unit)
        back()
        settle()
        assertOnHome()
        assertEquals(null, inProgress())
    }

    @Test
    fun recordWithAnExerciseSurvivesTheProcess() {
        openBlankRecord()
        pickBench(workoutAdd)
        discard = CompletableDeferred()
        back()
        settle()
        restoreProcess()
        discard.complete(Unit)
        back()
        settle()
        assertOnHistory()
        assertEquals(1, records().count { record -> record.exercises.any { it.exercise.id == BENCH } })
    }

    private companion object {
        const val TIMEOUT = 5_000L
        const val TRANSITION_FRAMES = 60
    }
}
