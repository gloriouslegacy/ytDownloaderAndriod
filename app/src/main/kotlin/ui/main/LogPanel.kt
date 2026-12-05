package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R

private val PanelRadius = 12.dp
private val PanelPadding = 12.dp
private val LogMaxHeight = 240.dp
private const val ARROW_OPEN = "▾"
private const val ARROW_CLOSED = "▸"

/**
 * 로그 패널(F7). 기본 접힘, 펼치면 마지막 줄로 스크롤. 최대 5,000줄이라 한 Text 대신 줄마다 LazyColumn 항목.
 * 펼침 여부는 화면 안 UI 상태라 rememberSaveable 로 둔다(엔진·VM 상태 아님).
 */
@Composable
fun LogPanel(
    logs: List<String>,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(
        modifier.fillMaxWidth().testTag("log-panel"),
        shape = RoundedCornerShape(PanelRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(start = PanelPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (expanded) ARROW_OPEN else ARROW_CLOSED)
                Text(stringResource(R.string.log_title), Modifier.weight(1f).padding(start = PanelPadding))
                TextButton(onClick = { onAction(MainAction.CopyLog) }, modifier = Modifier.testTag("btn-log-copy")) {
                    Text(stringResource(R.string.log_copy))
                }
                TextButton(
                    onClick = { onAction(MainAction.ClearLog) },
                    modifier = Modifier.testTag("btn-log-clear"),
                    enabled = canClearLog(logs),
                ) {
                    Text(stringResource(R.string.log_clear))
                }
            }
            if (expanded) LogLines(logs)
        }
    }
}

/** [지우기](F7)는 줄이 있을 때만 활성. */
internal fun canClearLog(logs: List<String>): Boolean = logs.isNotEmpty()

@Composable
private fun LogLines(logs: List<String>) {
    val listState = rememberLazyListState()
    // 펼친 순간(이 Composable 진입) 한 번만 마지막 줄로. 새 줄마다 따라가면 위로 올려 읽는 중에 끌려 내려간다.
    LaunchedEffect(Unit) { if (logs.isNotEmpty()) listState.scrollToItem(logs.lastIndex) }
    LazyColumn(
        Modifier
            .fillMaxWidth()
            .heightIn(max = LogMaxHeight)
            .padding(horizontal = PanelPadding)
            .testTag("log-text"),
        state = listState,
    ) {
        items(logs) { line ->
            Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }
}
