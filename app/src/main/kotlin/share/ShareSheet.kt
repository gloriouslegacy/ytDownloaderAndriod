package io.github.gloriouslegacy.ytdownloader.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.ui.common.FormatPicker
import io.github.gloriouslegacy.ytdownloader.ui.common.StopUpwardFling

private val ButtonHeight = 56.dp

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

/** F4·F18 공유 시트(prototype/share-sheet-a.html). 바깥 탭·뒤로가기 = [취소]. 길면 버튼 위 내용만 스크롤한다. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun ShareSheet(
    state: ShareUiState,
    onAction: (ShareAction) -> Unit,
    onCancel: () -> Unit,
    onOpenApp: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onCancel,
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("share-sheet"),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Column(Modifier.weight(1f, fill = false).nestedScroll(StopUpwardFling).verticalScroll(rememberScrollState())) {
                FoundUrls(state)
                Text(
                    stringResource(R.string.format_label),
                    Modifier.padding(top = 24.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                FormatPicker(
                    state.format,
                    { onAction(ShareAction.Pick(it)) },
                    tag = { "share-$it" },
                    modifier = Modifier.testTag("share-format-chips"),
                )
            }
            state.toolsNotice?.let { ToolsMessage(it, onOpenApp) }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onCancel, Modifier.heightIn(min = ButtonHeight).testTag("btn-share-cancel")) {
                    Text(stringResource(R.string.common_cancel))
                }
                Button(
                    { onAction(ShareAction.Start) },
                    Modifier.weight(1f).heightIn(min = ButtonHeight).testTag("btn-share-start"),
                    enabled = state.startEnabled,
                ) { Text(stringResource(R.string.share_start)) }
            }
        }
    }
}

/** 제목 "URL N개를 찾았어요", 앱 이름, URL 최대 3개(한 줄씩) + "외 N개". */
@Composable
private fun FoundUrls(state: ShareUiState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        stringResource(R.string.share_url_count, state.urls.size),
        Modifier.testTag("share-url-count"),
        style = MaterialTheme.typography.titleLarge,
    )
    Text(stringResource(R.string.app_name), color = muted, style = MaterialTheme.typography.bodyMedium)
    Column(Modifier.padding(top = 16.dp).testTag("share-url-list")) {
        state.shownUrls.forEach { url ->
            Text(
                url,
                Modifier.padding(vertical = 4.dp),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
    if (state.moreCount > 0) {
        Text(
            stringResource(R.string.share_url_more, state.moreCount),
            Modifier.padding(vertical = 4.dp).testTag("share-url-more"),
            color = muted,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ToolsMessage(
    notice: ToolsNotice,
    onOpenApp: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp).testTag("share-tools-msg"), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(
            painterResource(if (notice.openApp) R.drawable.ic_failed else R.drawable.ic_waiting),
            null,
            tint = if (notice.openApp) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(stringResource(notice.text), style = MaterialTheme.typography.bodyMedium)
            if (notice.openApp) {
                TextButton(onOpenApp, Modifier.align(Alignment.End).testTag("btn-share-open-app")) {
                    Text(stringResource(R.string.share_open_app))
                }
            }
        }
    }
}
