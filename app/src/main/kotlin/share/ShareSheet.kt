package io.github.gloriouslegacy.ytdownloader.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.ui.Texts

/** VM 상태를 구독해 시트를 그린다. URL 이 없으면 아무것도 그리지 않는다(토스트는 Activity 가). */
@Composable
fun ShareRoute(
    vm: ShareViewModel,
    onCancel: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    if (state.sheetVisible) ShareSheet(state, vm::onAction, onCancel, onOpenApp)
}

/** F4 공유 시트(prototype/share-sheet.html). 바깥 탭·뒤로가기 = [취소]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(
    state: ShareUiState,
    onAction: (ShareAction) -> Unit,
    onCancel: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onCancel, modifier = Modifier.testTag("share-sheet")) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.share_url_count, state.urls.size),
                Modifier.testTag("share-url-count"),
                color = muted,
                style = MaterialTheme.typography.bodySmall,
            )
            Column(Modifier.testTag("share-url-list").padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.shownUrls.forEach { url ->
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small) {
                        Text(
                            url,
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (state.moreCount > 0) {
                Text(
                    stringResource(R.string.share_url_more, state.moreCount),
                    Modifier.testTag("share-url-more"),
                    color = muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                stringResource(R.string.format_label),
                Modifier.padding(top = 14.dp, bottom = 6.dp),
                color = muted,
                style = MaterialTheme.typography.titleSmall,
            )
            FormatChips(state.format) { onAction(ShareAction.Pick(it)) }
            state.toolsNotice?.let { ToolsMessage(it, onOpenApp) }
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onCancel, Modifier.testTag("btn-share-cancel")) { Text(stringResource(R.string.common_cancel)) }
                Button({ onAction(ShareAction.Start) }, Modifier.testTag("btn-share-start"), enabled = state.startEnabled) {
                    Text(stringResource(R.string.share_start))
                }
            }
        }
    }
}

/** 영상·음원 묶음별 포맷 칩 7개. testTag 는 `share-format-<best|1080|720|480|mp3|audio|flac>`. */
@Composable
private fun FormatChips(
    selected: Format,
    onPick: (Format) -> Unit,
) {
    FlowRow(Modifier.testTag("share-format-chips"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Format.entries.groupBy { it.isAudio }.forEach { (audio, formats) ->
            Text(
                stringResource(if (audio) R.string.format_group_audio else R.string.format_group_video),
                Modifier.fillMaxWidth().padding(top = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            formats.forEach { f ->
                FilterChip(
                    selected = f == selected,
                    onClick = { onPick(f) },
                    label = { Text(stringResource(Texts.format(f))) },
                    modifier = Modifier.testTag("share-format-${f.name.lowercase().removePrefix("p")}"),
                )
            }
        }
    }
}

@Composable
private fun ToolsMessage(
    notice: ToolsNotice,
    onOpenApp: () -> Unit,
) {
    val color = if (notice.openApp) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    Surface(Modifier.fillMaxWidth().padding(top = 14.dp).testTag("share-tools-msg"), shape = MaterialTheme.shapes.medium, color = color) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(notice.text), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (notice.openApp) {
                OutlinedButton(onOpenApp, Modifier.testTag("btn-share-open-app")) { Text(stringResource(R.string.share_open_app)) }
            }
        }
    }
}
