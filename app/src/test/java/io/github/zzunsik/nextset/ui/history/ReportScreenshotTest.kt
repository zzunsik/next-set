package io.github.zzunsik.nextset.ui.history

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.zzunsik.nextset.ui.a11y.assertAccessible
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
 * 운동 요약과 기록 상세의 블록 구성(#121). 최고 기록이 하나인 경우, 없는 경우, 볼륨이 없는 빈 운동을 찍는다.
 * 최고 기록이 여럿인 경우는 [HistoryScreenshotTest]의 `summary`다. 값은 지어낸 것이다([ReportSamples]).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = SCREENSHOT_DEVICE)
class ReportScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun captureSummary(state: ReportUiState) {
        compose.setContent {
            NextSetTheme {
                WorkoutSummaryScreen(
                    state = state,
                    noteText = "",
                    onNoteChange = {},
                    onConfirm = {},
                    zone = HistorySamples.zone,
                    today = HistorySamples.today,
                )
            }
        }
        compose.assertAccessible()
        compose.onRoot().captureRoboImage()
    }

    private fun captureDetail(state: ReportUiState) {
        compose.setContent {
            NextSetTheme {
                HistoryDetailScreen(
                    state = state,
                    noteText = state.report?.note.orEmpty(),
                    today = HistorySamples.today,
                    zone = HistorySamples.zone,
                    actions = HistoryDetailActions(),
                )
            }
        }
        compose.assertAccessible()
        compose.onRoot().captureRoboImage()
    }

    // ---- 최고 기록 하나 ----

    @Test
    fun summaryOneRecord() = captureSummary(ReportSamples.oneRecord())

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun summaryOneRecordLargeFont() = captureSummary(ReportSamples.oneRecord())

    @Test
    @Config(qualifiers = "+night")
    fun summaryOneRecordDark() = captureSummary(ReportSamples.oneRecord())

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun summaryOneRecordDarkLargeFont() = captureSummary(ReportSamples.oneRecord())

    // ---- 최고 기록 없음 ----

    @Test
    fun summaryNoRecord() = captureSummary(ReportSamples.noRecord())

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun summaryNoRecordLargeFont() = captureSummary(ReportSamples.noRecord())

    @Test
    @Config(qualifiers = "+night")
    fun summaryNoRecordDark() = captureSummary(ReportSamples.noRecord())

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun summaryNoRecordDarkLargeFont() = captureSummary(ReportSamples.noRecord())

    // ---- 볼륨 없는 빈 운동 ----

    @Test
    fun summaryNoVolume() = captureSummary(ReportSamples.noVolume())

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun summaryNoVolumeDarkLargeFont() = captureSummary(ReportSamples.noVolume())

    // ---- 기록 상세: 최고 기록 여럿(기존 detail, detailDarkLargeFont와 네 조합) ----

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun detailLargeFont() = captureDetail(HistorySamples.report())

    @Test
    @Config(qualifiers = "+night")
    fun detailDark() = captureDetail(HistorySamples.report())

    @Test
    fun detailOneRecord() = captureDetail(ReportSamples.oneRecord())

    // ---- 기록 상세: 완료한 세트가 없는 기록(#252) ----

    @Test
    fun detailUnfinished() = captureDetail(ReportSamples.unfinished())

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun detailUnfinishedLargeFont() = captureDetail(ReportSamples.unfinished())

    @Test
    @Config(qualifiers = "+night")
    fun detailUnfinishedDark() = captureDetail(ReportSamples.unfinished())

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun detailUnfinishedDarkLargeFont() = captureDetail(ReportSamples.unfinished())

    @Test
    fun detailOnlyNote() = captureDetail(ReportSamples.onlyNote())

    @Test
    @Config(fontScale = LARGE_FONT_SCALE)
    fun detailOnlyNoteLargeFont() = captureDetail(ReportSamples.onlyNote())

    @Test
    @Config(qualifiers = "+night")
    fun detailOnlyNoteDark() = captureDetail(ReportSamples.onlyNote())

    @Test
    @Config(qualifiers = "+night", fontScale = LARGE_FONT_SCALE)
    fun detailOnlyNoteDarkLargeFont() = captureDetail(ReportSamples.onlyNote())
}
