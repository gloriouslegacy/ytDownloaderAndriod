package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput

/**
 * 요약 줄(F17 표시 조건은 MainUiState), 묶음 순서 행 목록, 빈 화면을 메인 화면 LazyColumn 의 item 으로 넣는다.
 * 행은 item 하나씩(key = 항목 id)이라 수천 행(F3 10,000줄 추가)도 보이는 행만 그린다.
 */
fun LazyListScope.queueItems(
    state: MainUiState,
    onAction: (MainAction) -> Unit,
) {
    if (state.showSummary) item(key = "queue-summary") { SummaryLine(state, onAction) }
    if (state.rows.isEmpty()) item(key = "queue-empty") { EmptyQueue() }
    val (done, open) = state.rows.partition { it.kind.group == RowGroup.Done }
    rows(open, onAction)
    if (done.isNotEmpty()) item(key = "queue-done-title") { DoneTitle() }
    rows(done, onAction)
}

private fun LazyListScope.rows(
    rows: List<QueueRowUi>,
    onAction: (MainAction) -> Unit,
) = items(rows, key = { it.id.value }) { row ->
    if (row.progress != null) RunningItem(row, row.progress, onAction) else QueueRow(row, onAction)
}

@Composable
private fun SummaryLine(
    state: MainUiState,
    onAction: (MainAction) -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        val (waiting, running, failed) = state.summary
        Text(
            stringResource(R.string.queue_summary, waiting, running, failed),
            Modifier.weight(1f).testTag("queue-summary"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        when (state.queueButton) {
            QueueButton.Resume -> CommandButton("btn-resume", R.string.queue_resume, QueueInput.Resume, onAction)
            QueueButton.StopAll -> CommandButton("btn-stop-all", R.string.queue_stop_all, QueueInput.StopAll, onAction)
            null -> Unit
        }
    }
}

@Composable
private fun DoneTitle() {
    Text(
        stringResource(R.string.queue_state_done),
        Modifier.padding(top = 24.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}

/** 빈 큐의 배치: 배너·요약 줄은 위에서부터, 마지막 항목(빈 화면 문구)은 남은 자리 가운데. 자리가 모자라면 목록처럼 스크롤된다. */
internal object CenterLast : Arrangement.Vertical {
    override fun Density.arrange(
        totalSize: Int,
        sizes: IntArray,
        outPositions: IntArray,
    ) {
        var y = 0
        sizes.forEachIndexed { i, size ->
            outPositions[i] = y
            y += size
        }
        outPositions[sizes.lastIndex] += (totalSize - y) / 2
    }
}

@Composable
private fun EmptyQueue() {
    Column(
        Modifier.fillMaxWidth().testTag("queue-empty"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Icon(painterResource(R.drawable.ic_download), null, Modifier.size(48.dp), tint = quiet)
        Text(
            stringResource(R.string.queue_empty_title),
            Modifier.padding(top = 16.dp, bottom = 4.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            stringResource(R.string.queue_empty_body),
            color = quiet,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** 큐 명령 글자 버튼(요약 줄·행 공용). */
@Composable
internal fun CommandButton(
    tag: String,
    @StringRes label: Int,
    input: QueueInput,
    onAction: (MainAction) -> Unit,
) {
    TextButton({ onAction(MainAction.Command(input)) }, Modifier.testTag(tag)) { Text(stringResource(label)) }
}
