package io.github.zzunsik.nextset.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.zzunsik.nextset.ui.theme.NextSetTheme

/**
 * 추이 그래프 `TrendChart`(docs/DESIGN.md "추이 그래프", HIST-11). 기록마다의 값을 순서대로 이은 꺾은선이다.
 * 가로 간격은 날짜가 아니라 순서로 똑같이 나눈다. 격자선과 눈금, 점마다의 값 라벨은 두지 않는다.
 *
 * @param values 오래된 것부터의 값. 비어 있으면 아무것도 그리지 않는다.
 * @param label 기록 방식에 따른 라벨("최고 무게 흐름").
 * @param change 첫 점과 마지막 점의 차이("+10kg", "그대로"). 점이 하나면 쓰지 않는다.
 * @param maxText 그래프 위에 적는 최댓값, [minText] 그래프 아래에 적는 최솟값, [firstDate]·[lastDate] 첫 점과 마지막 점의 날짜.
 * @param singleText 점이 하나일 때 그래프 아래에 적는 문구.
 * @param description 화면 낭독기에 읽힐 문장. 그래프 전체가 묶음 하나다.
 */
@Composable
fun TrendChart(
    values: List<Int>,
    label: String,
    change: String,
    maxText: String,
    minText: String,
    firstDate: String,
    lastDate: String,
    singleText: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    if (values.isEmpty()) return
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    val single = values.size == 1
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(NextSetTheme.radius.card)
            .background(colors.surface)
            .padding(spacing.lg)
            .clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, style = NextSetTheme.typography.label, color = colors.text2, modifier = Modifier.weight(1f))
            if (!single) Text(text = change, style = NextSetTheme.typography.label, color = colors.text)
        }
        // 값 라벨은 그래프 위와 아래의 줄에 두어 선과 겹치지 않게 한다.
        if (!single) Text(text = maxText, style = NextSetTheme.typography.caption, color = colors.text3)
        Box(Modifier.fillMaxWidth().height(CHART_HEIGHT)) {
            val line = colors.text
            val last = colors.go
            Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                val min = values.min()
                val max = values.max()
                fun x(i: Int) = if (single) size.width / 2 else size.width * i / (values.size - 1)
                fun y(v: Int) = if (max == min) size.height / 2 else size.height * (1f - (v - min).toFloat() / (max - min))
                val points = values.mapIndexed { i, v -> Offset(x(i), y(v)) }
                if (points.size > 1) {
                    val path = Path().apply {
                        moveTo(points[0].x, points[0].y)
                        points.drop(1).forEach { lineTo(it.x, it.y) }
                    }
                    drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                points.dropLast(1).forEach { drawCircle(line, radius = 3.dp.toPx(), center = it) }
                drawCircle(last, radius = 5.dp.toPx(), center = points.last())
                drawCircle(line, radius = 5.dp.toPx(), center = points.last(), style = Stroke(width = 2.dp.toPx()))
            }
        }
        if (!single) Text(text = minText, style = NextSetTheme.typography.caption, color = colors.text3)
        if (single) {
            Text(text = singleText, style = NextSetTheme.typography.caption, color = colors.text2)
        } else {
            Row {
                Text(text = firstDate, style = NextSetTheme.typography.caption, color = colors.text3, modifier = Modifier.weight(1f))
                Text(text = lastDate, style = NextSetTheme.typography.caption, color = colors.text3)
            }
        }
    }
}

/** 선을 그리는 영역의 높이. 값 라벨 줄은 따로다. */
private val CHART_HEIGHT = 120.dp
