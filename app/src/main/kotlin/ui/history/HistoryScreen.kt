package io.github.gloriouslegacy.ytdownloader.ui.history

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.ui.TextRes
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.common.AppTopBar
import io.github.gloriouslegacy.ytdownloader.ui.resolve

private val Gutter = 16.dp

/** 별도 창(메뉴·대화상자)의 testTag. 창마다 시맨틱 뿌리가 달라 resource-id 노출을 다시 켠다. */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.windowTag(tag: String): Modifier = semantics { testTagsAsResourceId = true }.testTag(tag)

/** 기록 탭(F8·F19): 상단 바(더보기 메뉴) + 본문. 하단 탭은 Nav 가 감싼다. */
@Composable
fun HistoryRoute(
    modifier: Modifier = Modifier,
    vm: HistoryViewModel = viewModel(factory = HistoryViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(vm) {
        vm.messages.collect {
            Toast.makeText(context, it.text().resolve(context.resources), Toast.LENGTH_SHORT).show()
        }
    }
    Scaffold(
        modifier,
        topBar = {
            AppTopBar(stringResource(R.string.nav_history), actions = { if (state.rows.isNotEmpty()) MoreMenu(vm::onAction) })
        },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding -> HistoryScreen(state, vm::onAction, Modifier.padding(padding)) }
}

/** 상단 더보기 메뉴: [전체 삭제] 하나. */
@Composable
private fun MoreMenu(onAction: (HistoryAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }, Modifier.testTag("btn-history-more")) {
            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.common_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.history_clear_all)) },
                onClick = {
                    open = false
                    onAction(HistoryAction.AskClear)
                },
                modifier = Modifier.windowTag("btn-history-clear-all"),
            )
        }
    }
}

/** toast-no-app · toast-open-folder · toast-history-save-failed · [다시 큐에]의 F3 경고 */
private fun HistoryMessage.text(): TextRes =
    when (this) {
        HistoryMessage.NoApp -> TextRes(R.string.toast_no_app)
        is HistoryMessage.FolderHint -> TextRes(R.string.toast_open_folder, listOf(path))
        HistoryMessage.SaveFailed -> TextRes(R.string.toast_history_save_failed)
        is HistoryMessage.RequeueWarning -> Texts.warning(warning, 1)
    }

@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onAction: (HistoryAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.rows.isEmpty()) {
        EmptyHistory(modifier)
    } else {
        LazyColumn(modifier.fillMaxSize().testTag("history-list"), contentPadding = PaddingValues(bottom = Gutter)) {
            itemsIndexed(state.rows, key = { _, row -> row.id }) { index, row ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = Gutter))
                HistoryRow(row, menuOpen = state.menuFor == row.id, onAction = onAction)
            }
        }
    }
    if (state.confirmClear) ClearAllDialog(onAction)
}

@Composable
private fun EmptyHistory(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().testTag("history-empty"),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(R.drawable.ic_history), null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ClearAllDialog(onAction: (HistoryAction) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAction(HistoryAction.CancelClear) },
        modifier = Modifier.windowTag("dialog-clear-all"),
        title = { Text(stringResource(R.string.history_clear_title)) },
        text = { Text(stringResource(R.string.history_clear_body)) },
        confirmButton = {
            TextButton(
                onClick = { onAction(HistoryAction.ConfirmClear) },
                modifier = Modifier.testTag("btn-clear-confirm"),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.common_delete)) }
        },
        dismissButton = {
            TextButton(
                onClick = { onAction(HistoryAction.CancelClear) },
                modifier = Modifier.testTag("btn-clear-cancel"),
            ) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}
