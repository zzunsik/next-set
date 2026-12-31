package io.github.zzunsik.nextset.ui.navigation

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation3.runtime.NavKey
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.PULL_UP
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.finishedWorkout
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.domain.model.Workout
import io.github.zzunsik.nextset.domain.repository.WorkoutRepository
import io.github.zzunsik.nextset.ui.home.HOME_LIST_TAG
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.WORKOUT_LIST_TAG
import io.github.zzunsik.nextset.ui.workout.workoutEntries
import io.github.zzunsik.nextset.ui.workout.workoutPickerResultName
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * 운동 중에 고른 종목은 고른 운동에만 들어가고, 화면이 다시 그려지기 전에 나가도 사라지지 않는다(#251).
 *
 * 앱의 화면 이동과 메모리 데이터베이스의 진짜 저장소로 돌린다. "1개 추가"를 누른 뒤 시계를 멈춰 운동 중 화면이 고른 종목을 꺼내기 전에
 * 나간다. 이름과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class PickedExercisesOwnWorkoutTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db
    private var externalOpen by mutableStateOf<ExternalOpen?>(null)

    /** 알림이 요약을 여는 끝난 운동. */
    private var finishedId = 0L

    private val home = hasTestTag(HOME_LIST_TAG)
    /** 진행 중 카드에도 "빈 운동"이 있어 글자가 이것뿐인 버튼만 본다. */
    private val startEmpty by lazy { hasTextExactly(string(R.string.home_start_empty)) and hasClickAction() }
    private val addExercise by lazy { button(R.string.workout_add_exercise) }
    private val finishWorkout by lazy { hasText(string(R.string.workout_finish)) }
    private val prompt by lazy { hasText(string(R.string.home_in_progress_title)) }
    private val finishAndStart by lazy { button(R.string.home_finish_and_start) }
    private val benchRow = hasText("테스트 벤치") and isToggleable()
    private val addOne = hasText("1개 추가") and hasClickAction()

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button(id: Int) = hasText(string(id)) and hasClickAction()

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

    private fun resumeClock() {
        compose.mainClock.autoAdvance = true
        settle()
    }

    private fun inProgress(): Workout? = runBlocking { db.workouts.observeInProgressWorkout().first() }

    private fun workout(id: Long): Workout? = runBlocking { db.workouts.observeWorkout(id).first() }

    private fun exerciseIds(workout: Workout?) = workout?.exercises?.map { it.exercise.id }

    private fun addRoutine(): Long = runBlocking {
        db.routines.addRoutine("가슴").also { db.routines.addRoutineExercise(it, PULL_UP, 2) }
    }

    /** [start]로 운동을 시작하고 벤치를 골라 "1개 추가"를 누른다. 운동 중 화면은 아직 다시 그려지지 않았고 시계는 멈춘 채다. */
    private fun startAndPickBench(start: SemanticsMatcher = startEmpty): Long {
        tap(start)
        waitFor(finishWorkout)
        compose.waitUntil(TIMEOUT) { count(home) == 0 }
        settle()
        val id = inProgress()!!.id
        compose.onNodeWithTag(WORKOUT_LIST_TAG).performScrollToNode(addExercise)
        tap(addExercise)
        waitFor(benchRow)
        compose.waitUntil(TIMEOUT) { count(addExercise) == 0 }
        settle()
        tap(benchRow)
        waitFor(addOne)
        settle()
        compose.mainClock.autoAdvance = false
        tap(addOne)
        return id
    }

    private fun backToHome() {
        back()
        resumeClock()
        assertEquals("홈이 보인다", 1, count(home))
    }

    @Test
    fun startingAnotherWorkoutAsksInsteadOfDiscarding() {
        show()
        val first = startAndPickBench()
        backToHome()
        tap(startEmpty)
        settle()
        assertEquals("앞 운동이 남아 있다", first, inProgress()?.id)
        assertEquals("묻는다", 1, count(prompt))
    }

    @Test
    fun resumingFromThePromptHasThePickedExercise() {
        show()
        val first = startAndPickBench()
        backToHome()
        tap(startEmpty)
        waitFor(prompt)
        // 이어서 하기는 카드와 물음에 하나씩 있다. 물음의 것은 나중에 그려진다.
        val resume = compose.onAllNodes(button(R.string.home_resume)).fetchSemanticsNodes().last()
        compose.runOnUiThread { resume.config[SemanticsActions.OnClick].action!!() }
        waitFor(finishWorkout)
        settle()
        assertEquals(first, inProgress()?.id)
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    @Test
    fun workoutStartedAfterFinishingDoesNotGetThePickedExercise() {
        show()
        val first = startAndPickBench()
        backToHome()
        tap(startEmpty)
        waitFor(prompt)
        tap(finishAndStart)
        waitFor(finishWorkout)
        settle()
        assertNotEquals(first, inProgress()?.id)
        assertEquals(emptyList<String>(), exerciseIds(inProgress()))
    }

    /** 루틴으로 시작한 운동에서 고르고 나와 빈 운동을 시작한다. */
    @Test
    fun workoutFromARoutineKeepsThePickedExercise() {
        addRoutine()
        show()
        val first = startAndPickBench(button(R.string.home_start))
        backToHome()
        tap(startEmpty)
        settle()
        assertEquals("묻는다", 1, count(prompt))
        assertEquals(first, inProgress()?.id)
        assertEquals(listOf(PULL_UP, BENCH), exerciseIds(inProgress()))
    }

    /** 나간 뒤 다시 열지 않아도 저장돼 있다. 메모리에만 있으면 화면을 돌리거나 앱을 닫을 때 사라진다. */
    @Test
    fun pickedExerciseIsSavedWithoutReopeningTheWorkout() {
        show()
        startAndPickBench()
        backToHome()
        compose.waitUntil("고른 종목이 저장됐다", TIMEOUT) { exerciseIds(inProgress()).orEmpty().isNotEmpty() }
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    @Test
    fun pickedExerciseIsSavedWhenANotificationOpensAnotherScreen() {
        show()
        val first = startAndPickBench()
        compose.runOnUiThread { externalOpen = ExternalOpen.Summary(finishedId) }
        resumeClock()
        assertEquals(first, inProgress()?.id)
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    /** 알림이 고른 운동을 그대로 연다. 화면이 꺼내므로 한 번만 들어간다. */
    @Test
    fun pickedExerciseIsAddedOnceWhenANotificationOpensTheSameWorkout() {
        show()
        val first = startAndPickBench()
        compose.runOnUiThread { externalOpen = ExternalOpen.FinishWorkout(first) }
        resumeClock()
        assertEquals(listOf(BENCH), exerciseIds(workout(first)))
    }

    @Test
    fun pickedExerciseIsSavedWhenTheAppIsClosed() {
        show()
        startAndPickBench()
        compose.runOnUiThread { compose.activity.finish() }
        compose.activityRule.scenario.close()
        val deadline = System.nanoTime() + TIMEOUT * 1_000_000
        while (exerciseIds(inProgress()) != listOf(BENCH) && System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    /** 고른 종목의 저장이 끝나기 전에 홈에서 새로 시작한다. */
    @Test
    fun startingWhileThePickedExerciseIsBeingSavedAsks() {
        val gate = CompletableDeferred<Unit>()
        show(object : WorkoutRepository by db.workouts {
            override suspend fun addExercise(workoutId: Long, exerciseId: String, setCount: Int): Long {
                gate.await()
                return db.workouts.addExercise(workoutId, exerciseId, setCount)
            }
        })
        val first = startAndPickBench()
        backToHome()
        tap(startEmpty)
        settle()
        assertEquals("저장을 기다리는 동안 버리지 않는다", first, inProgress()?.id)
        gate.complete(Unit)
        settle()
        assertEquals("묻는다", 1, count(prompt))
        assertEquals(first, inProgress()?.id)
        assertEquals(listOf(BENCH), exerciseIds(inProgress()))
    }

    /** v0.2.1까지 쓰던 이름으로 연 고르기가 업데이트 뒤에 되살아났다. */
    @Test
    fun pickerRestoredWithTheOldResultNameAddsToTheWorkoutBelow() {
        val id = runBlocking { db.workouts.startEmpty(at(0)) }
        val picker = ExercisePickerKey(ExercisePickerMode.Pick, resultName = "workout/add-exercise")
        val backStack = mutableStateListOf<NavKey>(WorkoutKey(id), picker)
        compose.setContent {
            NextSetTheme {
                val results = remember { NavResults() }
                NextSetNavHost(backStack, results, db.exercises) {
                    workoutEntries(backStack, results, db.workouts, db.routines)
                }
            }
        }
        waitFor(benchRow)
        tap(benchRow)
        waitFor(addOne)
        tap(addOne)
        waitFor(finishWorkout)
        settle()
        assertEquals(listOf(BENCH), exerciseIds(workout(id)))
    }

    /** 다른 운동의 꺼내지 않은 종목이 남아 있어도 이 운동에 들어오지 않는다. */
    @Test
    fun workoutDoesNotTakeExercisesPickedForAnotherWorkout() {
        val id = runBlocking { db.workouts.startEmpty(at(0)) }
        val results = NavResults()
        results.put(pickedExercisesKey(workoutPickerResultName(id + 1)), listOf(PULL_UP))
        val backStack = mutableStateListOf<NavKey>(WorkoutKey(id))
        compose.setContent {
            NextSetTheme {
                NextSetNavHost(backStack, results, db.exercises) {
                    workoutEntries(backStack, results, db.workouts, db.routines)
                }
            }
        }
        waitFor(finishWorkout)
        settle()
        assertEquals(emptyList<String>(), exerciseIds(workout(id)))
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
