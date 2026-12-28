package io.github.zzunsik.nextset.ui.routine

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.zzunsik.nextset.ui.home.HomeSamples
import io.github.zzunsik.nextset.ui.screenshot.LARGE_FONT_SCALE
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 루틴 화면이 상태에 따라 무엇을 보이고 누르면 무엇을 부르는지(RTN-05, RTN-06). 이름과 값은 지어낸 것이다. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class RoutineListScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = RoutineListActions(
        onEdit = { calls += "edit:$it" },
        onNew = { calls += "new" },
        onPin = { calls += "pin:$it" },
        onUnpin = { calls += "unpin" },
        onReorder = { calls += "reorder:$it" },
        onDeleteRequest = { calls += "delete:$it" },
        onDeleteConfirm = { calls += "delete-confirm" },
        onDeleteDismiss = { calls += "delete-dismiss" },
    )
    private var state by mutableStateOf(RoutineListSamples.many)

    private fun show(initial: RoutineListUiState = RoutineListSamples.many, reordering: Boolean = false) {
        state = initial
        compose.setContent {
            NextSetTheme { RoutineListScreen(state, HomeSamples.today, actions, initialReordering = reordering) }
        }
    }

    private fun assertGone(vararg texts: String) = texts.forEach { compose.onNodeWithText(it).assertDoesNotExist() }

    private fun openMenu(name: String) = compose.onNodeWithContentDescription("$name 메뉴").performClick()

    /** 행 하나를 읽는 글자. 순번, 이름, 보조 줄이 한 요소로 묶여 있다. */
    private fun rowTexts(name: String) = compose.onNodeWithText(name).fetchSemanticsNode().config
        .getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    @Test
    fun rowsShowEveryRoutineInOrderWithoutAStartButton() {
        show()
        compose.onNode(hasText("루틴") and isHeading()).assertIsDisplayed()
        assertEquals(listOf("01", "가슴과 삼두", "종목 5개 · 지난번 11월 14일 (토)"), rowTexts("가슴과 삼두"))
        assertEquals(listOf("02", "등과 이두", "다음 루틴 · 종목 4개 · 지난번 11월 16일 (월)"), rowTexts("등과 이두"))
        assertEquals(listOf("03", "하체", "종목 3개 · 지난번 2025년 12월 30일 (화)"), rowTexts("하체"))
        assertEquals(listOf("04", "어깨", "종목 2개"), rowTexts("어깨"))
        val tops = listOf("가슴과 삼두", "등과 이두", "하체", "어깨").map { compose.onNodeWithText(it).getUnclippedBoundsInRoot().top }
        assertEquals(tops.sorted(), tops)
        compose.onNodeWithContentDescription("가슴과 삼두 열기").assertDoesNotExist()
    }

    @Test
    fun tappingARowOpensTheEditor() {
        show()
        val click = compose.onNodeWithText("하체").fetchSemanticsNode().config[SemanticsActions.OnClick]
        assertEquals("루틴 편집", click.label)
        compose.onNodeWithText("하체").performClick()
        assertEquals(listOf("edit:3"), calls)
    }

    @Test
    fun menuPinsEditsAndDeletes() {
        show()
        listOf("맨 위에 올리기", "편집", "지우기").forEach {
            openMenu("하체")
            assertGone("자동 순서로")
            compose.onNodeWithText(it).performClick()
        }
        assertEquals(listOf("pin:3", "edit:3", "delete:3"), calls)
    }

    @Test
    fun pinnedRoutineIsMarkedAndItsMenuReturnsToAutoOrder() {
        show(RoutineListSamples.pinned)
        assertEquals("직접 고름 · 종목 3개 · 지난번 2025년 12월 30일 (화)", rowTexts("하체").last())
        compose.onNodeWithText("다음 루틴", substring = true).assertDoesNotExist()
        openMenu("하체")
        assertGone("맨 위에 올리기")
        compose.onNodeWithText("자동 순서로").performClick()
        // 고르지 않은 루틴의 메뉴는 그대로다.
        openMenu("어깨")
        compose.onNodeWithText("맨 위에 올리기").performClick()
        assertEquals(listOf("unpin", "pin:4"), calls)
    }

    // 순서 편집(RTN-05)

    @Test
    fun reorderingSwapsNumbersAndMenusForHandlesAndDeleteButtons() {
        show()
        compose.onNodeWithText("순서 편집").performClick()
        compose.onNodeWithText("완료").assertIsDisplayed()
        compose.onNodeWithText("새 루틴").assertIsDisplayed()
        assertEquals(listOf("하체"), rowTexts("하체"))
        compose.onNodeWithContentDescription("하체 메뉴").assertDoesNotExist()

        compose.onNodeWithText("하체").performClick()
        compose.onNodeWithContentDescription("어깨 지우기").performClick()
        assertEquals(listOf("edit:3", "delete:4"), calls)

        compose.onNodeWithText("완료").performClick()
        compose.onNodeWithText("순서 편집").assertIsDisplayed()
        compose.onNodeWithContentDescription("하체 메뉴").assertIsDisplayed()
    }

    @Test
    fun draggingAHandleSavesOnceOnRelease() {
        show(reordering = true)
        val row = compose.onNodeWithText("가슴과 삼두")
        val step = compose.onNodeWithText("등과 이두").fetchSemanticsNode().positionInRoot.y - row.fetchSemanticsNode().positionInRoot.y
        row.performTouchInput {
            // 행 앞 여백(spacing.xs, 4dp) 뒤에 48dp 손잡이가 있다.
            down(Offset((4 + 24).dp.toPx(), centerY))
            repeat(20) { moveBy(Offset(0f, step * 1.2f / 20)) }
        }
        compose.waitForIdle()
        assertEquals("끄는 동안에는 저장하지 않는다", emptyList<String>(), calls)
        compose.onNodeWithText("가슴과 삼두").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("reorder:[2, 1, 3, 4]"), calls)
    }

    @Test
    fun rowsMoveWithScreenReaderActions() {
        show(reordering = true)
        fun actionsOf(name: String) = compose.onNodeWithText(name).fetchSemanticsNode().config
            .getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("아래로 옮기기"), actionsOf("가슴과 삼두").map { it.label })
        assertEquals(listOf("위로 옮기기", "아래로 옮기기"), actionsOf("하체").map { it.label })
        assertEquals(listOf("위로 옮기기"), actionsOf("어깨").map { it.label })
        compose.runOnIdle { actionsOf("하체").first().action() }
        assertEquals(listOf("reorder:[1, 3, 2, 4]"), calls)
    }

    @Test
    fun singleRoutineHasNoReorderButton() {
        show(RoutineListSamples.one)
        compose.onNodeWithText("가슴과 삼두").assertIsDisplayed()
        compose.onNodeWithText("새 루틴").performClick()
        assertGone("순서 편집")
        assertEquals(listOf("new"), calls)
    }

    @Test
    fun reorderingEndsWhenOneRoutineIsLeft() {
        val two = RoutineListSamples.many.copy(routines = HomeSamples.all.take(2))
        show(two, reordering = true)
        compose.onNodeWithText("완료").assertIsDisplayed()
        state = RoutineListSamples.one
        compose.waitForIdle()
        assertGone("완료", "순서 편집")
        compose.onNodeWithContentDescription("가슴과 삼두 메뉴").assertIsDisplayed()
        // 다시 둘이 되어도 순서 편집으로 돌아가지 않는다.
        state = two
        compose.waitForIdle()
        compose.onNodeWithText("순서 편집").assertIsDisplayed()
    }

    // 빈 상태

    @Test
    fun noRoutinesShowsOnlyTheCreateButton() {
        show(RoutineListSamples.empty)
        compose.onNode(hasText("루틴") and isHeading()).assertIsDisplayed()
        compose.onNodeWithText("아직 루틴이 없어요.").assertIsDisplayed()
        assertGone("순서 편집", "새 루틴")
        compose.onNodeWithText("루틴 만들기").performClick()
        assertEquals(listOf("new"), calls)
    }

    @Test
    fun loadingDoesNotShowTheEmptyState() {
        show(RoutineListUiState())
        compose.onNode(hasText("루틴") and isHeading()).assertIsDisplayed()
        assertGone("아직 루틴이 없어요.", "루틴 만들기", "새 루틴", "순서 편집")
    }

    // 지우기(RTN-01)

    @Test
    fun deletingAsksFirst() {
        show(RoutineListSamples.many.copy(deletingId = 3))
        compose.onNodeWithText("이 루틴을 지울까요? 운동 기록은 남아요.").assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("지우기").performClick()
        assertEquals(listOf("delete-dismiss", "delete-confirm"), calls)
    }

    // 글자 크기

    @Test
    fun headerIsOneLineAtTheDefaultSize() {
        show()
        val title = compose.onNode(hasText("루틴") and isHeading()).getUnclippedBoundsInRoot()
        val button = compose.onNodeWithText("새 루틴").getUnclippedBoundsInRoot()
        assertTrue("제목과 버튼이 한 줄이다", button.top < title.bottom && title.top < button.bottom)
    }

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun headerIsTwoLinesAtLargeFont() {
        show()
        val title = compose.onNode(hasText("루틴") and isHeading()).getUnclippedBoundsInRoot()
        listOf("순서 편집", "새 루틴").forEach {
            assertTrue("$it 버튼이 제목 아래에 있다", compose.onNodeWithText(it).getUnclippedBoundsInRoot().top >= title.bottom)
        }
    }
}
