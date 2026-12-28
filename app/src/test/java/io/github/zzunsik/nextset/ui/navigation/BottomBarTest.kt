package io.github.zzunsik.nextset.ui.navigation

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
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
import org.robolectric.annotation.GraphicsMode

/** 하단 내비게이션의 탭 넷(docs/DESIGN.md "하단 내비게이션", #212). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class BottomBarTest {
    @get:Rule
    val compose = createComposeRule()

    private val names = listOf("홈", "루틴", "기록", "설정")

    private fun show() = compose.setContent {
        NextSetTheme { NextSetBottomBar(selected = TopLevelTab.Routines, onSelect = {}) }
    }

    @Test
    fun tabsAreInOrderWithEqualWidths() {
        show()
        val tabs = names.map { compose.onNode(hasText(it) and isSelectable()).fetchSemanticsNode() }
        val lefts = tabs.map { it.positionInRoot.x }
        assertEquals("왼쪽부터 홈, 루틴, 기록, 설정", lefts.sorted(), lefts)
        assertEquals(4, compose.onAllNodes(isSelectable()).fetchSemanticsNodes().size)
        val widths = tabs.map { it.size.width }
        assertTrue("폭이 같다: $widths", widths.max() - widths.min() <= 1)
    }

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun labelsAreNotCutAtLargeFont() {
        show()
        names.forEach { name ->
            val text = compose.onNode(hasText(name) and hasAnyAncestor(isSelectable()), useUnmergedTree = true).fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            assertTrue(text.config[SemanticsActions.GetTextLayoutResult].action!!(layouts))
            assertEquals("$name 은 한 줄이다", 1, layouts.single().lineCount)
            // hasVisualOverflow는 글자가 다 들어가도 참으로 나와(접근성용 결과의 문단 폭이 부모의 최대 폭이다) 글자 폭과 칸을 바로 견준다.
            assertTrue("$name 의 글자가 칸에 다 들어간다", layouts.single().getLineRight(0) <= text.size.width && layouts.single().getLineBottom(0) <= text.size.height)
            val tab = compose.onNode(hasText(name) and isSelectable()).fetchSemanticsNode().boundsInRoot
            assertTrue("$name 이 탭 안에 있다", text.boundsInRoot.left >= tab.left && text.boundsInRoot.right <= tab.right && text.boundsInRoot.bottom <= tab.bottom)
            assertEquals("$name 이 화면 안에 다 보인다", text.size.width.toFloat(), text.boundsInRoot.width, 0.5f)
            assertEquals("$name 이 화면 안에 다 보인다", text.size.height.toFloat(), text.boundsInRoot.height, 0.5f)
        }
    }
}
