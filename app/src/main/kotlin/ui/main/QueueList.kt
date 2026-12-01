package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput

private val RowGap = 8.dp

/**
 * 큐 머리(요약·[전체 중지]|[재개]·[완료 항목 지우기])와 행 목록(F5). 목록은 LazyColumn 이라 높이가 정해진 자리에 둔다
 * (예: 스크롤 없는 Column 안 `Modifier.weight(1f)`).
 */
@Composable
fun QueueList(
    summary: QueueSummary,
    stopped: Boolean,
    rows: List<QueueRowUi>,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        QueueHeader(summary, stopped, onAction)
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).testTag("queue-list"),
            verticalArrangement = Arrangement.spacedBy(RowGap),
        ) {
            // LazyColumn key 는 Bundle 에 넣을 수 있어야 해서 value class 대신 Long.
            items(rows, key = { it.id.value }) { row -> QueueRow(row, onAction) }
        }
    }
}

@Composable
private fun QueueHeader(
    summary: QueueSummary,
    stopped: Boolean,
    onAction: (MainAction) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.queue_summary, summary.waiting, summary.running, summary.failed),
            Modifier.weight(1f).testTag("queue-summary"),
            style = MaterialTheme.typography.bodySmall,
        )
        if (stopped) {
            CommandButton("btn-resume", R.string.queue_resume, QueueInput.Resume, onAction)
        } else {
            CommandButton("btn-stop-all", R.string.queue_stop_all, QueueInput.StopAll, onAction)
        }
        CommandButton("btn-clear-done", R.string.queue_clear_done, QueueInput.ClearDone, onAction)
    }
}

@Composable
private fun CommandButton(
    tag: String,
    @StringRes label: Int,
    input: QueueInput,
    onAction: (MainAction) -> Unit,
) {
    TextButton(onClick = { onAction(MainAction.Command(input)) }, modifier = Modifier.testTag(tag)) { Text(stringResource(label)) }
}
