package io.github.gloriouslegacy.ytdownloader.ui.history

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.ui.TextRes
import io.github.gloriouslegacy.ytdownloader.ui.resolve

private val Gutter = 16.dp
private val RowGap = 8.dp

/** 기록 탭 본문(F8). 하단 탭·상단 바는 Nav 가 감싼다. */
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
    HistoryScreen(state, vm::onAction, modifier)
}

/** toast-no-app · toast-open-folder · toast-history-save-failed */
private fun HistoryMessage.text(): TextRes =
    when (this) {
        HistoryMessage.NoApp -> TextRes(R.string.toast_no_app)
        is HistoryMessage.FolderHint -> TextRes(R.string.toast_open_folder, listOf(path))
        HistoryMessage.SaveFailed -> TextRes(R.string.toast_history_save_failed)
    }

@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onAction: (HistoryAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalArrangement = Arrangement.End) {
            TextButton(
                onClick = { onAction(HistoryAction.AskClear) },
                enabled = state.rows.isNotEmpty(),
                modifier = Modifier.testTag("btn-history-clear-all"),
            ) { Text(stringResource(R.string.history_clear_all)) }
        }
        if (state.rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.history_empty), Modifier.testTag("history-empty"))
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().testTag("history-list"),
                contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = Gutter),
                verticalArrangement = Arrangement.spacedBy(RowGap),
            ) {
                items(state.rows, key = { it.id }) { row ->
                    HistoryRow(row, menuOpen = state.menuFor == row.id, onAction = onAction)
                }
            }
        }
    }
    if (state.confirmClear) ClearAllDialog(onAction)
}

@Composable
private fun ClearAllDialog(onAction: (HistoryAction) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAction(HistoryAction.CancelClear) },
        modifier = Modifier.testTag("dialog-clear-all"),
        title = { Text(stringResource(R.string.history_clear_title)) },
        text = { Text(stringResource(R.string.history_clear_body)) },
        confirmButton = {
            TextButton(
                onClick = { onAction(HistoryAction.ConfirmClear) },
                modifier = Modifier.testTag("btn-clear-confirm"),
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
