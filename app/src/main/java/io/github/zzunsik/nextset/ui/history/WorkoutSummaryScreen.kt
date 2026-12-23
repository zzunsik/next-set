package io.github.zzunsik.nextset.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.component.PrimaryButton
import io.github.zzunsik.nextset.ui.settings.dateText
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.workoutDurationText
import java.time.LocalDate
import java.time.ZoneId

const val REPORT_LIST_TAG = "reportList"

/** 운동 요약의 "확인" 높이(docs/DESIGN.md "간격, 모서리, 누르는 영역"). */
private val CONFIRM_HEIGHT = 60.dp

/**
 * 운동 요약(docs/DESIGN.md "운동 요약", LOG-15). 운동을 끝내면 이 화면으로 온다.
 * 위에서부터 머리 라벨과 결론 문장, 최고 기록 면, 볼륨 타일과 최근 다섯 번 타일, 종목별 볼륨, 종목별 세트 기록,
 * 운동 메모 행, 아래에 고정한 "확인". 색 면은 최고 기록 면과 볼륨 타일뿐이다.
 * 기록 상세와 같은 내용을 같은 배치로 보인다(#27). "확인"과 뒤로 가기는 홈으로 간다.
 *
 * @param today 머리 라벨의 날짜에 연도를 붙일지 가른다(올해가 아니면 붙인다).
 */
@Composable
fun WorkoutSummaryScreen(
    state: ReportUiState,
    noteText: String,
    onNoteChange: (String) -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenExercise: ((exerciseId: String) -> Unit)? = null,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        val report = state.report
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth().testTag(REPORT_LIST_TAG)) {
            if (report != null) {
                item(key = "conclusion") { SummaryConclusion(report, zone, today) }
                reportRecordPanel(report)
                reportVolumes(report)
                reportExercises(report, editing = false, numberPad = null, actions = ReportEditActions(onOpenExercise = onOpenExercise))
                noteRow(noteText, onNoteChange)
                bottomSpace()
            }
        }
        PrimaryButton(
            text = stringResource(R.string.action_confirm),
            onClick = onConfirm,
            modifier = Modifier
                .padding(horizontal = spacing.lg, vertical = spacing.sm)
                .heightIn(min = CONFIRM_HEIGHT),
        )
    }
}

/**
 * 머리 라벨 "가슴 루틴 · 3월 14일 (토)"(빈 운동이면 날짜만)과 결론 문장(`headline`).
 * 첫 줄 "가슴 루틴을 끝냈어요." 조사를 정할 수 없는 이름은 "Push Day 루틴을 끝냈어요."(#93). 둘째 줄 "52분, 16세트."
 */
@Composable
private fun SummaryConclusion(report: WorkoutReportUi, zone: ZoneId, today: LocalDate) {
    val spacing = NextSetTheme.spacing
    val colors = NextSetTheme.colors
    val routine = report.routineName
    Column(
        modifier = Modifier.padding(start = spacing.lg, end = spacing.lg, top = spacing.xl, bottom = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        val date = report.startedAt.atZone(zone).toLocalDate()
        val dateLabel = dateText(date, showYear = date.year != today.year)
        Text(
            text = routine?.let { stringResource(R.string.summary_label, it, dateLabel) } ?: dateLabel,
            style = NextSetTheme.typography.label,
            color = colors.text2,
        )
        val conclusion = when {
            routine != null -> withObjectParticle(routine)?.let { stringResource(R.string.summary_done_routine, it) }
                ?: stringResource(R.string.summary_done_routine_unknown_final, routine.trimEnd())
            else -> stringResource(R.string.workout_done_title)
        }
        val headline = NextSetTheme.typography.headline
        Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
            Text(
                text = conclusion,
                style = headline,
                color = colors.text,
                maxLines = 2,
                autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = headline.fontSize),
            )
            Text(
                text = stringResource(
                    R.string.summary_time_sets,
                    workoutDurationText(report.stats.minutes),
                    report.stats.setCount,
                ),
                style = headline,
                color = colors.text,
            )
        }
    }
}
