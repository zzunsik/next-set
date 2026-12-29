package io.github.zzunsik.nextset.ui.routine

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.zzunsik.nextset.R
import io.github.zzunsik.nextset.ui.component.PrimaryButton
import io.github.zzunsik.nextset.ui.home.HomeRoutineUi
import io.github.zzunsik.nextset.ui.settings.dateText
import io.github.zzunsik.nextset.ui.theme.NextSetTheme
import java.time.LocalDate

// 홈의 "내 루틴"과 루틴 화면이 함께 쓰는 부품(#212).

/** 더보기 메뉴의 항목 하나. */
internal data class MenuAction(val label: String, val onClick: () -> Unit)

/**
 * 루틴 목록 행(docs/DESIGN.md `RoutineRow`, HOME-04, RTN-06).
 * 순번(`numeralRow`), 이름(`bodyStrong`), 보조 줄(`caption`, `text2`), 시작 표시(`accent`), 더보기 버튼.
 *
 * @param onClick 행을 누르면 할 일. [onClickLabel]은 화면 낭독기가 읽는 동작 이름이다.
 * @param onStart 시작 버튼. null이면 버튼이 없다(루틴 화면).
 * @param topLabel 맨 위 루틴이면 보조 줄 앞에 붙일 말("다음 루틴", "직접 고름"). 아니면 null이다.
 */
@Composable
internal fun RoutineRow(
    routine: HomeRoutineUi,
    today: LocalDate,
    onClick: () -> Unit,
    onClickLabel: String,
    menu: List<MenuAction>,
    modifier: Modifier = Modifier,
    onStart: (() -> Unit)? = null,
    topLabel: String? = null,
) {
    val colors = NextSetTheme.colors
    val spacing = NextSetTheme.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(NextSetTheme.radius.row)
            .background(colors.surface)
            .heightIn(min = NextSetTheme.sizes.listRowMinHeight)
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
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
            val detail = routineRowDetail(routine, today)
            Text(
                text = topLabel?.let { stringResource(R.string.home_row_detail, it, detail) } ?: detail,
                style = NextSetTheme.typography.caption,
                color = colors.text2,
            )
        }
        if (onStart != null) {
            IconButton(onClick = onStart, modifier = Modifier.size(NextSetTheme.sizes.minTouchTarget)) {
                Box(Modifier.size(44.dp).background(colors.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_play_arrow), stringResource(R.string.home_start_routine_description, routine.routine.name), tint = colors.onAccent)
                }
            }
        }
        MoreMenu(description = stringResource(R.string.home_routine_more, routine.routine.name), actions = menu)
    }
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

/** 더보기 버튼과 메뉴. 누르는 영역은 48dp다(NF-10). */
@Composable
internal fun MoreMenu(description: String, actions: List<MenuAction>, tint: Color = NextSetTheme.colors.text2) {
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

/** 제목과 글자 버튼. 큰 글자(1.3배 이상)에서는 두 줄로 나눠 버튼을 읽을 폭을 확보한다(#119). */
@Composable
internal fun RoutineListHeader(
    title: String,
    titleStyle: TextStyle,
    modifier: Modifier = Modifier,
    buttons: @Composable () -> Unit,
) {
    val large = LocalDensity.current.fontScale >= 1.3f
    val titleText: @Composable (Modifier) -> Unit = {
        Text(text = title, style = titleStyle, color = NextSetTheme.colors.text, modifier = it.semantics { heading() })
    }
    Column(modifier.fillMaxWidth()) {
        if (large) titleText(Modifier)
        // 버튼이 없는 빈 상태에서도 한 줄 머리의 높이가 같다.
        val row = if (large) Modifier else Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight)
        Row(row.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!large) titleText(Modifier.weight(1f))
            buttons()
        }
    }
}

/** [RoutineListHeader]의 글자 버튼. */
@Composable
internal fun RoutineListButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
        shape = NextSetTheme.radius.full,
    ) {
        Text(text = text, style = NextSetTheme.typography.label)
    }
}

/** 루틴이 없을 때. 한 문장과 버튼 하나(docs/DESIGN.md "문구"의 빈 상태). */
@Composable
internal fun NoRoutines(onCreate: () -> Unit) {
    val spacing = NextSetTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.home_empty),
            style = NextSetTheme.typography.body,
            color = NextSetTheme.colors.text2,
            textAlign = TextAlign.Center,
        )
        PrimaryButton(text = stringResource(R.string.routine_create), onClick = onCreate)
    }
}

/** 루틴 지우기 확인(RTN-01). */
@Composable
internal fun DeleteRoutineDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val colors = NextSetTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text = stringResource(R.string.routine_delete_confirm), style = NextSetTheme.typography.body) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
            ) {
                Text(text = stringResource(R.string.action_delete), style = NextSetTheme.typography.label)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = NextSetTheme.sizes.buttonHeight),
            ) {
                Text(text = stringResource(R.string.action_cancel), style = NextSetTheme.typography.label)
            }
        },
        containerColor = colors.surface,
        textContentColor = colors.text,
    )
}

/** 방금 만든 루틴과, 루틴 편집에서 돌아와 목록에 보일 루틴(#211). */
@Stable
internal class NewRoutineReveal(created: MutableState<Long?>, private val isFinishing: () -> Boolean = { false }) {
    private var createdId by created

    /** 목록에서 보이는 자리까지 움직일 루틴. 없으면 null이다. */
    var routineId by mutableStateOf<Long?>(null)
        private set

    /** 이 화면이 사라졌다. 화면을 다시 만들면(회전 등) 새 화면이 새로 만든 객체를 쓴다. */
    private var gone = false

    /**
     * 방금 만든 루틴의 편집을 [open]으로 연다. 열었으면 true다.
     * 저장하는 사이 화면이 사라졌으면 열지 않는다. [open]이 사라진 화면의 뒤로 가기 스택을 쥐고 있어, 편집이 보이지 않는데도 연 것이 된다(#223).
     * 액티비티가 끝나는 중이어도 열지 않는다. 화면은 아직 있지만 연 편집이 액티비티와 함께 사라져 빈 루틴이 남는다(#233).
     *
     * 새 루틴은 식별자를 받기 전에 목록에 먼저 나올 수 있다. 그 사이 사용자가 그 행으로 연 편집이 있으면([isOpen]) 연 것으로 본다.
     * 아니면 사용자가 쓰고 있는 루틴을 버리게 된다(#233).
     */
    fun open(routineId: Long, isOpen: (Long) -> Boolean, open: () -> Boolean): Boolean {
        if (isOpen(routineId)) return true
        if (gone || isFinishing() || !open()) return false
        createdId = routineId
        return true
    }

    fun onGone() {
        gone = true
    }

    /** 새 루틴을 만들고 돌아왔다. 버리지 않고 남은 루틴이면 그 행을 보인다. */
    suspend fun onReturned(exists: suspend (Long) -> Boolean) {
        val created = createdId ?: return
        createdId = null
        if (exists(created)) routineId = created
    }

    fun onRevealed() {
        routineId = null
    }
}

/** [exists]는 루틴이 저장소에 남아 있는지 본다. 만든 루틴은 루틴 편집에 다녀오는 동안(프로세스가 다시 만들어져도) 남아야 해서 저장한다. */
@Composable
internal fun rememberNewRoutineReveal(exists: suspend (Long) -> Boolean): NewRoutineReveal {
    val created = rememberSaveable { mutableStateOf<Long?>(null) }
    val activity = LocalActivity.current
    val reveal = remember(created) { NewRoutineReveal(created) { activity?.isFinishing == true } }
    val currentExists by rememberUpdatedState(exists)
    LaunchedEffect(reveal) { reveal.onReturned(currentExists) }
    DisposableEffect(reveal) { onDispose { reveal.onGone() } }
    return reveal
}

/**
 * "새 루틴"을 누른 때부터 돌아올 때까지 앞 화면이 그릴 값(#244). 편집을 열기 전에 루틴을 저장하므로, 전환이 끝날 때까지 보이는
 * 앞 화면이 저장소를 그대로 따라가면 만드는 중인 루틴이 잠깐 나타난다. 저장소의 Flow는 식별자를 돌려받기 전에 새 루틴을 내보낼 수
 * 있어, 식별자로 거르지 않고 누른 순간에 보이던 값을 통째로 붙든다. 값 하나를 통째로 붙들어 그 안의 조합이 어긋나지 않는다(#97).
 *
 * 화면이 그려진 동안만 있고 저장하지 않는다. 전환이 끝나거나 회전하면 사라지고, 돌아온 화면은 첫 프레임부터 지금 값을 그린다.
 */
@Stable
internal class FrontScreenHold<S : Any> {
    /** 붙들고 있는 값. 없으면 null이다. */
    var held by mutableStateOf<S?>(null)
        private set

    /** 저장이 끝난 루틴. 편집을 열지 못했어도 적는다. 저장 중이면 null이다. */
    var createdId by mutableStateOf<Long?>(null)
        private set

    /**
     * [shown]을 붙들고 [create]로 루틴을 만든다. 만든 루틴의 편집은 [open]으로 연다.
     * [create]가 누르기를 받지 않았으면(#103) 누르기 전과 같다.
     */
    fun create(shown: S, create: (onCreated: (Long) -> Boolean) -> Boolean, open: (Long) -> Boolean) {
        val heldBefore = held
        val createdBefore = createdId
        held = heldBefore ?: shown
        createdId = null
        val accepted = create { id -> open(id).also { createdId = id } }
        if (!accepted) {
            held = heldBefore
            createdId = createdBefore
        }
    }

    /** [routineId]를 만들고 돌아왔다. 그 사이 다시 눌렀으면 놓지 않는다. */
    fun release(routineId: Long) {
        if (createdId != routineId) return
        held = null
        createdId = null
    }
}

/**
 * 전환이 끝나기 전에 돌아오면 앞 화면이 사라진 적이 없어, 앞 화면이 스택의 맨 위로 돌아온 것([isOnTop])을 보고 놓는다.
 * 빈 루틴은 돌아온 뒤에 버리기도 하므로([awaitEdits], [exists]) 버리기가 끝난 뒤에 놓는다. 남은 루틴이면 [reveal]로 그 행을 보인다.
 */
@Composable
internal fun <S : Any> rememberFrontScreenHold(
    reveal: NewRoutineReveal,
    isOnTop: () -> Boolean,
    awaitEdits: suspend () -> Unit,
    exists: suspend (Long) -> Boolean,
): FrontScreenHold<S> {
    val hold = remember { FrontScreenHold<S>() }
    val createdId = hold.createdId
    val onTop = isOnTop()
    LaunchedEffect(hold, createdId, onTop) {
        if (createdId == null || !onTop) return@LaunchedEffect
        awaitEdits()
        val kept = exists(createdId)
        reveal.onReturned { kept }
        hold.release(createdId)
    }
    return hold
}

/**
 * [routineId]의 행이 다 보이지 않으면 보이는 자리까지 목록을 움직인다.
 * [index]는 목록에서 그 행의 자리다. 아직 목록에 없어 null이면 들어올 때까지 기다린다.
 */
@Composable
internal fun RevealRoutine(routineId: Long?, index: Int?, listState: LazyListState, onRevealed: () -> Unit) {
    if (routineId == null || index == null) return
    val currentIndex by rememberUpdatedState(index)
    val currentOnRevealed by rememberUpdatedState(onRevealed)
    LaunchedEffect(routineId) {
        // 돌아온 첫 프레임에는 아직 배치가 없다. 배치된 뒤에 보이는지 잰다.
        withFrameNanos {}
        withFrameNanos {}
        val visible = listState.layoutInfo.visibleItemsInfo.any { item ->
            item.index == currentIndex && item.offset >= 0 && item.offset + item.size <= listState.layoutInfo.viewportEndOffset
        }
        if (!visible) listState.animateScrollToItem(currentIndex)
        currentOnRevealed()
    }
}
