package io.github.gloriouslegacy.ytdownloader.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.common.ExpandableReason
import io.github.gloriouslegacy.ytdownloader.ui.resolve

private val Gutter = 16.dp
private val RowPadding = 12.dp
private val IconSize = 24.dp

/** 기록 행 1개와 행 메뉴(F8·F19). 사유·저장 위치는 메뉴 버튼 아래까지 넓게 쓴다. 행 id 는 종류별 대표 id(prototype/history.html). */
@Composable
fun HistoryRow(
    row: HistoryRowUi,
    menuOpen: Boolean,
    onAction: (HistoryAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val failed = row.failure != null
    Column(
        modifier
            .fillMaxWidth()
            .testTag(rowTag(row.kind))
            .clickable { onAction(HistoryAction.Open(row.id)) }
            .padding(bottom = RowPadding),
    ) {
        Row(Modifier.padding(start = Gutter, end = 4.dp)) {
            Icon(
                painterResource(if (failed) R.drawable.ic_failed else R.drawable.ic_done),
                null,
                Modifier.padding(top = RowPadding).size(IconSize),
                tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f).padding(start = Gutter, top = RowPadding)) {
                Text(
                    row.title,
                    Modifier.testTag("history-title"),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    style = MaterialTheme.typography.bodyLarge,
                )
                MetaLine(row)
            }
            RowMenu(row, menuOpen, onAction)
        }
        Detail(row, Modifier.padding(start = Gutter + IconSize + Gutter, top = 4.dp, end = Gutter))
    }
}

private fun rowTag(kind: HistoryRowKind): String =
    when (kind) {
        HistoryRowKind.Success -> "history-row-success"
        HistoryRowKind.Playlist -> "history-row-playlist"
        HistoryRowKind.Failed -> "history-row-failed"
        HistoryRowKind.Missing -> "history-row-missing"
    }

/** 결과·포맷·(재생목록)·시각. 폭이 모자라면 다음 줄로 넘어간다. */
@Composable
private fun MetaLine(row: HistoryRowUi) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodyMedium
    FlowRow(
        Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.failure == null) {
            Text(stringResource(R.string.history_result_success), Modifier.testTag("history-result"), color = muted, style = style)
        } else {
            Text(
                stringResource(R.string.queue_failed),
                Modifier.testTag("history-result"),
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Medium,
                style = style,
            )
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, contentColor = muted, shape = MaterialTheme.shapes.small) {
            Text(
                stringResource(Texts.format(row.format)),
                Modifier.testTag("history-format").padding(horizontal = 8.dp),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        if (row.kind == HistoryRowKind.Playlist) Text(stringResource(R.string.queue_playlist), color = muted, style = style)
        Text(row.time, Modifier.testTag("history-time"), color = muted, style = style.copy(fontFeatureSettings = "tnum"))
    }
}

/** 실패는 F5 사유 문구, 성공은 (파일 없음 +) 저장 위치. */
@Composable
private fun Detail(
    row: HistoryRowUi,
    modifier: Modifier,
) {
    Column(modifier) {
        row.failure?.let { ExpandableReason(Texts.reason(it).resolve(), textModifier = Modifier.testTag("history-failed-reason")) }
        if (row.kind == HistoryRowKind.Missing) {
            Text(
                stringResource(R.string.history_missing),
                Modifier.testTag("history-missing-label"),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        row.location?.let {
            Text(
                it,
                Modifier.testTag("history-location"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun RowMenu(
    row: HistoryRowUi,
    menuOpen: Boolean,
    onAction: (HistoryAction) -> Unit,
) {
    Box {
        IconButton({ onAction(HistoryAction.ShowMenu(row.id)) }, Modifier.testTag("btn-history-menu")) {
            Icon(
                painterResource(R.drawable.ic_more),
                stringResource(R.string.history_menu),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { onAction(HistoryAction.HideMenu) },
            modifier = Modifier.windowTag("history-menu"),
        ) {
            row.menu.forEach { item ->
                val (tag, text, action) =
                    when (item) {
                        HistoryMenuItem.Share -> Triple("menu-share", R.string.history_menu_share, HistoryAction.Share(row.id))
                        HistoryMenuItem.Requeue -> Triple("menu-requeue", R.string.history_menu_requeue, HistoryAction.Requeue(row.id))
                        HistoryMenuItem.Delete -> Triple("menu-delete", R.string.common_delete, HistoryAction.Delete(row.id))
                    }
                DropdownMenuItem(text = { Text(stringResource(text)) }, onClick = { onAction(action) }, modifier = Modifier.testTag(tag))
            }
        }
    }
}
