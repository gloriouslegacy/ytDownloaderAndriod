package io.github.gloriouslegacy.ytdownloader.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.resolve

private val RowRadius = 12.dp
private val RowPadding = 12.dp
private val MetaGap = 6.dp
private const val MENU_GLYPH = "⋮"

/** 기록 행 1개와 행 메뉴(F8). 행 id 는 종류별 대표 id(prototype/history.html). */
@Composable
fun HistoryRow(
    row: HistoryRowUi,
    menuOpen: Boolean,
    onAction: (HistoryAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier.fillMaxWidth().testTag(rowTag(row.kind)).clickable { onAction(HistoryAction.Open(row.id)) },
        shape = RoundedCornerShape(RowRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(Modifier.padding(start = RowPadding, top = RowPadding, bottom = RowPadding)) {
            Column(Modifier.weight(1f)) {
                Text(row.title, Modifier.testTag("history-title"), fontWeight = FontWeight.Medium)
                Text(row.url, Modifier.testTag("history-url"), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(MetaGap), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(Texts.format(row.format)),
                        Modifier.testTag("history-format"),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(row.time, Modifier.testTag("history-time"), style = MaterialTheme.typography.bodySmall)
                    ResultText(row)
                }
                row.location?.let { Text(it, Modifier.testTag("history-location"), style = MaterialTheme.typography.bodySmall) }
                if (row.kind == HistoryRowKind.Missing) {
                    Text(
                        stringResource(R.string.history_missing),
                        Modifier.testTag("history-missing-label"),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            RowMenu(row, menuOpen, onAction)
        }
    }
}

private fun rowTag(kind: HistoryRowKind): String =
    when (kind) {
        HistoryRowKind.Success -> "history-row-success"
        HistoryRowKind.Playlist -> "history-row-playlist"
        HistoryRowKind.Failed -> "history-row-failed"
        HistoryRowKind.Missing -> "history-row-missing"
    }

/** 성공은 "성공", 실패는 결과 자리에 F5 사유 문구. */
@Composable
private fun ResultText(row: HistoryRowUi) {
    val failure = row.failure
    if (failure == null) {
        Text(
            stringResource(R.string.history_result_success),
            Modifier.testTag("history-result"),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodySmall,
        )
    } else {
        Text(
            Texts.reason(failure).resolve(),
            Modifier.testTag("history-failed-reason"),
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun RowMenu(
    row: HistoryRowUi,
    menuOpen: Boolean,
    onAction: (HistoryAction) -> Unit,
) {
    val label = stringResource(R.string.history_menu)
    Box {
        IconButton(
            onClick = { onAction(HistoryAction.ShowMenu(row.id)) },
            modifier = Modifier.testTag("btn-history-menu").semantics { contentDescription = label },
        ) { Text(MENU_GLYPH) }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { onAction(HistoryAction.HideMenu) },
            modifier = Modifier.testTag("history-menu"),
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
