package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.resolve

private val RowRadius = 12.dp
private val RowPadding = 12.dp
private val LineGap = 4.dp
private const val SEP = " · "
private const val TITLE_LINES = 2

/** 큐 행 1개(F5·F7). 행 id 는 종류별 대표 id, 버튼은 진행 [건너뛰기] · 대기 [삭제] · 실패·건너뜀 [재시도]. */
@Composable
fun QueueRow(
    row: QueueRowUi,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier.fillMaxWidth().testTag(rowTag(row.kind)),
        shape = RoundedCornerShape(RowRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.padding(start = RowPadding, top = LineGap, bottom = RowPadding),
            verticalArrangement = Arrangement.spacedBy(LineGap),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.title,
                    Modifier.weight(1f).padding(top = RowPadding - LineGap),
                    fontWeight = FontWeight.Medium,
                    maxLines = TITLE_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(Texts.format(row.format)),
                    Modifier.padding(start = LineGap),
                    style = MaterialTheme.typography.labelSmall,
                )
                RowButton(row, onAction)
            }
            when (row.kind) {
                RowKind.Running -> row.progress?.let { RunningStatus(it) }
                RowKind.Waiting -> StatusText(stringResource(R.string.queue_state_waiting))
                RowKind.Done -> StatusText(stringResource(R.string.queue_state_done), color = MaterialTheme.colorScheme.primary)
                RowKind.DoneExists ->
                    StatusText(stringResource(R.string.queue_state_done_exists), color = MaterialTheme.colorScheme.primary)
                RowKind.Skipped -> StatusText(stringResource(R.string.queue_state_skipped))
                RowKind.Failed -> FailedStatus(row)
            }
        }
    }
}

private fun rowTag(kind: RowKind): String =
    when (kind) {
        RowKind.Running -> "queue-row-running"
        RowKind.Waiting -> "queue-row-waiting"
        RowKind.Done -> "queue-row-done"
        RowKind.DoneExists -> "queue-row-done-exists"
        RowKind.Skipped -> "queue-row-skipped"
        RowKind.Failed -> "queue-row-failed"
    }

/** 행 종류별 버튼(tag, 문구, 명령). 완료 행은 버튼 없음. */
@Composable
private fun RowButton(
    row: QueueRowUi,
    onAction: (MainAction) -> Unit,
) {
    val (tag, label, input) =
        when (row.kind) {
            RowKind.Running -> Triple("btn-row-skip", R.string.queue_skip, QueueInput.Skip(row.id))
            RowKind.Waiting -> Triple("btn-row-delete", R.string.common_delete, QueueInput.Delete(row.id))
            RowKind.Skipped -> Triple("btn-row-retry-skipped", R.string.common_retry, QueueInput.Retry(row.id))
            RowKind.Failed -> Triple("btn-row-retry-failed", R.string.common_retry, QueueInput.Retry(row.id))
            RowKind.Done, RowKind.DoneExists -> return
        }
    TextButton(onClick = { onAction(MainAction.Command(input)) }, modifier = Modifier.testTag(tag)) { Text(stringResource(label)) }
}

@Composable
private fun StatusText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(text, modifier, color = color, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun FailedStatus(row: QueueRowUi) {
    val reason = row.reason?.let { Texts.reason(it).resolve() }.orEmpty()
    Text(
        stringResource(R.string.queue_state_failed, reason),
        Modifier.testTag("row-failed-reason"),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}

/** 단계 · n/m, 진행 바(fraction null = 불확정), `42% · 3.1MB/s · 남은 0:37`. */
@Composable
private fun RunningStatus(p: RowProgress) {
    Column(Modifier.padding(end = RowPadding), verticalArrangement = Arrangement.spacedBy(LineGap)) {
        Row {
            StatusText(stringResource(Texts.stage(p.stage)), Modifier.testTag("row-stage"))
            p.count?.let { Text(SEP + it, Modifier.testTag("row-playlist-count"), style = MaterialTheme.typography.bodySmall) }
        }
        val barModifier = Modifier.fillMaxWidth().testTag("row-progress-bar")
        val fraction = p.fraction
        if (fraction == null) LinearProgressIndicator(barModifier) else LinearProgressIndicator({ fraction }, barModifier)
        val eta = p.eta?.let { stringResource(R.string.queue_eta, it) }
        val text = listOfNotNull(p.percent, p.speed, eta).joinToString(SEP)
        if (text.isNotEmpty()) Text(text, Modifier.testTag("row-progress-text"), style = MaterialTheme.typography.bodySmall)
    }
}
