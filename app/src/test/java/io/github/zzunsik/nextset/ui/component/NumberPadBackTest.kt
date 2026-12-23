package io.github.zzunsik.nextset.ui.component

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 숫자판이 열린 채 시스템 뒤로 가기를 하면 숫자판만 닫힌다(#159, docs/DESIGN.md `NumberPad`).
 * 화면의 뒤로 가기(화면 나가기)는 숫자판이 닫혀 있을 때만 불린다.
 */
@RunWith(RobolectricTestRunner::class)
class NumberPadBackTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = compose.activity

    private var screenBacks = 0
    private val events = mutableListOf<NumberPadEvent<HostFieldId>>()

    private fun show() {
        compose.setContent {
            NextSetTheme {
                // 화면 쪽 뒤로 가기. 운동 중·기록 상세·루틴 종목 설정처럼 숫자판 틀보다 먼저 건다.
                BackHandler { screenBacks++ }
                NumberPadTestHost(RecordType.WEIGHT_REPS, initial = listOf(listOf(60_000, 8)), onEvent = { events += it })
            }
        }
    }

    private fun systemBack() = compose.runOnUiThread { app.onBackPressedDispatcher.onBackPressed() }

    private fun padOpen() = compose.onAllNodes(
        hasContentDescription(app.getString(R.string.number_pad_close)),
    ).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun backClosesOnlyTheOpenPad() {
        show()
        compose.onNodeWithTag(fieldTag(0, 0)).performClick()
        compose.onNodeWithContentDescription(app.getString(R.string.number_pad_close)).assertExists()
        compose.onNodeWithText("5").performClick()

        systemBack()
        compose.waitForIdle()

        assertEquals(false, padOpen())
        assertEquals(0, screenBacks)
        // 닫기 키와 같은 동작이다. 친 값은 이미 저장돼 있다.
        assertEquals(NumberPadEvent.Closed, events.last())
        assertEquals(NumberPadEvent.ValueChanged(HostFieldId(0, 0), 5_000), events.first { it is NumberPadEvent.ValueChanged })
    }

    @Test
    fun backLeavesTheScreenWhenThePadIsClosed() {
        show()
        compose.onNodeWithTag(fieldTag(0, 0)).performClick()
        compose.waitForIdle()
        assertEquals(true, padOpen())
        systemBack()
        compose.waitForIdle()
        assertEquals(false, padOpen())
        assertEquals(0, screenBacks)

        systemBack()
        compose.waitForIdle()
        assertEquals(1, screenBacks)
    }
}
