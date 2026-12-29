package io.github.zzunsik.nextset.ui.routine

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
import io.github.zzunsik.nextset.ui.home.HomeSamples
import io.github.zzunsik.nextset.ui.navigation.RoutineListKey
import io.github.zzunsik.nextset.ui.navigation.TopLevelScaffold
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 루틴 화면의 스크린샷 비교와 접근성 검사. 앱처럼 하단 내비게이션을 붙여 찍는다. 이름과 값은 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class RoutineListScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun capture(state: RoutineListUiState, reordering: Boolean = false) {
        compose.setContent {
            NextSetTheme {
                TopLevelScaffold(current = RoutineListKey, onSelect = {}) { modifier ->
                    RoutineListScreen(state, HomeSamples.today, RoutineListActions(), modifier, initialReordering = reordering)
                }
            }
        }
        compose.assertAccessible()
        compose.onRoot().captureRoboImage()
    }

    // 목록

    @Test
    fun list() = capture(RoutineListSamples.many)

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun listLargeFont() = capture(RoutineListSamples.many)

    @Test
    @Config(qualifiers = "+night")
    fun listDark() = capture(RoutineListSamples.many)

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun listDarkLargeFont() = capture(RoutineListSamples.many)

    @Test
    fun pinned() = capture(RoutineListSamples.pinned)

    // 순서 편집

    @Test
    fun reordering() = capture(RoutineListSamples.many, reordering = true)

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun reorderingLargeFont() = capture(RoutineListSamples.many, reordering = true)

    @Test
    @Config(qualifiers = "+night")
    fun reorderingDark() = capture(RoutineListSamples.many, reordering = true)

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun reorderingDarkLargeFont() = capture(RoutineListSamples.many, reordering = true)

    // 빈 상태

    @Test
    fun empty() = capture(RoutineListSamples.empty)

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun emptyLargeFont() = capture(RoutineListSamples.empty)

    @Test
    @Config(qualifiers = "+night")
    fun emptyDark() = capture(RoutineListSamples.empty)

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun emptyDarkLargeFont() = capture(RoutineListSamples.empty)
}
