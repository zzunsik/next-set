package io.github.zzunsik.nextset.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.component.PrimaryButton
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import java.time.Duration
import java.time.Instant

/**
 * 끝내기를 잊은 운동의 운동 시간 고르기(LOG-23, #255). 운동 중 화면과 홈의 "끝내고 새로 시작"이 함께 쓴다.
 * [now]를 따라 "지금까지"의 시간이 흐르고, 누르면 그때 보이던 시간의 끝을 [onChoose]로 넘긴다.
 * [stay]는 끝내지 않는 선택이다("계속 운동", 홈에서는 "취소").
 */
@Composable
internal fun FinishTimeDialog(
    startedAt: Instant,
    lastCompletedAt: Instant,
    now: Instant,
    stay: String,
    onChoose: (end: Instant) -> Unit,
    onStay: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NextSetTheme.colors.surface,
        title = { FinishTimeTitle() },
        text = { FinishTimeText(lastCompletedAt, now) },
        confirmButton = { FinishTimeButtons(startedAt, lastCompletedAt, now, stay, onChoose, onStay) },
    )
}

@Composable
internal fun FinishTimeTitle() {
    Text(stringResource(R.string.finish_time_title), style = NextSetTheme.typography.heading, color = NextSetTheme.colors.text)
}

@Composable
internal fun FinishTimeText(lastCompletedAt: Instant, now: Instant) {
    ConfirmText(stringResource(R.string.finish_time_text, workoutDurationText(minutesBetween(lastCompletedAt, now))))
}

/** 선택 셋을 세로로 놓는다. 끝내기를 잊은 때가 대부분이라 채운 버튼은 "마지막 세트까지"다. */
@Composable
internal fun FinishTimeButtons(
    startedAt: Instant,
    lastCompletedAt: Instant,
    now: Instant,
    stay: String,
    onChoose: (end: Instant) -> Unit,
    onStay: () -> Unit,
) {
    val lastEnd = maxOf(startedAt, lastCompletedAt)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NextSetTheme.spacing.xs)) {
        PrimaryButton(
            text = stringResource(R.string.finish_time_last_set, workoutDurationText(minutesBetween(startedAt, lastEnd))),
            onClick = { onChoose(lastEnd) },
        )
        StackedTextButton(stringResource(R.string.finish_time_now, workoutDurationText(minutesBetween(startedAt, now)))) { onChoose(now) }
        StackedTextButton(stay, onStay)
    }
}

/** 요약의 운동 시간과 같은 규칙이다. 1분이 안 되면 "0분"이다. */
private fun minutesBetween(from: Instant, to: Instant): Long = Duration.between(from, to).toMinutes().coerceAtLeast(0)

@Composable
private fun StackedTextButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = NextSetTheme.sizes.buttonHeight),
        shape = NextSetTheme.radius.full,
    ) {
        Text(text, style = NextSetTheme.typography.label, color = NextSetTheme.colors.accentText, textAlign = TextAlign.Center)
    }
}
