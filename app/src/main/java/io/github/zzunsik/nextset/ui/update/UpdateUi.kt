package io.github.zzunsik.nextset.ui.update

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.domain.rule.KoreanParticle
import io.github.zzunsik.nextset.domain.rule.particleFor
import io.github.zzunsik.nextset.ui.theme.NextSetTheme

/**
 * 홈 위의 새 버전 안내 줄(UPD-05). 색 면이 아닌 `surface` 줄이다. 누르면 [onClick]으로 확인 대화상자를 연다.
 */
@Composable
fun UpdateNotice(version: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(NextSetTheme.radius.row)
            .background(colors.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = NextSetTheme.sizes.listRowMinHeight)
            .padding(horizontal = spacing.lg, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.CenterVertically),
    ) {
        Text(text = stringResource(R.string.update_notice_title, version, subjectParticle(version)), style = NextSetTheme.typography.bodyStrong, color = colors.text)
        Text(text = stringResource(R.string.update_notice_caption), style = NextSetTheme.typography.caption, color = colors.text2)
    }
}

/**
 * 새 버전을 받으러 갈지 묻는다(UPD-05). 백업을 먼저 내보내라는 문구를 함께 적는다.
 * [onSkip]이 있으면 "이 버전 건너뛰기"를 보인다(홈). 설정의 직접 확인에서는 보이지 않는다.
 */
@Composable
fun UpdateDialog(
    version: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onSkip: (() -> Unit)? = null,
) {
    val colors = NextSetTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { UpdateDialogTitle(version) },
        text = { UpdateDialogText() },
        confirmButton = { UpdateDialogButtons(onOpen = onOpen, onDismiss = onDismiss, onSkip = onSkip) },
        containerColor = colors.surface,
        titleContentColor = colors.text,
        textContentColor = colors.text,
    )
}

/** 대화상자의 제목. 대화상자는 창이 따로 떠서 테스트가 이 조각들을 따로 그려 접근성을 검사한다. */
@Composable
internal fun UpdateDialogTitle(version: String) {
    Text(text = stringResource(R.string.update_dialog_title, version), style = NextSetTheme.typography.heading, color = NextSetTheme.colors.text)
}

@Composable
internal fun UpdateDialogText() {
    Text(text = stringResource(R.string.update_dialog_text), style = NextSetTheme.typography.body, color = NextSetTheme.colors.text)
}

/** 버튼을 한 열로 놓는다. 글자를 키워도 버튼 문구가 눌리지 않는다. */
@Composable
internal fun UpdateDialogButtons(onOpen: () -> Unit, onDismiss: () -> Unit, onSkip: (() -> Unit)?) {
    Column(horizontalAlignment = Alignment.End) {
        DialogButton(stringResource(R.string.update_dialog_open), onOpen)
        if (onSkip != null) DialogButton(stringResource(R.string.update_dialog_skip), onSkip)
        DialogButton(stringResource(R.string.update_dialog_close), onDismiss)
    }
}

/** 버전 뒤의 이/가. 버전은 숫자로 끝나 늘 정해진다. */
fun subjectParticle(version: String): String = particleFor(version, KoreanParticle.SUBJECT) ?: KoreanParticle.SUBJECT.afterFinal

@Composable
private fun DialogButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight)) {
        Text(text = text, style = NextSetTheme.typography.label)
    }
}

/**
 * 그 버전의 릴리스 페이지를 기기의 브라우저로 연다(UPD-05). 열 앱이 없으면 false다.
 * 앱은 내려받거나 설치하지 않는다. 설치는 사용자가 브라우저에서 한다.
 */
@Composable
fun rememberReleasePageOpener(): (String) -> Boolean {
    val uriHandler = LocalUriHandler.current
    val template = stringResource(R.string.update_release_url)
    return remember(uriHandler, template) {
        { version ->
            try {
                uriHandler.openUri(String.format(template, version))
                true
            } catch (_: IllegalArgumentException) {
                false
            }
        }
    }
}
