package io.github.zzunsik.nextset.ui.routine

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.zzunsik.nextset.domain.model.Exercise
import io.github.zzunsik.nextset.domain.model.RoutineExercise
import io.github.zzunsik.nextset.domain.model.Target
import io.github.zzunsik.nextset.domain.model.Weight
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.exercise.TestExercises
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 루틴 편집에서 종목 휴식 시간을 직접 정한 모습(#170). 펼친 행의 휴식 시간 칸에 정한 값이 보이고,
 * 휴식 시간을 정한 행의 보조 줄에 "· 휴식 1:30"이 붙는다. 기본값을 따르는 행은 붙지 않는다. 지어낸 값만 쓴다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class RoutineEditRestScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun item(id: Long, exercise: Exercise, setCount: Int, target: Target = Target.NONE) =
        RoutineExercise(id, routineId = 1, exercise = exercise, position = id.toInt() - 1, setCount = setCount, target = target)

    private val customRest = RoutineEditUiState(
        name = "상체",
        exercises = listOf(
            item(1, TestExercises.benchPress.copy(restSeconds = 150), 4, Target(weight = Weight(62_500), repsMin = 8, repsMax = 8)),
            item(2, TestExercises.pushUp.copy(restSeconds = 90), 3, Target(repsMin = 15, repsMax = 15)),
            item(3, TestExercises.plank, 3, Target(durationSeconds = 45)),
        ),
        loading = false,
        expandedId = 1,
    )

    private fun capture(state: RoutineEditUiState) {
        compose.setContent {
            NextSetTheme {
                RoutineEditScreen(
                    state = state,
                    onBack = {},
                    onNameChange = {},
                    onAddExercise = {},
                    onOpenExercise = {},
                    onReorder = {},
                    onDelete = {},
                )
            }
        }
        // 접근성 검사를 먼저 돌려 접근성 문제를 스크린샷 차이보다 먼저 알린다.
        compose.assertAccessible()
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun light() = capture(customRest)

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun lightLargeFont() = capture(customRest)

    @Test
    @Config(qualifiers = "+night")
    fun dark() = capture(customRest)

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun darkLargeFont() = capture(customRest)
}
