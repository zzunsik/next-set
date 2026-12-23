package io.github.zzunsik.nextset.ui.workout

import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.data.repository.TestDbRule
import io.github.zzunsik.nextset.data.repository.TestExercises.BENCH
import io.github.zzunsik.nextset.data.repository.TestExercises.SQUAT
import io.github.zzunsik.nextset.data.repository.at
import io.github.zzunsik.nextset.data.repository.wr
import io.github.zzunsik.nextset.ui.navigation.ExternalOpen
import io.github.zzunsik.nextset.ui.navigation.NextSetNavDisplay
import io.github.zzunsik.nextset.ui.settings.FakeBackupRepository
import io.github.zzunsik.nextset.ui.settings.FakeLicenseRepository
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog

/**
 * 루틴과 달라진 운동의 "모든 세트 완료" 알림을 누르면 끝내기 물음이 뜬다(#171 E). 앱의 화면 이동을 그대로 지나간다.
 * 운동 화면이 이미 맨 위에 떠 있을 때(홈 키로 앱을 내렸다가 알림으로 돌아옴)도 바로 뜨고, 한 번만 뜬다.
 * 저장소는 메모리 데이터베이스의 진짜 구현이고 루틴 이름과 값은 지어낸 것이다.
 */
@RunWith(RobolectricTestRunner::class)
class FinishRequestNavigationTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule(order = 0)
    internal val dbRule = TestDbRule(seed = true)

    private val db get() = dbRule.db

    private var externalOpen by mutableStateOf<ExternalOpen?>(null)

    private fun text(id: Int) = compose.activity.getString(id)

    private fun show() {
        compose.setContent {
            NextSetTheme {
                NextSetNavDisplay(
                    settingsRepository = db.settings,
                    licenseRepository = FakeLicenseRepository(),
                    exerciseRepository = db.exercises,
                    workoutRepository = db.workouts,
                    routineRepository = db.routines,
                    backupRepository = FakeBackupRepository(),
                    externalOpen = externalOpen,
                    onExternalOpenHandled = { externalOpen = null },
                )
            }
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(matcher.description, TIMEOUT) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    /** 벤치 프레스 루틴으로 시작해 스쿼트를 더하고(루틴과 달라짐) 모든 세트를 완료한 운동. */
    private fun changedWorkoutAllDone(): Long = runBlocking {
        val routineId = db.routines.addRoutine("가슴 루틴").also { db.routines.addRoutineExercise(it, BENCH, 1) }
        val id = db.workouts.startFromRoutine(routineId, at(60))
        db.workouts.addExercise(id, SQUAT)
        db.workouts.observeWorkout(id).first()!!.exercises.flatMap { it.sets }.forEach {
            db.workouts.updateSet(it.id, wr(60_000, 10))
            db.workouts.completeSet(it.id, at(100))
        }
        id
    }

    private fun question() = hasText(text(R.string.finish_routine_change))

    /** [matcher]가 [TIMEOUT] 안에 보이면 참이다. 안 보여도 예외 없이 거짓이라 검증 실패로 드러난다. */
    private fun appears(matcher: SemanticsMatcher): Boolean = try {
        waitFor(matcher)
        true
    } catch (_: ComposeTimeoutException) {
        false
    }

    /** 홈의 "이어서 하기"로 운동 화면을 연다. 홈 키로 앱을 내렸다가 돌아온 상태와 같다. */
    private fun resumeFromHome() {
        waitFor(hasText(text(R.string.home_resume)))
        compose.onNodeWithText(text(R.string.home_resume)).performClick()
        waitFor(hasContentDescription(text(R.string.navigate_back)))
        compose.waitForIdle()
    }

    @Test
    fun finishRequestReachesTheWorkoutScreenAlreadyOnTop() {
        val workoutId = changedWorkoutAllDone()
        show()
        resumeFromHome()
        compose.onNode(question()).assertDoesNotExist()

        compose.runOnUiThread { externalOpen = ExternalOpen.FinishWorkout(workoutId) }

        assertTrue("운동 화면이 이미 맨 위여도 끝내기 물음이 뜬다", appears(question()))
    }

    @Test
    fun handledRequestDoesNotAskAgainWhenTheWorkoutIsReopened() {
        val workoutId = changedWorkoutAllDone()
        show()
        resumeFromHome()
        compose.runOnUiThread { externalOpen = ExternalOpen.FinishWorkout(workoutId) }
        // 물음이 떴으면 닫는다(바깥을 누르거나 뒤로 가기와 같다).
        if (appears(question())) {
            compose.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
        }

        // 홈으로 갔다가 운동을 다시 연다. 처리한(또는 남은) 요청으로 다시 묻지 않는다.
        compose.onNodeWithContentDescription(text(R.string.navigate_back)).performClick()
        resumeFromHome()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue("다시 연 운동 화면에 끝내기 물음이 뜨지 않는다", compose.onAllNodes(question()).fetchSemanticsNodes().isEmpty())
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
