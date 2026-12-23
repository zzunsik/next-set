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
 * 루틴 편집에서 행을 펼쳐 세트 수와 목표를 적는 모습(#154). 지어낸 값만 쓴다.
 * 숫자판이 열린 모습은 목록이 숫자판 아래로 이어져 ATF가 가려진 글자로 알리므로 찍지 않는다(종목 설정의 스크린샷과 같은 이유).
 * 숫자판 키 구성은 화면 테스트([RoutineEditInlineScreenTest])가 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class RoutineEditInlineScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun item(id: Long, exercise: Exercise, setCount: Int, target: Target = Target.NONE) =
        RoutineExercise(id, routineId = 1, exercise = exercise, position = id.toInt() - 1, setCount = setCount, target = target)

    /** 종목 셋을 막 더해 첫 종목이 펼쳐진 새 루틴. 첫 종목은 값을 적었고 나머지는 비어 있다. */
    private val justAdded = RoutineEditUiState(
        isNew = true,
        name = "상체",
        exercises = listOf(
            item(1, TestExercises.benchPress, 4, Target(weight = Weight(62_500), repsMin = 8, repsMax = 8)),
            item(2, TestExercises.pushUp, 3),
            item(3, TestExercises.plank, 3),
        ),
        loading = false,
        expandedId = 1,
        hasNextToFill = true,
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
    fun light() = capture(justAdded)

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun lightLargeFont() = capture(justAdded)

    @Test
    @Config(qualifiers = "+night")
    fun dark() = capture(justAdded)

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun darkLargeFont() = capture(justAdded)
}
