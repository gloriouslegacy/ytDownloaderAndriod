package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.ui.common.StopUpwardFling
import io.github.gloriouslegacy.ytdownloader.ui.history.windowTag
import kotlinx.coroutines.flow.first

private val LogMinHeight = 240.dp

/** 로그 시트(F7·F17). 최대 5,000줄이라 한 Text 대신 줄마다 LazyColumn 항목. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogSheet(
    logs: List<String>,
    sheetState: SheetState,
    onAction: (MainAction) -> Unit,
    onClose: () -> Unit,
) {
    MainSheet("log-panel", sheetState, onClose) {
        SheetHeader(R.string.log_title, onClose) {
            val enabled = logButtonsEnabled(logs)
            TextButton({ onAction(MainAction.CopyLog) }, Modifier.testTag("btn-log-copy"), enabled) {
                Text(stringResource(R.string.log_copy))
            }
            TextButton({ onAction(MainAction.ClearLog) }, Modifier.testTag("btn-log-clear"), enabled) {
                Text(stringResource(R.string.log_clear))
            }
        }
        val listState = rememberLazyListState()
        // 열 때만 마지막 줄로. 새 줄마다 따라가면 위로 올려 읽는 중에 끌려 내려간다. 올라오는 동안 시트 높이가 바뀌어 다 펼쳐진 뒤 한 번 더 맞춘다.
        LaunchedEffect(Unit) {
            if (logs.isEmpty()) return@LaunchedEffect
            listState.scrollToItem(logs.lastIndex)
            snapshotFlow { sheetState.currentValue }.first { it == SheetValue.Expanded }
            listState.scrollToItem(logs.lastIndex)
        }
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(min = LogMinHeight).testTag("log-text"),
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
        ) {
            items(logs) { line ->
                Text(
                    line,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** [복사]·[지우기](F17)는 줄이 있을 때만 활성. */
internal fun logButtonsEnabled(logs: List<String>): Boolean = logs.isNotEmpty()

/**
 * 추가·로그 시트 공통 틀(F17). 제목 줄은 [content] 가 [SheetHeader] 로 그린다.
 * [onClose] 는 시트를 내린 뒤 없앤다. 바깥 탭·뒤로 가기로 이미 내려갔을 때도 불린다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainSheet(
    tag: String,
    sheetState: SheetState,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onClose, modifier = Modifier.windowTag(tag), sheetState = sheetState) {
        Column(Modifier.nestedScroll(StopUpwardFling), content = content)
    }
}

/** 제목, [actions], 닫기 버튼 한 줄. */
@Composable
internal fun SheetHeader(
    @StringRes title: Int,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        actions()
        IconButton(onClose, Modifier.testTag("btn-sheet-close")) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.common_close))
        }
    }
}
