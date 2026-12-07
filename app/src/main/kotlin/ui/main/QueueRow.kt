package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.common.ExpandableReason
import io.github.gloriouslegacy.ytdownloader.ui.resolve

internal const val TITLE_LINES = 2
private val IconSize = 24.dp
private val IconGap = 16.dp

/** 종류별 행 모양(대표 testTag, 앞 아이콘, 상태 문구). 받는 중은 [RunningItem] 이 그린다. */
private fun look(kind: RowKind): Triple<String, Int, Int> =
    when (kind) {
        RowKind.Running, RowKind.Waiting -> Triple("queue-row-waiting", R.drawable.ic_waiting, R.string.queue_state_waiting)
        RowKind.Skipped -> Triple("queue-row-skipped", R.drawable.ic_skipped, R.string.queue_state_skipped)
        RowKind.Failed -> Triple("queue-row-failed", R.drawable.ic_failed, R.string.queue_failed)
        RowKind.Done -> Triple("queue-row-done", R.drawable.ic_done, R.string.queue_state_done)
        RowKind.DoneExists -> Triple("queue-row-done-exists", R.drawable.ic_done, R.string.queue_state_done_exists)
    }

/** 받는 중이 아닌 큐 행(F17): 카드 없이 위 구분선. 실패 사유는 좁아지지 않게 버튼 아래에서 전체 폭을 쓴다. */
@Composable
fun QueueRow(
    row: QueueRowUi,
    onAction: (MainAction) -> Unit,
) {
    val (tag, icon, state) = look(row.kind)
    val stateColor = with(MaterialTheme.colorScheme) { if (row.kind == RowKind.Failed) error else onSurfaceVariant }
    Column(Modifier.fillMaxWidth().testTag(tag)) {
        HorizontalDivider()
        Row(Modifier.heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(IconSize), tint = stateColor)
            Column(
                Modifier.weight(1f).padding(start = IconGap, top = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(row.title, maxLines = TITLE_LINES, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    MetaText(stringResource(state), color = stateColor)
                    FormatTag(row.format)
                }
            }
            RowButton(row, onAction)
        }
        row.reason?.let {
            ExpandableReason(
                Texts.reason(it).resolve(),
                Modifier.padding(start = IconSize + IconGap, bottom = 8.dp),
                Modifier.testTag("row-failed-reason"),
            )
        }
    }
}

/** 대기 [삭제](아이콘), 실패·건너뜀 [재시도]. 완료 행은 버튼 없음. */
@Composable
private fun RowButton(
    row: QueueRowUi,
    onAction: (MainAction) -> Unit,
) {
    when (row.kind) {
        RowKind.Waiting ->
            IconButton({ onAction(MainAction.Command(QueueInput.Delete(row.id))) }, Modifier.testTag("btn-row-delete")) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    stringResource(R.string.common_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        RowKind.Skipped -> CommandButton("btn-row-retry-skipped", R.string.common_retry, QueueInput.Retry(row.id), onAction)
        RowKind.Failed -> CommandButton("btn-row-retry-failed", R.string.common_retry, QueueInput.Retry(row.id), onAction)
        RowKind.Running, RowKind.Done, RowKind.DoneExists -> Unit
    }
}

/** 상태·단계 같은 보조 글자(받는 중 항목과 공용). */
@Composable
internal fun MetaText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(text, modifier, color = color, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun FormatTag(format: Format) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            stringResource(Texts.format(format)),
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
