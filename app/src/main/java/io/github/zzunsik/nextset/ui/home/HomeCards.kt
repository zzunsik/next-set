package io.github.zzunsik.nextset.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.routine.MenuAction
import io.github.zzunsik.nextset.ui.routine.MoreMenu
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.elapsedText
import io.github.zzunsik.nextset.ui.workout.workoutDurationText
import io.github.zzunsik.nextset.domain.rest.FORGOTTEN_AFTER
import io.github.zzunsik.nextset.ui.workout.workoutDurationText
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * 다음 차례 루틴 카드(docs/DESIGN.md `NextRoutineCard`, HOME-01~03).
 * 더보기 버튼을 뺀 카드 전체가 "루틴 열기"와 같은 일을 한다.
 */
@Composable
internal fun NextRoutineCard(
    routine: HomeRoutineUi,
    pinned: Boolean,
    today: LocalDate,
    onStart: () -> Unit,
    onUnpin: () -> Unit,
    menu: List<MenuAction>,
    modifier: Modifier = Modifier,
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    val startLabel = stringResource(R.string.home_start)
    HomeCard(onClick = onStart, onClickLabel = startLabel, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(if (pinned) R.string.home_pinned_label else R.string.home_next_label),
                    style = NextSetTheme.typography.label,
                    color = colors.onAccent,
                )
                if (pinned) {
                    TextButton(
                        onClick = onUnpin,
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onAccent),
                        modifier = Modifier
                            .padding(start = spacing.xs)
                            .heightIn(min = NextSetTheme.sizes.minTouchTarget),
                    ) {
                        Text(text = stringResource(R.string.home_unpin), style = NextSetTheme.typography.label)
                    }
                }
            }
            MoreMenu(description = stringResource(R.string.home_top_routine_more, routine.routine.name), actions = menu, tint = colors.onAccent)
        }
        Text(
            text = routine.routine.name,
            style = NextSetTheme.typography.display,
            color = colors.onAccent,
            maxLines = 2,
            autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = NextSetTheme.typography.display.fontSize),
            overflow = TextOverflow.Ellipsis,
        )
        val counts = stringResource(R.string.home_routine_counts, routine.exerciseNames.size, routine.setCount)
        Text(
            text = routine.lastMinutes?.let { stringResource(R.string.home_routine_last_duration, counts, workoutDurationText(it)) } ?: counts,
            style = NextSetTheme.typography.caption,
            color = colors.onAccent,
        )
        val startDescription = stringResource(R.string.home_start_routine_description, routine.routine.name)
        HeroStartButton(
            text = startLabel,
            onClick = onStart,
            modifier = Modifier
                .padding(top = spacing.sm)
                .semantics { contentDescription = startDescription },
        )
    }
}

/** 보라 면 위의 흰 시작 버튼. 동그란 화살표는 별도 누르기 영역이 아니다. */
@Composable
private fun HeroStartButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = NextSetTheme.colors
    Button(onClick, modifier.fillMaxWidth().heightIn(min = NextSetTheme.sizes.buttonHeight),
        shape = NextSetTheme.radius.full,
        colors = ButtonDefaults.buttonColors(containerColor = colors.onAccent, contentColor = colors.ink)) {
        Text(text, style = NextSetTheme.typography.heading, modifier = Modifier.weight(1f))
        Box(Modifier.size(32.dp).background(colors.ink, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_arrow_forward), null, tint = colors.onAccent, modifier = Modifier.size(24.dp))
        }
    }
}

/** 이어서 하기 카드(`NextRoutineCard`의 "진행 중" 상태, HOME-06). */
@Composable
internal fun ResumeCard(
    workout: InProgressWorkoutUi,
    now: Instant,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
    /** 지난 시간이 화면에 보이는지 바뀔 때마다 부른다(#255). */
    onIdleVisible: (Boolean) -> Unit = {},
) {
    val colors = NextSetTheme.colors
    val resumeLabel = stringResource(R.string.home_resume)
    HomeCard(onClick = onResume, onClickLabel = resumeLabel, modifier = modifier) {
        Text(stringResource(R.string.home_resume_label), style = NextSetTheme.typography.label, color = colors.onAccent)
        Text(
            text = workout.routineName ?: stringResource(R.string.workout_empty_title),
            style = NextSetTheme.typography.display,
            color = colors.onAccent,
            maxLines = 2,
            autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = NextSetTheme.typography.display.fontSize),
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(R.string.home_resume_progress, workout.totalSets, workout.completedSets) +
                workout.startedAt?.let { " · " + elapsedText(it, now) }.orEmpty(),
            style = NextSetTheme.typography.caption,
            color = colors.onAccent,
        )
        // 끝내기를 잊었을 수 있다(#255). 면을 누르면 운동 중 화면이 운동 시간을 묻는다.
        workout.idleSince?.let { Duration.between(it, now) }?.takeIf { it >= FORGOTTEN_AFTER }?.let { idle ->
            Text(
                text = stringResource(R.string.home_resume_idle, workoutDurationText(idle.toMinutes())),
                style = NextSetTheme.typography.bodyStrong,
                color = colors.onAccent,
                // 목록을 내려 가려졌으면 보인 것이 아니다.
                modifier = Modifier.onGloballyPositioned { onIdleVisible(it.boundsInWindow().height >= it.size.height) },
            )
            DisposableEffect(Unit) { onDispose { onIdleVisible(false) } }
        }
        HeroStartButton(text = resumeLabel, onClick = onResume, modifier = Modifier.padding(top = NextSetTheme.spacing.sm))
    }
}

@Composable
private fun HomeCard(
    onClick: () -> Unit,
    onClickLabel: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spacing = NextSetTheme.spacing
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(NextSetTheme.radius.hero)
            .background(NextSetTheme.colors.accent)
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) { content() }
}

/** "벤치 프레스, 인클라인 덤벨 프레스 외 3개". 종목이 없으면 null이다. */
@Composable
internal fun exercisePreview(names: List<String>): String? = when {
    names.isEmpty() -> null
    names.size <= PREVIEW_COUNT -> names.joinToString(", ")
    else -> stringResource(R.string.home_exercises_more, names.take(PREVIEW_COUNT).joinToString(", "), names.size - PREVIEW_COUNT)
}

private const val PREVIEW_COUNT = 2
