package io.github.zzunsik.nextset.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import io.github.zzunsik.nextset.domain.model.Routine
import io.github.zzunsik.nextset.domain.rule.HomeStats
import io.github.zzunsik.nextset.ui.screenshot.SCREENSHOT_DEVICE
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 새 루틴 행으로 움직일 때 쓰는 자리 계산(`HomeUiState.listIndexOf`)이 홈 목록의 실제 구성과 맞는지(#216 검증의 지적).
 * 새 기능 카드, 새 버전 안내, 통계는 있을 때만 목록에 들어가 자리를 민다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = SCREENSHOT_DEVICE)
class HomeRevealPositionTest {
    @get:Rule
    val compose = createComposeRule()

    private data class Extras(val whatsNew: Boolean, val update: Boolean, val stats: Boolean)

    /** 화면보다 훨씬 긴 목록. 끝의 루틴으로 움직이면 더 내려갈 곳이 없어 자리가 어긋나도 모르므로 가운데로 움직인다. */
    private val routines = (1L..30L).map { HomeRoutineUi(Routine(it, "루틴 $it", (it - 1).toInt()), listOf("벤치 프레스"), lastDoneOn = null) }
    private val target = routines[14]

    private fun state(extras: Extras) = HomeUiState(
        loading = false,
        top = routines.first(),
        routines = routines,
        whatsNew = if (extras.whatsNew) "0.2.0" else null,
        update = if (extras.update) "0.3.0" else null,
        stats = if (extras.stats) HomeStats(LocalDate.of(2026, 11, 16), 0, emptySet(), List(7) { 0L }, null) else null,
    )

    @Test
    fun revealPutsTheRoutineRowAtTheTopWhateverIsAboveTheList() {
        val both = listOf(false, true)
        val all = both.flatMap { a -> both.flatMap { b -> both.map { c -> Extras(a, b, c) } } }
        var extras by mutableStateOf(all.first())
        val revealed = mutableListOf<Extras>()
        compose.setContent {
            NextSetTheme {
                val current = extras
                key(current) {
                    HomeScreen(
                        state = state(current),
                        now = HomeSamples.now,
                        today = HomeSamples.today,
                        actions = HomeActions(),
                        revealRoutineId = target.routine.id,
                        onRevealed = { revealed += current },
                    )
                }
            }
        }
        all.forEach {
            extras = it
            compose.waitForIdle()
            val list = compose.onNodeWithTag(HOME_LIST_TAG).getUnclippedBoundsInRoot()
            val row = compose.onNode(hasText("15") and hasText("루틴 15")).getUnclippedBoundsInRoot()
            assertEquals("$it", 0.dp, row.top - list.top)
        }
        assertEquals("조합마다 한 번 움직인다", all, revealed)
    }
}
