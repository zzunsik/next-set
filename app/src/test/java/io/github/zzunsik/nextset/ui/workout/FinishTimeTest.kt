package io.github.zzunsik.nextset.ui.workout

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.zzunsik.nextset.data.repository.TestDb
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.SQUAT
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.RoutineDetail
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutEffects
import io.github.zzunsik.nextset.domain.rest.ForgottenWorkoutReminder
import io.github.zzunsik.nextset.domain.rest.WorkoutFinisher
import io.github.zzunsik.nextset.domain.rest.WorkoutPause
import io.github.zzunsik.nextset.domain.rule.RoutineUpdatePlan
import io.github.zzunsik.nextset.domain.rule.stats
import io.github.zzunsik.nextset.rest.ForgottenWorkoutStore
import io.github.zzunsik.nextset.ui.ViewModelJobs
import io.github.zzunsik.nextset.ui.component.NumberFieldKind
import io.github.zzunsik.nextset.ui.component.NumberPadKey
import io.github.zzunsik.nextset.ui.exercise.MainDispatcherRule
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * 끝내기를 잊은 운동의 운동 시간 고르기(LOG-23, #255). 0분에 시작해 50분에 마지막 세트를 완료하고 180분에 돌아온다.
 * 메모리 데이터베이스와 진짜 저장소로 돌린다. 종목과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class FinishTimeTest {
    @get:Rule
    val main = MainDispatcherRule()

    private lateinit var db: TestDb
    private val store = ViewModelStore()
    private val viewModelJobs = ViewModelJobs()
    private var now = at(180)

    @Before
    fun setUp() = runBlocking { db = TestDb().seed(); Unit }

    @After
    fun tearDown() {
        viewModelJobs.clearAndAwait(store)
        db.close()
    }

    private var created = 0

    private fun open(workoutId: Long, routines: RoutineRepository = db.routines): WorkoutViewModel {
        val reminder = ForgottenWorkoutReminder(db.workouts, ForgottenWorkoutStore(RuntimeEnvironment.getApplication()), NoEffects, clock = { now })
        val factory = viewModelFactory {
            initializer { WorkoutViewModel(db.workouts, routines, workoutId, clock = { now }, forgotten = reminder) }
        }
        val vm = viewModelJobs.track(ViewModelProvider.create(store, factory)["vm-${created++}", WorkoutViewModel::class])
        vm.await { it.exercises.isNotEmpty() }
        vm.onScreenShown()
        vm.onTick()
        return vm
    }

    private fun WorkoutViewModel.await(predicate: (WorkoutUiState) -> Boolean): WorkoutUiState = runBlocking {
        withContext(Dispatchers.Default) { withTimeoutOrNull(5_000) { uiState.first { !it.loading && predicate(it) } } }
            ?: throw AssertionError("기다린 상태가 되지 않았다. 떠 있는 대화상자: ${uiState.value.dialog}")
    }

    private fun WorkoutViewModel.awaitExit() = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { events.first { it is WorkoutEvent.Exit } } }
    }

    private val asking = WorkoutDialog.FinishTime(WorkoutPause(1, at(50)))

    /** 물음의 멈춤이 맞는지 보고 묻는 상태를 기다린다. */
    private fun WorkoutViewModel.awaitAsking(id: Long) = await { it.dialog == asking.copy(pause = WorkoutPause(id, at(50))) }

    private fun workout(incomplete: Int = 0, changed: Boolean = false): Long = runBlocking {
        val routineId = db.routines.addRoutine("가슴 루틴").also { db.routines.addRoutineExercise(it, BENCH, 1 + incomplete) }
        val id = db.workouts.startFromRoutine(routineId, at(0))
        db.workouts.startClock(id, at(0))
        if (changed) db.workouts.addExercise(id, SQUAT, setCount = 1)
        val sets = stored(id).exercises.flatMap { it.sets }
        sets.forEach { db.workouts.updateSet(it.id, wr(60_000, 10)) }
        sets.dropLast(incomplete).forEach { db.workouts.completeSet(it.id, at(50)) }
        id
    }

    private fun stored(id: Long) = runBlocking { db.workouts.observeWorkout(id).first()!! }

    @Test
    fun comingBackAsksForTheTimeAndTheLastSetGivesFiftyMinutes() {
        val id = workout()
        val vm = open(id)
        vm.awaitAsking(id)
        assertTrue("묻기만 하고 끝내지 않는다", stored(id).isInProgress)

        vm.onFinishTimeChosen(at(50))
        vm.awaitExit()

        assertEquals(at(50), stored(id).finishedAt)
        assertEquals(50, stored(id).stats().minutes)
    }

    @Test
    fun untilNowGivesThreeHours() {
        val id = workout()
        val vm = open(id)
        vm.awaitAsking(id)

        vm.onFinishTimeChosen(at(180))
        vm.awaitExit()

        assertEquals(180, stored(id).stats().minutes)
    }

    @Test
    fun finishingFiveMinutesAfterTheLastSetDoesNotAsk() {
        now = at(55)
        val id = workout()
        val vm = open(id)
        assertNull(vm.uiState.value.dialog)

        vm.onFinishRequest()
        vm.awaitExit()

        assertEquals(at(55), stored(id).finishedAt)
    }

    @Test
    fun theChosenTimeStaysTheSameWhileTheOtherQuestionsAreAnswered() {
        val id = workout(incomplete = 1, changed = true)
        val vm = open(id)
        vm.awaitAsking(id)

        vm.onFinishTimeChosen(at(180))
        vm.await { it.dialog == WorkoutDialog.IncompleteSets(1) }
        now = at(200)
        vm.onTick()
        vm.onIncompleteConfirm()
        vm.await { it.dialog == WorkoutDialog.RoutineChange }
        now = at(240)
        vm.onRoutineChangeAnswer(false)
        vm.awaitExit()

        assertEquals(at(180), stored(id).finishedAt)
    }

    @Test
    fun cancelingALaterQuestionKeepsTheWorkoutAndDropsTheChosenTime() {
        val id = workout(incomplete = 1)
        val vm = open(id)
        vm.awaitAsking(id)
        vm.onFinishTimeChosen(at(50))
        vm.await { it.dialog is WorkoutDialog.IncompleteSets }

        vm.dismissDialog()

        vm.await { it.dialog == null }
        assertTrue(stored(id).isInProgress)
        assertEquals(1, stored(id).exercises.flatMap { it.sets }.count { it.isCompleted })
        // 다시 끝내면 시간도 다시 묻는다.
        now = at(190)
        vm.onFinishRequest()
        vm.awaitAsking(id)
        vm.onFinishTimeChosen(at(190))
        vm.await { it.dialog is WorkoutDialog.IncompleteSets }
        vm.onIncompleteConfirm()
        vm.awaitExit()
        assertEquals(at(190), stored(id).finishedAt)
    }

    @Test
    fun closingTheQuestionOnlyClosesItUntilTheScreenIsOpenedAgain() {
        val id = workout()
        val vm = open(id)
        vm.awaitAsking(id)

        vm.dismissDialog()
        vm.onTick()
        vm.await { it.dialog == null }
        assertTrue(stored(id).isInProgress)

        vm.onScreenHidden()
        vm.onScreenShown()
        vm.onTick()
        vm.awaitAsking(id)
    }

    @Test
    fun keepGoingIsNotAskedAgainEvenInANewScreen() {
        val id = workout()
        open(id).apply { awaitAsking(id) }.onKeepGoing()

        val vm = open(id)
        assertNull(vm.await { true }.dialog)
        vm.onFinishRequest()
        vm.awaitExit()
        assertEquals("누른 시각으로 끝난다", now, stored(id).finishedAt)
    }

    @Test
    fun completingASetFromTheNotificationWithdrawsTheQuestion() {
        val id = workout(incomplete = 1)
        val vm = open(id)
        vm.awaitAsking(id)

        runBlocking { db.workouts.completeSet(stored(id).exercises.flatMap { it.sets }.last().id, now) }

        vm.await { it.dialog == null }
    }

    // ---- 20분 전에 띄운 끝내기 물음이 남아 있을 때 ----

    /** 55분에 [question]을 띄워 두고 앱을 나갔다가 180분에 돌아올 준비를 한다. */
    private fun leaveWithQuestion(id: Long, question: WorkoutDialog): WorkoutViewModel {
        now = at(55)
        val vm = open(id)
        vm.onFinishRequest()
        vm.await { it.dialog == question }
        vm.onScreenHidden()
        now = at(180)
        return vm
    }

    @Test
    fun anOldIncompleteSetsQuestionGivesWayToTheTime() {
        val id = workout(incomplete = 1)
        val vm = leaveWithQuestion(id, WorkoutDialog.IncompleteSets(1))

        vm.onScreenShown()
        vm.onTick()
        vm.awaitAsking(id)

        vm.onFinishTimeChosen(at(50))
        vm.await { it.dialog == WorkoutDialog.IncompleteSets(1) }
        vm.onIncompleteConfirm()
        vm.awaitExit()
        assertEquals(at(50), stored(id).finishedAt)
    }

    @Test
    fun anOldRoutineQuestionGivesWayToTheTime() {
        val id = workout(changed = true)
        val vm = leaveWithQuestion(id, WorkoutDialog.RoutineChange)

        vm.onScreenShown()
        vm.onTick()

        vm.awaitAsking(id)
        assertTrue(stored(id).isInProgress)
    }

    /** 화면이 바뀌기 전에 눌러도 답을 받는 쪽이 다시 본다. */
    private fun answeringLateAsksForTheTime(id: Long, question: WorkoutDialog, answer: WorkoutViewModel.() -> Unit) {
        val vm = leaveWithQuestion(id, question)

        vm.answer()

        vm.await { it.dialog != question && it.dialog != null }
        assertEquals(asking.copy(pause = WorkoutPause(id, at(50))), vm.uiState.value.dialog)
        assertTrue("시간을 고르기 전에는 끝나지 않는다", stored(id).isInProgress)
    }

    @Test
    fun answeringAnOldIncompleteSetsQuestionAsksForTheTime() =
        answeringLateAsksForTheTime(workout(incomplete = 1, changed = true), WorkoutDialog.IncompleteSets(1)) { onIncompleteConfirm() }

    @Test
    fun answeringAnOldRoutineQuestionAsksForTheTime() =
        answeringLateAsksForTheTime(workout(changed = true), WorkoutDialog.RoutineChange) { onRoutineChangeAnswer(false) }

    private class UnwritableRoutines(private val real: RoutineRepository) : RoutineRepository by real {
        override suspend fun applyRoutineUpdate(plan: RoutineUpdatePlan) = error("지어낸 실패")
    }

    /** 반영이 실패한 뒤의 "다시 시도"([apply])와 "이번만 끝내기". */
    private fun afterAFailedUpdateTheTimeIsStillAsked(apply: Boolean) {
        now = at(55)
        val id = workout(changed = true)
        val vm = open(id, UnwritableRoutines(db.routines))
        vm.onFinishRequest()
        vm.await { it.dialog == WorkoutDialog.RoutineChange }
        vm.onRoutineChangeAnswer(true)
        vm.await { it.dialog == WorkoutDialog.RoutineUpdateFailed }
        now = at(180)

        vm.onRoutineChangeAnswer(apply)

        vm.awaitAsking(id)
        assertTrue(stored(id).isInProgress)
    }

    @Test
    fun retryingAfterAFailedUpdateAsksForTheTime() = afterAFailedUpdateTheTimeIsStillAsked(apply = true)

    @Test
    fun finishingWithoutTheRoutineAfterAFailedUpdateAsksForTheTime() = afterAFailedUpdateTheTimeIsStillAsked(apply = false)

    @Test
    fun aFailedUpdateKeepsTheChosenTime() {
        val id = workout(changed = true)
        val vm = open(id, UnwritableRoutines(db.routines))
        vm.awaitAsking(id)
        vm.onFinishTimeChosen(at(50))
        vm.await { it.dialog == WorkoutDialog.RoutineChange }
        vm.onRoutineChangeAnswer(true)
        vm.await { it.dialog == WorkoutDialog.RoutineUpdateFailed }

        vm.onTick()
        vm.onRoutineChangeAnswer(false)
        vm.awaitExit()

        assertEquals(at(50), stored(id).finishedAt)
    }

    @Test
    fun theFinishIntentKeepsTheChosenTimeAndReplacesAnOldQuestion() {
        val id = workout(incomplete = 1)
        val vm = leaveWithQuestion(id, WorkoutDialog.IncompleteSets(1))
        vm.requestFinishWhenLoaded()
        vm.awaitAsking(id)
        vm.onFinishTimeChosen(at(50))
        vm.await { it.dialog == WorkoutDialog.IncompleteSets(1) }

        vm.requestFinishWhenLoaded()

        assertEquals(WorkoutDialog.IncompleteSets(1), vm.uiState.value.dialog)
        vm.onIncompleteConfirm()
        vm.awaitExit()
        assertEquals(at(50), stored(id).finishedAt)
    }

    /** 루틴을 읽는 동안 붙잡는다. 답을 받고 끝나기 전의 사이다. */
    private class HeldRoutines(private val real: RoutineRepository) : RoutineRepository by real {
        val reading = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        override fun observeRoutine(id: Long): Flow<RoutineDetail?> = flow {
            reading.complete(Unit)
            gate.await()
            emitAll(real.observeRoutine(id))
        }
    }

    private fun <T> CompletableDeferred<T>.awaitSoon(): T = runBlocking { withContext(Dispatchers.Default) { withTimeout(5_000) { await() } } }

    @Test
    fun theTimeIsNotAskedWhileFinishing() {
        now = at(69)
        val id = workout()
        val held = HeldRoutines(db.routines)
        val vm = open(id, held)
        vm.onFinishRequest()
        held.reading.awaitSoon()

        now = at(75)
        vm.onTick()
        vm.onFinishRequest()

        assertNull(vm.uiState.value.dialog)
        held.gate.complete(Unit)
        vm.awaitExit()
        assertNull(vm.uiState.value.dialog)
    }

    @Test
    fun theTimeIsAskedAgainAfterFinishingFails() {
        now = at(55)
        val id = workout()
        val held = HeldRoutines(db.routines)
        val vm = open(id, held)
        vm.onFinishRequest()
        held.reading.awaitSoon()
        held.gate.completeExceptionally(IllegalArgumentException("지어낸 실패"))
        assertTrue(stored(id).isInProgress)

        // 화면은 1초마다 다시 본다. 실패가 화면 상태에 닿을 때까지 되풀이한다.
        now = at(180)
        val deadline = System.currentTimeMillis() + 5_000
        while (vm.uiState.value.dialog == null && System.currentTimeMillis() < deadline) {
            vm.onTick()
            Thread.sleep(10)
        }

        vm.awaitAsking(id)
    }

    // ---- 끝내기와 관계없는 대화상자와 입력 ----

    @Test
    fun aNoteIsClosedBeforeTheTimeIsAsked() {
        now = at(55)
        val id = workout()
        val vm = open(id)
        vm.onWorkoutNoteRequest()
        vm.onWorkoutNoteChange("어깨 조심")
        now = at(180)
        vm.onTick()
        assertEquals(WorkoutDialog.WorkoutNote("어깨 조심"), vm.uiState.value.dialog)

        vm.dismissDialog()
        vm.onTick()

        vm.awaitAsking(id)
        assertEquals("어깨 조심", stored(id).note)
    }

    @Test
    fun theNumberPadIsClosedBeforeTheTimeIsAsked() {
        now = at(55)
        val id = workout(incomplete = 1)
        val vm = open(id)
        val setId = stored(id).exercises.flatMap { it.sets }.last().id
        vm.onFieldClick(setId, NumberFieldKind.REPS)
        vm.onNumberPadKey(NumberPadKey.Digit(7))
        now = at(180)
        vm.onTick()
        assertNull(vm.uiState.value.dialog)
        assertEquals(setId, vm.uiState.value.numberPad?.focused?.id?.setId)

        vm.onNumberPadKey(NumberPadKey.Close)
        vm.onTick()

        vm.awaitAsking(id)
        assertEquals(7, stored(id).exercises.flatMap { it.sets }.last().value.reps)
    }

    // ---- 끝내기와 관계없는 입력을 연 채 나갔다가 들어올 때 ----

    /** 55분에 화면을 열어 [open]으로 무언가를 열어 두고 나갔다가 180분에 돌아온다. */
    private fun comeBackWith(id: Long, open: WorkoutViewModel.() -> Unit): WorkoutViewModel {
        now = at(55)
        val vm = open(id)
        vm.open()
        vm.onTick()
        vm.onScreenHidden()
        now = at(180)
        vm.onScreenShown()
        return vm
    }

    private fun lastSet(id: Long) = stored(id).exercises.flatMap { it.sets }.last()

    /** 쓰기는 뒤에서 차례로 한다. 저장된 운동이 [predicate]가 될 때까지 기다린다. */
    private fun awaitStored(id: Long, predicate: (Workout) -> Boolean) = runBlocking {
        withContext(Dispatchers.Default) { withTimeout(5_000) { db.workouts.observeWorkout(id).first { it != null && predicate(it) } } }
    }

    @Test
    fun comingBackWithTheNumberPadOpenAsksRightAwayAndKeepsTheTypedNumber() {
        val id = workout(incomplete = 1)
        val setId = lastSet(id).id
        val vm = comeBackWith(id) {
            onFieldClick(setId, NumberFieldKind.REPS)
            onNumberPadKey(NumberPadKey.Digit(1))
            onNumberPadKey(NumberPadKey.Digit(7))
        }

        assertNull("숫자판을 닫는다", vm.awaitAsking(id).numberPad)
        awaitStored(id) { it.exercises.last().sets.last().value == wr(60_000, 17) }
        assertNull("세트를 완료하지는 않는다", lastSet(id).completedAt)
    }

    @Test
    fun comingBackWithANoteOpenAsksRightAwayAndKeepsTheNotes() {
        val id = workout()
        val exerciseId = stored(id).exercises.single().id
        val vm = comeBackWith(id) {
            onExerciseNoteRequest(exerciseId)
            onExerciseNoteChange(exerciseId, "팔꿈치 모으기")
            dismissDialog()
            onWorkoutNoteRequest()
            onWorkoutNoteChange("어깨 조심")
        }

        vm.awaitAsking(id)
        awaitStored(id) { it.note == "어깨 조심" && it.exercises.single().note == "팔꿈치 모으기" }
    }

    @Test
    fun comingBackClosesAnyOtherDialogWithoutDoingWhatItAsks() {
        val id = workout()
        val exerciseId = stored(id).exercises.single().id
        val dialogs = listOf<WorkoutViewModel.() -> Unit>(
            { onRemoveExerciseRequest(exerciseId) },
            { onDiscardRequest() },
            { onReorderRequest() },
            { onRestTimeRequest(exerciseId) },
        )
        dialogs.forEach { request ->
            val vm = comeBackWith(id) {
                request()
                assertTrue("대화상자가 떠 있다", uiState.value.dialog != null)
            }
            vm.awaitAsking(id)
            assertEquals(listOf(exerciseId), stored(id).exercises.map { it.id })
            assertTrue(stored(id).isInProgress)
        }
    }

    @Test
    fun comingBackBeforeTwentyMinutesLeavesTheNoteUntilItIsClosed() {
        now = at(55)
        val id = workout()
        val vm = open(id)
        vm.onWorkoutNoteRequest()
        vm.onScreenHidden()
        now = at(60)
        vm.onScreenShown()
        // 들어올 때는 아직 20분이 아니었다. 보고 있는 중에 20분이 되면 닫힌 뒤에 묻는다.
        now = at(180)
        vm.onTick()
        assertEquals(WorkoutDialog.WorkoutNote(""), vm.uiState.value.dialog)

        vm.dismissDialog()
        vm.onTick()
        vm.awaitAsking(id)
    }

    @Test
    fun rotatingIsNotComingBack() {
        now = at(55)
        val id = workout()
        val vm = open(id)
        vm.onWorkoutNoteRequest()
        now = at(180)

        // 화면을 돌리면 가려졌다는 말 없이 보인다는 말만 다시 온다.
        vm.onScreenShown()
        vm.onTick()
        assertEquals(WorkoutDialog.WorkoutNote(""), vm.uiState.value.dialog)

        vm.dismissDialog()
        vm.onTick()
        vm.awaitAsking(id)
        vm.dismissDialog()
        vm.onScreenShown()
        vm.onTick()
        assertNull("닫은 물음은 다시 뜨지 않는다", vm.uiState.value.dialog)
    }

    @Test
    fun openingFromTheReminderAsksRightAwayEvenAfterTheQuestionWasClosed() {
        val id = workout()
        val vm = open(id)
        vm.awaitAsking(id)
        vm.dismissDialog()
        assertNull(vm.uiState.value.dialog)

        vm.onOpenedFromReminder()

        vm.awaitAsking(id)
    }

    @Test
    fun comingBackAfterKeepGoingLeavesTheNote() {
        val id = workout()
        val vm = open(id)
        vm.awaitAsking(id)
        vm.onKeepGoing()
        vm.onWorkoutNoteRequest()

        vm.onScreenHidden()
        vm.onScreenShown()
        vm.onTick()

        assertEquals(WorkoutDialog.WorkoutNote(""), vm.uiState.value.dialog)
    }

    @Test
    fun comingBackWhileAnsweringALaterQuestionKeepsTheChosenTime() {
        val id = workout(incomplete = 1)
        val vm = open(id)
        vm.awaitAsking(id)
        vm.onFinishTimeChosen(at(50))
        vm.await { it.dialog == WorkoutDialog.IncompleteSets(1) }

        vm.onScreenHidden()
        now = at(200)
        vm.onScreenShown()
        vm.onTick()

        assertEquals(WorkoutDialog.IncompleteSets(1), vm.uiState.value.dialog)
        vm.onIncompleteConfirm()
        vm.awaitExit()
        assertEquals(at(50), stored(id).finishedAt)
    }

    /** 운동을 읽는 동안 붙잡는다. */
    private class HeldWorkouts(private val real: WorkoutRepository) : WorkoutRepository by real {
        val gate = CompletableDeferred<Unit>()
        override fun observeWorkout(id: Long): Flow<Workout?> = flow {
            gate.await()
            emitAll(real.observeWorkout(id))
        }
    }

    @Test
    fun comingInBeforeTheWorkoutIsReadAsksOnceItIsRead() {
        val id = workout(incomplete = 1)
        val setId = lastSet(id).id
        val held = HeldWorkouts(db.workouts)
        val reminder = ForgottenWorkoutReminder(db.workouts, ForgottenWorkoutStore(RuntimeEnvironment.getApplication()), NoEffects, clock = { now })
        val factory = viewModelFactory {
            initializer { WorkoutViewModel(held, db.routines, id, clock = { now }, forgotten = reminder) }
        }
        val vm = viewModelJobs.track(ViewModelProvider.create(store, factory)["held", WorkoutViewModel::class])
        vm.onScreenShown()
        vm.onTick()
        assertNull(vm.uiState.value.dialog)

        // 읽자마자, 다음 1초가 되기 전에 숫자판을 열었다.
        held.gate.complete(Unit)
        vm.await { it.exercises.isNotEmpty() }
        vm.onFieldClick(setId, NumberFieldKind.REPS)
        vm.onTick()

        assertNull(vm.awaitAsking(id).numberPad)
    }

    @Test
    fun closingALaterQuestionLetsTheTimeBeAskedOnTheNextVisit() {
        val id = workout(incomplete = 1)
        val vm = open(id)
        vm.awaitAsking(id)
        vm.onFinishTimeChosen(at(50))
        vm.await { it.dialog is WorkoutDialog.IncompleteSets }
        vm.dismissDialog()

        vm.onScreenHidden()
        vm.onScreenShown()
        vm.onTick()

        vm.awaitAsking(id)
    }

    @Test
    fun theEndNeverComesBeforeTheStart() = runBlocking {
        val id = workout()
        val finisher = WorkoutFinisher(db.workouts, db.routines, clock = { now })
        finisher.finish(id, applyToRoutine = false, finishedAt = at(-10))
        assertEquals(at(50), stored(id).finishedAt)
    }

    private object NoEffects : ForgottenWorkoutEffects {
        override fun schedule(delay: Duration) = Unit
        override fun cancelAlarm() = Unit
        override fun postReminder(workoutId: Long) = Unit
        override fun cancelReminder() = Unit
    }
}
