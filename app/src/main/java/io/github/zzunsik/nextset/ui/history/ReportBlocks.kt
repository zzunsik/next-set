package io.github.zzunsik.nextset.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.model.RecordType
import io.github.zzunsik.nextset.domain.model.SetValue
import io.github.zzunsik.nextset.domain.rule.PreviousRecordValue
import io.github.zzunsik.nextset.ui.component.GroupedCard
import io.github.zzunsik.nextset.ui.component.HorizontalVolumeBar
import io.github.zzunsik.nextset.ui.component.TextInputField
import io.github.zzunsik.nextset.ui.component.VolumeBars
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import io.github.zzunsik.nextset.ui.workout.durationText

/** 2열을 한 열로 내리는 글자 크기 배율(docs/DESIGN.md "타이포"). */
private const val ONE_COLUMN_FONT_SCALE = 1.3f

/** 운동 요약과 기록 목록의 숫자 타일 최소 높이(docs/DESIGN.md "간격, 모서리, 누르는 영역"). */
private val REPORT_TILE_MIN_HEIGHT = 136.dp

/** 대표 숫자가 칸에 들어가지 않을 때 줄어드는 하한(docs/DESIGN.md "타이포"). */
private val NUMBER_MIN_SIZE = 28.sp

@Composable
private fun oneColumn(): Boolean = LocalDensity.current.fontScale >= ONE_COLUMN_FONT_SCALE

/**
 * 숫자는 [numberStyle]로, 단위는 `heading` 크기로 붙인 글자(docs/DESIGN.md "타이포": 숫자는 크게, 단위는 작게).
 * 단위 크기를 숫자에 대한 비율(em)로 적어 자동 크기로 숫자가 줄면 단위도 같이 준다.
 */
@Composable
private fun numberWithUnits(parts: List<Pair<String, Boolean>>, numberStyle: TextStyle): AnnotatedString {
    val unit = SpanStyle(fontSize = (NextSetTheme.typography.heading.fontSize.value / numberStyle.fontSize.value).em)
    return buildAnnotatedString {
        parts.forEach { (text, isUnit) -> if (isUnit) withStyle(unit) { append(text) } else append(text) }
    }
}

/** 최고 기록 면의 값. "65kg × 5", "12회", "1:00". 좁은 자리의 표기라 무게와 횟수의 횟수 단위는 뗀다. */
@Composable
internal fun recordValueText(type: RecordType, value: SetValue, style: TextStyle): AnnotatedString {
    val kg = stringResource(R.string.unit_kg)
    val reps = stringResource(R.string.unit_reps)
    val times = stringResource(R.string.unit_times)
    val parts = when (type) {
        RecordType.WEIGHT_REPS -> listOf(
            value.weight?.toKgText().orEmpty() to false,
            kg to true,
            " $times ${value.reps ?: 0}" to false,
        )
        RecordType.REPS -> listOf((value.reps ?: 0).toString() to false, reps to true)
        RecordType.DURATION -> listOf(durationText(value.durationSeconds ?: 0) to false)
    }
    return numberWithUnits(parts, style)
}

@Composable
private fun previousText(previous: PreviousRecordValue): String = when (previous) {
    is PreviousRecordValue.Kg -> stringResource(R.string.report_volume_value, previous.weight.toKgText())
    is PreviousRecordValue.Reps -> stringResource(R.string.set_value_reps, previous.reps.toString())
    is PreviousRecordValue.Duration -> durationText(previous.seconds)
}

/**
 * 최고 기록 면(docs/DESIGN.md "운동 요약", HIST-03, HIST-07). `record` 바탕, 글자 `ink`, 모서리 `radius.hero`.
 * 머리 "최고 기록 2개"와 트로피, 기록마다 값과 "벤치 프레스 · 이전 62.5kg". 기록이 하나면 값은 `numeralHero`,
 * 둘 이상이면 `display`로 2열이다(글자 크기 배율 1.3 이상이면 한 열). 최고 기록이 없으면 면을 보이지 않는다.
 */
internal fun LazyListScope.reportRecordPanel(report: WorkoutReportUi) {
    if (report.records.isEmpty()) return
    item(key = "record-panel") {
        val colors = NextSetTheme.colors
        val spacing = NextSetTheme.spacing
        Column(
            modifier = Modifier
                .padding(horizontal = spacing.lg, vertical = spacing.sm)
                .fillMaxWidth()
                .clip(NextSetTheme.radius.hero)
                .background(colors.record)
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.semantics(mergeDescendants = true) { heading() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Icon(painterResource(R.drawable.ic_trophy), contentDescription = null, tint = colors.ink, modifier = Modifier.size(16.dp))
                Text(
                    text = stringResource(R.string.report_records_count, report.records.size),
                    style = NextSetTheme.typography.label,
                    color = colors.ink,
                )
            }
            val single = report.records.size == 1
            val style = if (single) NextSetTheme.typography.numeralHero else NextSetTheme.typography.display
            val rows = if (single || oneColumn()) report.records.map { listOf(it) } else report.records.chunked(2)
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                    row.forEach { record -> RecordEntry(record, style, Modifier.weight(1f)) }
                    // 홀수 개일 때 마지막 줄의 빈 칸. 왼쪽 기록의 폭을 2열과 같게 둔다.
                    if (row.size == 1 && rows.size > 1 && !oneColumn()) Row(Modifier.weight(1f)) {}
                }
            }
        }
    }
}

@Composable
private fun RecordEntry(record: ReportRecordUi, style: TextStyle, modifier: Modifier) {
    val ink = NextSetTheme.colors.ink
    Column(modifier = modifier.semantics(mergeDescendants = true) {}) {
        Text(
            text = recordValueText(record.recordType, record.value, style),
            style = style,
            color = ink,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = NUMBER_MIN_SIZE, maxFontSize = style.fontSize),
        )
        val detail = record.previous?.let { stringResource(R.string.report_record_previous, record.exerciseName, previousText(it)) }
            ?: record.exerciseName
        Text(text = detail, style = NextSetTheme.typography.caption, color = ink)
    }
}

/**
 * 볼륨 타일(진행 색)과 최근 다섯 번 타일(무채색), 종목별 볼륨 카드(docs/DESIGN.md "운동 요약", HIST-02, HIST-08).
 * 볼륨이 0이면 모두 보이지 않는다. 최근 다섯 번이 없으면(빈 운동, 같은 루틴의 앞선 기록 없음) 볼륨 타일이 한 줄을 쓴다.
 * 요약의 타일은 누르는 요소가 아니다.
 */
internal fun LazyListScope.reportVolumes(report: WorkoutReportUi) {
    if (report.stats.volumeGrams <= 0) return
    item(key = "volume-tiles") {
        val spacing = NextSetTheme.spacing
        val volume: @Composable (Modifier) -> Unit = { modifier -> VolumeTile(report, modifier) }
        val recent: @Composable (Modifier) -> Unit = { modifier -> RecentVolumesTile(report.recentVolumesGrams, modifier) }
        val hasRecent = report.recentVolumesGrams.isNotEmpty()
        Column(
            modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            if (!hasRecent || oneColumn()) {
                volume(Modifier)
                if (hasRecent) recent(Modifier)
            } else {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                    volume(Modifier.weight(1f).fillMaxHeight())
                    recent(Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
    if (report.exerciseVolumes.isNotEmpty()) {
        item(key = "exercise-volumes") { ExerciseVolumesCard(report) }
    }
}

@Composable
private fun ReportTile(
    label: String,
    background: Color,
    labelColor: Color,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(NextSetTheme.radius.card)
            .background(background)
            .heightIn(min = REPORT_TILE_MIN_HEIGHT)
            .padding(NextSetTheme.spacing.lg)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(NextSetTheme.spacing.sm),
    ) {
        Text(text = label, style = NextSetTheme.typography.label, color = labelColor)
        content()
    }
}

/** 볼륨 타일. 숫자 "4,820kg"(`display`), 보조 줄 "지난번보다 +345kg". 견줄 기록이 없으면 보조 줄을 비운다. */
@Composable
private fun VolumeTile(report: WorkoutReportUi, modifier: Modifier) {
    val colors = NextSetTheme.colors
    val style = NextSetTheme.typography.display
    ReportTile(stringResource(R.string.report_volume), colors.go, colors.onGo, modifier) {
        Text(
            text = numberWithUnits(
                listOf(volumeNumberText(report.stats.volumeGrams) to false, stringResource(R.string.unit_kg) to true),
                style,
            ),
            style = style,
            color = colors.onGo,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = NUMBER_MIN_SIZE, maxFontSize = style.fontSize),
        )
        report.volumeDeltaGrams?.let { delta ->
            Text(text = volumeDeltaText(delta), style = NextSetTheme.typography.caption, color = colors.onGo)
        }
    }
}

/** 최근 다섯 번 타일. 세로 막대 다섯, 맨 오른쪽이 이번 운동이고 이번만 진행 색이다. */
@Composable
private fun RecentVolumesTile(volumes: List<Long>, modifier: Modifier) {
    val colors = NextSetTheme.colors
    val kg = stringResource(R.string.unit_kg)
    val description = stringResource(
        R.string.report_recent_volumes_description,
        volumes.size,
        volumes.joinToString(", ") { volumeNumberText(it) + kg },
    )
    ReportTile(stringResource(R.string.report_recent_volumes), colors.surface, colors.text2, modifier) {
        VolumeBars(
            values = volumes.map { it.toDouble() },
            description = description,
            modifier = Modifier.fillMaxWidth(),
            highlightedIndex = volumes.lastIndex,
        )
    }
}

/** 종목별 볼륨 카드(무채색). 종목마다 가로 막대와 값. 가장 큰 종목이 막대를 다 채운다. */
@Composable
private fun ExerciseVolumesCard(report: WorkoutReportUi) {
    val spacing = NextSetTheme.spacing
    val maximum = report.exerciseVolumes.maxOf { it.volumeGrams }.toDouble()
    GroupedCard(Modifier.padding(horizontal = spacing.lg, vertical = spacing.sm)) {
        Column(Modifier.padding(spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            Text(
                text = stringResource(R.string.report_exercise_volumes),
                style = NextSetTheme.typography.label,
                color = NextSetTheme.colors.text2,
            )
            report.exerciseVolumes.forEach { volume ->
                HorizontalVolumeBar(
                    label = volume.name,
                    value = volume.volumeGrams.toDouble(),
                    maximum = maximum,
                    valueText = volumeText(volume.volumeGrams),
                )
            }
        }
    }
}

/**
 * 운동 메모 행(docs/DESIGN.md "운동 요약" 7번, LOG-11). 메모가 없으면 "운동 메모 남기기"와 더하기 아이콘,
 * 있으면 메모 글을 보인다. 누르면 입력 칸이 열리고 글자를 칠 때마다 저장한다(NF-09).
 */
internal fun LazyListScope.noteRow(noteText: String, onNoteChange: (String) -> Unit) {
    item(key = "note") {
        val spacing = NextSetTheme.spacing
        var open by rememberSaveable { mutableStateOf(false) }
        Column(Modifier.padding(horizontal = spacing.lg, vertical = spacing.md)) {
            if (open) {
                val focus = remember { FocusRequester() }
                TextInputField(
                    value = noteText,
                    onValueChange = onNoteChange,
                    placeholder = stringResource(R.string.report_note_title),
                    modifier = Modifier.focusRequester(focus),
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            } else {
                NoteRowBody(noteText, onClick = { open = true })
            }
        }
    }
}

/** 읽기 전용의 운동 메모 행. 메모가 없으면 보이지 않는다. */
internal fun LazyListScope.noteRowReadOnly(note: String?) {
    if (note.isNullOrBlank()) return
    item(key = "note") {
        Column(Modifier.padding(horizontal = NextSetTheme.spacing.lg, vertical = NextSetTheme.spacing.md)) {
            NoteRowBody(note, onClick = null)
        }
    }
}

@Composable
private fun NoteRowBody(note: String, onClick: (() -> Unit)?) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    val empty = note.isBlank()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(NextSetTheme.radius.row)
            .background(colors.surface)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = NextSetTheme.sizes.listRowMinHeight)
            .padding(horizontal = spacing.lg, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        if (empty) {
            Icon(
                painterResource(R.drawable.ic_add),
                contentDescription = null,
                tint = colors.accentText,
                modifier = Modifier.size(NextSetTheme.sizes.icon),
            )
            Text(
                text = stringResource(R.string.report_note_add),
                style = NextSetTheme.typography.bodyStrong,
                color = colors.accentText,
            )
        } else {
            Column(Modifier.weight(1f)) {
                Text(text = stringResource(R.string.report_note_title), style = NextSetTheme.typography.label, color = colors.text2)
                Text(text = note, style = NextSetTheme.typography.body, color = colors.text)
            }
        }
    }
}
