package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput

/**
 * 큐 머리(요약·[전체 중지]|[재개]·[완료 항목 지우기])와 행 목록(F5)을 메인 화면 LazyColumn 의 item 으로 넣는다.
 * 행은 item 하나씩(key = 항목 id)이라 수천 행(F3 10,000줄 추가)도 보이는 행만 그린다. `queue-list` 태그는 머리 item 에 둔다.
 */
fun LazyListScope.queueItems(
    summary: QueueSummary,
    stopped: Boolean,
    rows: List<QueueRowUi>,
    onAction: (MainAction) -> Unit,
) {
    item(key = HEADER_KEY) { QueueHeader(summary, stopped, onAction) }
    items(rows, key = { it.id.value }) { row -> QueueRow(row, onAction) }
}

private const val HEADER_KEY = "queue-header"

@Composable
private fun QueueHeader(
    summary: QueueSummary,
    stopped: Boolean,
    onAction: (MainAction) -> Unit,
) {
    Row(Modifier.fillMaxWidth().testTag("queue-list"), verticalAlignment = Alignment.CenterVertically) {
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
