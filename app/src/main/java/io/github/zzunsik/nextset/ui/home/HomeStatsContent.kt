package io.github.zzunsik.nextset.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.rule.HomeStats
import io.github.zzunsik.nextset.ui.component.*
import io.github.zzunsik.nextset.ui.history.volumeNumberText
import io.github.zzunsik.nextset.ui.history.volumeText
import io.github.zzunsik.nextset.ui.settings.dateText
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.durationText
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 홈 타일과 주간 볼륨. 모든 누르기는 기록 목록으로 간다. */
@Composable
internal fun HomeStatsContent(stats: HomeStats, today: LocalDate, onOpenHistory: () -> Unit) {
    val spacing = NextSetTheme.spacing
    val weekdays = stringArrayResource(R.array.weekdays_short)
    val days = stats.activeDays.sortedBy { it.value }.joinToString(" · ") { weekdays[it.value - 1] }
    val summary = if (stats.count == 0) stringResource(R.string.home_week_none)
        else stringResource(R.string.home_week_summary, days, stats.count)
    val weekly: @Composable (Modifier) -> Unit = { modifier ->
        StatTile(stringResource(R.string.home_this_week), stats.count.toString(), stringResource(R.string.home_count_unit),
            modifier = modifier, kind = StatTileKind.Progress, onClick = onOpenHistory) {
            Spacer(Modifier.weight(1f))
            WeekDots(stats, today)
        }
    }
    val record: @Composable (Modifier) -> Unit = { modifier ->
        stats.latestRecord?.let { record ->
            val number = when (record.recordType) {
                RecordType.WEIGHT_REPS -> record.value.weight?.toKgText().orEmpty()
                RecordType.REPS -> record.value.reps.toString()
                RecordType.DURATION -> durationText(record.value.durationSeconds ?: 0)
            }
            val unit = when (record.recordType) {
                RecordType.WEIGHT_REPS -> stringResource(R.string.home_record_unit, record.value.reps ?: 0)
                RecordType.REPS -> stringResource(R.string.home_count_unit)
                RecordType.DURATION -> ""
            }
            val date = record.finishedAt.atZone(ZoneId.systemDefault()).toLocalDate()
            val age = ChronoUnit.DAYS.between(date, today)
            val whenText = when (age) {
                0L -> stringResource(R.string.home_record_today)
                1L -> stringResource(R.string.home_record_yesterday)
                in 2L..30L -> stringResource(R.string.home_record_days_ago, age)
                else -> dateText(date, showYear = date.year != today.year)
            }
            StatTile(stringResource(R.string.report_records_title), number, unit, modifier = modifier,
                kind = StatTileKind.Record, onClick = onOpenHistory) {
                Spacer(Modifier.weight(1f))
                Text(stringResource(R.string.home_record_detail, record.exerciseName, whenText), style = NextSetTheme.typography.caption)
            }
        }
    }
    Column(Modifier.padding(horizontal = spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        if (LocalDensity.current.fontScale >= 1.3f || stats.latestRecord == null) {
            weekly(Modifier)
            record(Modifier)
        } else {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                weekly(Modifier.weight(1f).fillMaxHeight())
                record(Modifier.weight(1f).fillMaxHeight())
            }
        }
        GroupedCard(Modifier.clickable(role = Role.Button, onClick = onOpenHistory)) {
            val numbers: @Composable (Modifier) -> Unit = { modifier ->
              Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(stringResource(R.string.home_week_volume), style = NextSetTheme.typography.label, color = NextSetTheme.colors.text2)
                Text(volumeText(stats.volumeGrams), style = NextSetTheme.typography.headline, color = NextSetTheme.colors.text,
                    maxLines = 1, autoSize = TextAutoSize.StepBased(
                        minFontSize = 28.sp,
                        maxFontSize = NextSetTheme.typography.headline.fontSize))
                Text(summary, style = NextSetTheme.typography.caption, color = NextSetTheme.colors.text2)
              }
            }
            val bars: @Composable (Modifier) -> Unit = { modifier ->
                if (stats.volumeGrams > 0 || stats.count == 0) {
                    VolumeBars(stats.dailyVolumeGrams.map { it.toDouble() },
                        stringResource(R.string.home_week_volumes, stats.dailyVolumeGrams.joinToString(", ") { volumeNumberText(it) }),
                        modifier)
                }
            }
            if (LocalDensity.current.fontScale >= 1.3f || volumeNumberText(stats.volumeGrams).length > 7) {
                Column(Modifier.padding(spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                    numbers(Modifier.fillMaxWidth())
                    bars(Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.padding(spacing.lg), horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.Bottom) {
                    numbers(Modifier.weight(1.1f))
                    bars(Modifier.weight(1f))
                }
            }
        }
    }
}

/** 점과 요일을 낭독기에는 한 문장으로 전달한다. 오늘은 겹 동그라미다. */
@Composable
private fun WeekDots(stats: HomeStats, today: LocalDate) {
    val colors = NextSetTheme.colors
    val labels = stringArrayResource(R.array.weekdays_short)
    val active = stats.activeDays.sortedBy { it.value }.joinToString(", ") { labels[it.value - 1] }
    val description = if (active.isEmpty()) stringResource(R.string.home_week_none) else stringResource(R.string.home_week_days, active)
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }) {
        labels.forEachIndexed { index, label ->
            val day = stats.weekStart.plusDays(index.toLong())
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(18.dp).then(if (day == today) Modifier.border(1.dp, colors.goMark, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(12.dp).border(2.dp, colors.goMark, CircleShape)
                        .then(if (day.dayOfWeek in stats.activeDays) Modifier.background(colors.goMark, CircleShape) else Modifier))
                }
                Text(label, style = NextSetTheme.typography.caption, color = colors.onGo)
            }
        }
    }
}
