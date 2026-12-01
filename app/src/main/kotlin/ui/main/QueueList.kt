package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput

private val RowGap = 8.dp

/**
 * 큐 머리(요약·[전체 중지]|[재개]·[완료 항목 지우기])와 행 목록(F5). 메인 화면 LazyColumn 의 항목 하나로 들어가므로
 * 목록은 스크롤 없는 Column 이다(prototype 처럼 화면 전체가 한 번에 스크롤).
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
        // shortcut: 행을 지연 없이 모두 그린다, 큐가 수백 행을 넘겨 스크롤이 끊기면 MainScreen LazyColumn 의 행별 item 으로 옮긴다
        Column(Modifier.fillMaxWidth().testTag("queue-list"), verticalArrangement = Arrangement.spacedBy(RowGap)) {
            rows.forEach { row -> key(row.id.value) { QueueRow(row, onAction) } }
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
