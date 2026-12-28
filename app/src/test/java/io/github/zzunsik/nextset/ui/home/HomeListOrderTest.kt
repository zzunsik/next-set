package io.github.zzunsik.nextset.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 맨 위 루틴이 바뀌어도 "내 루틴"의 순서와 개수는 그대로다(HOME-04, #211). 모든 행이 보이도록 긴 화면에서 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
class HomeListOrderTest {
    @get:Rule
    val compose = createComposeRule()

    /** 화면에 놓인 순서대로 읽은 목록 행의 번호와 이름. 번호는 행에만 있다. */
    private fun rows(): List<String> = HomeSamples.all.indices
        .flatMap { compose.onAllNodes(hasText("0${it + 1}")).fetchSemanticsNodes() }
        .sortedBy { it.positionInRoot.y }
        .map { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().take(2).joinToString(" ") { it.text } }

    @Test
    fun changingTheTopRoutineKeepsTheListOrderAndSize() {
        var state by mutableStateOf(HomeSamples.many)
        compose.setContent {
            NextSetTheme { HomeScreen(state = state, now = HomeSamples.now, today = HomeSamples.today, actions = HomeActions()) }
        }
        val all = listOf("01 가슴과 삼두", "02 등과 이두", "03 하체", "04 어깨")
        assertEquals("다음 차례가 맨 위", all, rows())

        state = HomeSamples.pinned
        compose.waitForIdle()
        assertEquals("직접 고른 루틴이 맨 위", all, rows())

        state = HomeSamples.resume
        compose.waitForIdle()
        assertEquals("이어서 하기가 맨 위", all, rows())
    }
}
