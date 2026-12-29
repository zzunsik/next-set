package io.github.zzunsik.nextset.ui.update

import androidx.annotation.ArrayRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.theme.NextSetTheme

/**
 * 버전마다 준비한 새 기능 문구(WN-03). [io.github.zzunsik.nextset.domain.rule.WHATS_NEW_VERSIONS]와 짝을 맞춘다.
 * 문구가 없는 버전이면 null이다.
 */
@ArrayRes
fun whatsNewItemsRes(versionName: String): Int? = when (versionName) {
    "0.2.0" -> R.array.whats_new_0_2_0
    "0.2.1" -> R.array.whats_new_0_2_1
    else -> null
}

/**
 * 홈 맨 위의 새 기능 카드(WN-01~WN-04, docs/DESIGN.md "새 기능 카드"). 색 면이 아닌 무채색 카드다.
 * 닫기([onClose])는 그 버전의 카드를 다시 보이지 않게 하고, "자세히 보기"([onMore])는 릴리스 페이지를 연다.
 */
@Composable
fun WhatsNewCard(version: String, items: List<String>, onClose: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(NextSetTheme.radius.card)
            .background(colors.surface)
            .padding(start = spacing.lg, top = spacing.sm, bottom = spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.whats_new_title, version),
                style = NextSetTheme.typography.heading,
                color = colors.text,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(onClick = onClose, modifier = Modifier.size(NextSetTheme.sizes.minTouchTarget)) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.whats_new_close),
                    tint = colors.text2,
                )
            }
        }
        Column(
            modifier = Modifier.padding(end = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            items.forEach { item ->
                Row {
                    Text(text = "•", style = NextSetTheme.typography.body, color = colors.text2, modifier = Modifier.padding(end = spacing.sm))
                    Text(text = item, style = NextSetTheme.typography.body, color = colors.text)
                }
            }
        }
        TextButton(
            onClick = onMore,
            modifier = Modifier
                .align(Alignment.End)
                .padding(end = spacing.xs)
                .heightIn(min = NextSetTheme.sizes.buttonHeight),
        ) {
            Text(text = stringResource(R.string.whats_new_more), style = NextSetTheme.typography.bodyStrong, color = colors.accentText)
        }
    }
}

/** 버전의 문구를 읽어 [WhatsNewCard]를 그린다. 문구가 없는 버전이면 아무것도 그리지 않는다. */
@Composable
fun WhatsNewCardFor(version: String, onClose: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier) {
    val res = whatsNewItemsRes(version) ?: return
    WhatsNewCard(version, stringArrayResource(res).toList(), onClose, onMore, modifier)
}
