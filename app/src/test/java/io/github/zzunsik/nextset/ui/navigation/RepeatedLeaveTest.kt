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
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.text.AnnotatedString
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.finishedWorkout
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.RoutineRepository
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.ui.history.EXERCISE_HISTORY_LIST_TAG
import io.github.zzunsik.nextset.ui.history.REPORT_LIST_TAG
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.ROUTINE_EDIT_LIST_TAG
import io.github.zzunsik.nextset.ui.routine.ROUTINE_LIST_TAG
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
 * 뒤로를 두 번 눌러 두 번째 나가기가 늦게 끝나도, 그 나가기를 부른 화면 말고 다른 화면을 닫지 않는다(#246).
 *
 * 같은 키의 화면은 ViewModel을 함께 쓴다. 같은 기록 상세가 스택에 두 번 있을 때와, 닫히는 전환이 끝나기 전에 같은 화면을 다시 열었을 때다.
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. 나가기가 끝나는 때는 저장소의 문으로 만든다. 이름과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class RepeatedLeaveTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db

    /** 운동과 기록의 나가기를 부른 차례대로 막는 문. 문이 없으면 기다리지 않는다. */
    private val leaves = ArrayDeque<CompletableDeferred<Unit>>()
    private var rename = CompletableDeferred(Unit)

    /** 누른 알림. */
    private val external = mutableStateOf<ExternalOpen?>(null)

    private val routines by lazy {
        object : RoutineRepository by db.routines {
            override suspend fun renameRoutine(id: Long, name: String) {
                rename.await()
                db.routines.renameRoutine(id, name)
            }
        }
    }

    private val workouts by lazy {
        object : WorkoutRepository by db.workouts {
            override suspend fun discardWorkoutIfUntouched(workoutId: Long): Boolean {
                leaves.removeFirstOrNull()?.await()
                return db.workouts.discardWorkoutIfUntouched(workoutId)
            }

            /** 끝난 기록은 나갈 때의 정리만 이것으로 읽는다. */
            override fun observeWorkout(id: Long): Flow<Workout?> {
                val workout = db.workouts.observeWorkout(id)
                return flow {
                    if (workout.first()?.isInProgress == false) leaves.removeFirstOrNull()?.await()
                    emitAll(workout)
                }
            }
        }
    }

    private val home = hasTestTag(HOME_LIST_TAG)
    private val routineTab = hasTestTag(ROUTINE_LIST_TAG)
    private val editor = hasTestTag(ROUTINE_EDIT_LIST_TAG)
    private val report = hasTestTag(REPORT_LIST_TAG)
    private val exerciseHistory = hasTestTag(EXERCISE_HISTORY_LIST_TAG)
    private val chest = hasText("가슴") and hasClickAction()
    private val benchHeader = hasText("테스트 벤치") and hasClickAction()
    private val recordRow by lazy { button(R.string.workout_empty_title) }
    private val addPast by lazy { button(R.string.history_add_past) }
    private val finishWorkout by lazy { button(R.string.workout_finish) }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button(id: Int) = hasText(string(id)) and hasClickAction()

    private fun tab(id: Int) = hasText(string(id)) and isSelectable()

    private fun show() {
        compose.runOnUiThread { compose.activity.setContent { App() } }
    }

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
                externalOpen = external.value,
                onExternalOpenHandled = { external.value = null },
            )
        }
    }

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(matcher.description, TIMEOUT) { count(matcher) > 0 }

    private fun waitGone(matcher: SemanticsMatcher) =
        compose.waitUntil("${matcher.description} 사라짐", TIMEOUT) { count(matcher) == 0 }

    /** 맨 위에 있는 [matcher]를 누른다. 기록 목록은 새 기록이 위에 있다. */
    private fun tap(matcher: SemanticsMatcher) {
        val action = compose.onAllNodes(matcher).onFirst().fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread { action() }
    }

    private fun systemBack() = compose.activity.onBackPressedDispatcher.onBackPressed()

    private fun back() = compose.runOnUiThread { systemBack() }

    private fun settle() = repeat(15) {
        Thread.sleep(20)
        compose.waitForIdle()
    }

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        show()
        settle()
    }

    /** 다음 나가기 두 번을 막는다. */
    private fun holdTwoLeaves(): Pair<CompletableDeferred<Unit>, CompletableDeferred<Unit>> {
        val held = CompletableDeferred<Unit>() to CompletableDeferred<Unit>()
        leaves += held.first
        leaves += held.second
        return held
    }

    /** 전환을 끝내지 않고 두 화면이 함께 그려진 때까지만 간다. */
    private fun advanceHalfway() {
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            settle()
        }
    }

    private fun resumeClock() {
        compose.mainClock.autoAdvance = true
        settle()
    }

    // --- 스택이 [홈, 기록, 기록 상세, 종목별 기록, 같은 기록 상세]다

    private fun openRecord() {
        runBlocking { db.finishedWorkout(at(0), mapOf(BENCH to listOf(wr(60_000, 10)))) }
        show()
        waitFor(home)
        tap(tab(R.string.nav_history))
        waitFor(recordRow)
        waitGone(home)
        tap(recordRow)
        waitFor(benchHeader)
        waitGone(addPast)
        settle()
    }

    private fun openTheSameRecordFromTheExercise() {
        tap(recordRow)
        waitFor(benchHeader)
        waitGone(exerciseHistory)
        settle()
    }

    private fun openTheSameRecordTwice() {
        openRecord()
        tap(benchHeader)
        waitFor(exerciseHistory)
        waitGone(benchHeader)
        settle()
        openTheSameRecordFromTheExercise()
    }

    /** 보이는 화면. [종목별 기록, 기록 상세, 기록 목록]의 수다. */
    private fun shown() = listOf(count(exerciseHistory), count(report), count(addPast))

    /** 종목별 기록에서 뒤로 가면 아래 기록 상세가 열린 채 남고, 거기서 새로 뒤로 가면 닫힌다. */
    private fun assertTheLowerRecordStaysUntilBack() {
        assertEquals("종목별 기록이 보인다", listOf(1, 0, 0), shown())
        back()
        settle()
        assertEquals("아래 기록 상세가 남아 있다", listOf(0, 1, 0), shown())
        back()
        settle()
        assertEquals("새로 뒤로 가면 닫힌다", listOf(0, 0, 1), shown())
        assertEquals("기록은 남는다", 1, runBlocking { db.workouts.observeFinishedWorkouts().first() }.size)
    }

    @Test
    fun lateSecondLeaveDoesNotCloseTheLowerRecord() {
        openTheSameRecordTwice()
        val (first, second) = holdTwoLeaves()
        back()
        back()
        first.complete(Unit)
        settle()
        second.complete(Unit)
        settle()
        assertTheLowerRecordStaysUntilBack()
    }

    /** 두 번째 나가기가 끝나기 전에 아래 기록 상세로 돌아왔다. */
    @Test
    fun secondLeaveThatEndsOverTheLowerRecordDoesNotCloseIt() {
        openTheSameRecordTwice()
        val (first, second) = holdTwoLeaves()
        back()
        back()
        first.complete(Unit)
        settle()
        back()
        settle()
        second.complete(Unit)
        settle()
        assertEquals("아래 기록 상세가 남아 있다", listOf(0, 1, 0), shown())
        back()
        settle()
        assertEquals("새로 뒤로 가면 닫힌다", listOf(0, 0, 1), shown())
    }

    /** 닫히는 전환이 끝나기 전에 화면이 다시 만들어졌다. */
    @Test
    fun secondLeaveAfterRecreationDoesNotCloseTheLowerRecord() {
        openTheSameRecordTwice()
        val (first, second) = holdTwoLeaves()
        back()
        back()
        compose.mainClock.autoAdvance = false
        first.complete(Unit)
        settle()
        compose.mainClock.autoAdvance = true
        recreate()
        second.complete(Unit)
        settle()
        assertTheLowerRecordStaysUntilBack()
    }

    /** 닫히기 전에 화면이 다시 만들어졌다. 새 화면이 첫 번째 요청으로 닫히고, 두 번째는 남지 않는다. */
    @Test
    fun recordRecreatedBeforeTheFirstCloseClosesOnlyOnce() {
        openTheSameRecordTwice()
        val (first, second) = holdTwoLeaves()
        back()
        back()
        recreate()
        first.complete(Unit)
        settle()
        second.complete(Unit)
        settle()
        assertTheLowerRecordStaysUntilBack()
    }

    /** 닫힌 자리에 같은 기록 상세를 다시 열었다. 스택의 자리와 키가 모두 같다. */
    @Test
    fun secondLeaveDoesNotCloseTheRecordOpenedAgainInTheSamePlace() {
        openTheSameRecordTwice()
        val (first, second) = holdTwoLeaves()
        back()
        back()
        first.complete(Unit)
        settle()
        openTheSameRecordFromTheExercise()
        second.complete(Unit)
        settle()
        assertEquals("다시 연 기록 상세가 남아 있다", listOf(0, 1, 0), shown())
        back()
        settle()
        assertTheLowerRecordStaysUntilBack()
    }

    // --- 닫히는 전환이 끝나기 전에 같은 화면을 다시 열었다. 앞 화면의 ViewModel을 이어 쓴다

    @Test
    fun secondLeaveDoesNotCloseTheRecordOpenedAgain() {
        openRecord()
        val (first, second) = holdTwoLeaves()
        back()
        back()
        compose.mainClock.autoAdvance = false
        first.complete(Unit)
        advanceHalfway()
        tap(recordRow)
        resumeClock()
        second.complete(Unit)
        settle()
        assertEquals("다시 연 기록 상세가 남아 있다", listOf(0, 1, 0), shown())
        back()
        settle()
        assertEquals("새로 뒤로 가면 닫힌다", listOf(0, 0, 1), shown())
    }

    private fun openTouchedWorkout(): Long {
        val id = runBlocking {
            db.workouts.startEmpty(at(0)).also { db.workouts.addExercise(it, BENCH, setCount = 1) }
        }
        show()
        waitFor(button(R.string.home_resume))
        tap(button(R.string.home_resume))
        waitFor(finishWorkout)
        waitGone(home)
        settle()
        return id
    }

    @Test
    fun secondLeaveDoesNotCloseTheWorkoutOpenedAgain() {
        val id = openTouchedWorkout()
        val (first, second) = holdTwoLeaves()
        back()
        back()
        compose.mainClock.autoAdvance = false
        first.complete(Unit)
        advanceHalfway()
        tap(button(R.string.home_resume))
        resumeClock()
        second.complete(Unit)
        settle()
        assertEquals("다시 연 운동이 남아 있다", listOf(1, 0), listOf(count(finishWorkout), count(home)))
        back()
        settle()
        assertEquals("새로 뒤로 가면 닫힌다", listOf(0, 1), listOf(count(finishWorkout), count(home)))
        assertEquals("운동은 남는다", id, runBlocking { db.workouts.observeInProgressWorkout().first() }?.id)
    }

    @Test
    fun secondLeaveDoesNotCloseTheRoutineOpenedAgain() {
        runBlocking { db.routines.addRoutineExercise(db.routines.addRoutine("가슴"), BENCH, 2) }
        show()
        waitFor(home)
        tap(tab(R.string.nav_routines))
        waitFor(routineTab)
        waitGone(home)
        tap(chest)
        waitFor(editor)
        waitGone(routineTab)
        settle()
        rename = CompletableDeferred()
        val setText = compose.onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsActions.SetText].action!!
        val type = { text: String -> assertEquals("이름을 쳤다", true, setText(AnnotatedString(text))) }
        compose.mainClock.autoAdvance = false
        // 첫 번째 나가기는 바로 끝나고, 두 번째는 그사이 친 이름의 저장을 기다린다.
        compose.runOnUiThread {
            systemBack()
            type("가슴 2")
            systemBack()
        }
        advanceHalfway()
        tap(chest)
        resumeClock()
        rename.complete(Unit)
        settle()
        assertEquals("다시 연 편집이 남아 있다", listOf(1, 0), listOf(count(editor), count(routineTab)))
        back()
        settle()
        assertEquals("새로 뒤로 가면 닫힌다", listOf(0, 1), listOf(count(editor), count(routineTab)))
        assertEquals("이름이 남는다", listOf("가슴 2"), runBlocking { db.routines.observeRoutines().first() }.map { it.name })
    }

    /** 나가기를 기다리는 사이 알림이 그 화면을 스택에서 뺐다. 나가기가 닫은 것이 아니어도 늦은 요청은 다시 연 화면을 닫지 않는다. */
    @Test
    fun leaveOfAWorkoutRemovedByANotificationDoesNotCloseTheWorkoutOpenedAgain() {
        val id = openTouchedWorkout()
        val leave = CompletableDeferred<Unit>()
        leaves += leave
        back()
        compose.mainClock.autoAdvance = false
        // 이미 없는 운동의 알림은 홈을 연다.
        compose.runOnUiThread { external.value = ExternalOpen.ChooseFinishTime(9_999) }
        repeat(20) { if (count(home) == 0) advanceHalfway() }
        assertEquals("전환 중이라 둘 다 그려져 있다", listOf(1, 1), listOf(count(finishWorkout), count(home)))
        tap(button(R.string.home_resume))
        resumeClock()
        leave.complete(Unit)
        settle()
        assertEquals("다시 연 운동이 남아 있다", listOf(1, 0), listOf(count(finishWorkout), count(home)))
        back()
        settle()
        assertEquals("새로 뒤로 가면 닫힌다", listOf(0, 1), listOf(count(finishWorkout), count(home)))
        assertEquals("운동은 남는다", id, runBlocking { db.workouts.observeInProgressWorkout().first() }?.id)
    }

    // --- 두 번째 나가기가 필요한 때

    /** 첫 번째 나가기를 저장소가 거부해 화면이 남았다. 두 번째가 닫는다. */
    @Test
    fun secondLeaveClosesTheWorkoutWhenTheFirstIsRefused() {
        show()
        waitFor(home)
        tap(button(R.string.home_start_empty))
        waitFor(finishWorkout)
        waitGone(home)
        settle()
        val (first, second) = holdTwoLeaves()
        back()
        back()
        first.completeExceptionally(IllegalArgumentException("지어낸 거부"))
        settle()
        assertEquals("운동 중 화면이 남았다", listOf(1, 0), listOf(count(finishWorkout), count(home)))
        second.complete(Unit)
        settle()
        assertEquals("두 번째 나가기가 닫았다", listOf(0, 1), listOf(count(finishWorkout), count(home)))
    }

    @Test
    fun secondLeaveClosesTheUpperRecordWhenTheFirstIsRefused() {
        openTheSameRecordTwice()
        val (first, second) = holdTwoLeaves()
        back()
        back()
        first.completeExceptionally(IllegalArgumentException("지어낸 거부"))
        settle()
        assertEquals("기록 상세가 남았다", listOf(0, 1, 0), shown())
        second.complete(Unit)
        settle()
        assertTheLowerRecordStaysUntilBack()
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
