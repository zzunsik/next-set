package io.github.zzunsik.nextset.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.component.PrimaryButton
import io.github.zzunsik.nextset.ui.settings.dateText
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.elapsedText
import io.github.zzunsik.nextset.ui.workout.workoutDurationText
import java.time.Instant
import java.time.LocalDate

/** 더보기 메뉴의 항목 하나. */
internal data class MenuAction(val label: String, val onClick: () -> Unit)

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
internal fun ResumeCard(workout: InProgressWorkoutUi, now: Instant, onResume: () -> Unit, modifier: Modifier = Modifier) {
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

/**
 * 루틴 목록 행(docs/DESIGN.md `RoutineRow`, HOME-04). 행을 누르면 바로 시작한다.
 * 이름(`body` SemiBold), 보조 줄(`caption`, `text2`), 시작 표시(`accent`), 더보기 버튼.
 */
@Composable
internal fun RoutineRow(
    routine: HomeRoutineUi,
    today: LocalDate,
    onStart: () -> Unit,
    menu: List<MenuAction>,
    modifier: Modifier = Modifier,
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(NextSetTheme.radius.row)
            .background(colors.surface)
            .heightIn(min = NextSetTheme.sizes.listRowMinHeight)
            .clickable(onClickLabel = stringResource(R.string.home_start), onClick = onStart)
            .padding(start = spacing.lg, end = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text((routine.routine.position + 1).toString().padStart(2, '0'), style = NextSetTheme.typography.numeralRow, color = colors.text3)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Text(
                text = routine.routine.name,
                style = NextSetTheme.typography.bodyStrong,
                color = colors.text,
            )
            Text(text = routineRowDetail(routine, today), style = NextSetTheme.typography.caption, color = colors.text2)
        }
        IconButton(onClick = onStart, modifier = Modifier.size(NextSetTheme.sizes.minTouchTarget)) {
            Box(Modifier.size(44.dp).background(colors.accent, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_play_arrow), stringResource(R.string.home_start_routine_description, routine.routine.name), tint = colors.onAccent)
            }
        }
        MoreMenu(description = stringResource(R.string.home_routine_more, routine.routine.name), actions = menu)
    }
}

/** 오른쪽 위의 더보기 버튼과 메뉴. 누르는 영역은 48dp다(NF-10). */
@Composable
private fun MoreMenu(description: String, actions: List<MenuAction>, tint: Color = NextSetTheme.colors.text2) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(NextSetTheme.sizes.minTouchTarget)) {
            Icon(
                painter = painterResource(R.drawable.ic_more_vert),
                contentDescription = description,
                tint = tint,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(text = action.label, style = NextSetTheme.typography.body) },
                    onClick = {
                        expanded = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

/** "벤치 프레스, 인클라인 덤벨 프레스 외 3개". 종목이 없으면 null이다. */
@Composable
internal fun exercisePreview(names: List<String>): String? = when {
    names.isEmpty() -> null
    names.size <= PREVIEW_COUNT -> names.joinToString(", ")
    else -> stringResource(R.string.home_exercises_more, names.take(PREVIEW_COUNT).joinToString(", "), names.size - PREVIEW_COUNT)
}

/** "종목 5개 · 지난번 11월 12일 (목)". 한 적이 없으면 종목 수만 적는다. */
@Composable
private fun routineRowDetail(routine: HomeRoutineUi, today: LocalDate): String {
    val count = stringResource(R.string.home_exercise_count, routine.exerciseNames.size)
    val last = routine.lastDoneOn ?: return count
    return stringResource(
        R.string.home_row_detail,
        count,
        stringResource(R.string.home_last_done, dateText(last, showYear = last.year != today.year)),
    )
}

private const val PREVIEW_COUNT = 2
