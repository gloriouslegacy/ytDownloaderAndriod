package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.common.FormatMemory
import io.github.gloriouslegacy.ytdownloader.ui.common.FormatPicker
import io.github.gloriouslegacy.ytdownloader.ui.resolve
import io.github.gloriouslegacy.ytdownloader.ui.settings.SettingRow
import io.github.gloriouslegacy.ytdownloader.ui.settings.SubText
import kotlinx.coroutines.launch

private const val URL_LINES = 4
private const val DISABLED_ALPHA = 0.38f
private const val EXPANDED_ROTATION = 180f
private val Gutter = Modifier.padding(horizontal = 16.dp)

// 제목 줄과 [큐에 추가]를 고정(약 136dp)하면 입력칸 자리가 모자라는 높이(가로 화면 + 키보드)
private val LowSheetHeight = 240.dp

/**
 * 추가 시트(F3·F17): URL 칸·경고, 포맷, 접힌 옵션은 함께 스크롤하고 도구 안내와 [큐에 추가]는 맨 아래 고정.
 * 쓸 높이가 [LowSheetHeight] 보다 낮으면 제목 줄과 버튼까지 모두 함께 스크롤한다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddSheet(
    state: InputUi,
    formats: FormatMemory,
    sheetState: SheetState,
    onAction: (MainAction) -> Unit,
    onClose: () -> Unit,
) {
    MainSheet("add-sheet", sheetState, onClose) {
        BoxWithConstraints {
            // 구조는 그대로 두고 스크롤 Modifier 만 옮긴다. 칸의 부모가 바뀌면 포커스와 키보드가 사라진다.
            val scroll = Modifier.verticalScroll(rememberScrollState())
            val low = maxHeight.takeIf { it < LowSheetHeight }
            Column(if (low != null) scroll else Modifier) {
                SheetHeader(R.string.main_add_link, onClose)
                Column(if (low != null) Modifier else Modifier.weight(1f, fill = false).then(scroll)) {
                    AddForm(state, formats, low, onAction)
                }
                ToolsLine(state.tools)
                Button(
                    { onAction(MainAction.AddToQueue) },
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .heightIn(min = 56.dp)
                        .testTag("btn-add-queue"),
                    enabled = state.canAdd,
                ) { Text(stringResource(R.string.main_add_queue)) }
            }
        }
    }
}

/** [low] 는 낮은 시트의 높이(F17), 충분히 높으면 null. */
@Composable
private fun AddForm(
    state: InputUi,
    formats: FormatMemory,
    low: Dp?,
    onAction: (MainAction) -> Unit,
) {
    SectionLabel(R.string.main_url_label, Modifier.padding(top = 8.dp))
    UrlField(state.input, low, onAction)
    if (state.warnings.isNotEmpty()) {
        Column(Gutter.padding(top = 8.dp).testTag("url-warning")) {
            state.warnings.forEach { (warning, count) -> ErrorText(Texts.warning(warning, count).resolve()) }
        }
    }
    SectionLabel(R.string.format_label, Modifier.padding(top = 24.dp))
    FormatPicker(
        state.saved.format,
        { onAction(MainAction.SetFormat(it)) },
        tag = { it },
        modifier = Gutter.testTag("format-chips"),
        memory = formats,
    )
    OptionsPanel(state, low, onAction)
}

/** 낮은 시트([low])에서 포커스가 있는 칸을 키보드가 올라오는 동안과 [text] 를 고칠 때마다 보이는 데로 스크롤한다. */
@Composable
private fun Modifier.keepInView(
    low: Dp?,
    text: TextFieldValue,
): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(low, text, focused) { if (low != null && focused) requester.bringIntoView() }
    return bringIntoViewRequester(requester).onFocusChanged { focused = it.hasFocus }
}

@Composable
private fun SectionLabel(
    @StringRes label: Int,
    modifier: Modifier,
) {
    Text(stringResource(label), modifier.then(Gutter).padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
}

/** [붙여넣기]는 클립보드 첫 항목의 텍스트를 넘긴다(비었거나 텍스트가 아니면 null — VM 이 무시). 낮은 시트에서는 커서 줄 하나만 보인다. */
@Composable
private fun UrlField(
    input: String,
    low: Dp?,
    onAction: (MainAction) -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.main_url_label)
    val (urls, setUrls) = rememberSyncedField(input) { onAction(MainAction.InputChanged(it)) }
    val lines = if (low == null) URL_LINES else 1
    OutlinedTextField(
        urls,
        setUrls,
        Gutter
            .keepInView(low, urls)
            .fillMaxWidth()
            .testTag("input-urls")
            .semantics { contentDescription = label },
        placeholder = { Text(stringResource(R.string.main_url_hint)) },
        trailingIcon = {
            IconButton(
                {
                    scope.launch {
                        val clip = clipboard.getClipEntry()?.clipData
                        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text else null
                        onAction(MainAction.Paste(text?.toString()))
                    }
                },
                Modifier.testTag("btn-paste"),
            ) {
                Icon(painterResource(R.drawable.ic_paste), stringResource(R.string.main_paste), tint = MaterialTheme.colorScheme.primary)
            }
        },
        minLines = lines,
        maxLines = lines,
        shape = MaterialTheme.shapes.medium,
    )
}

/** 요약 한 줄을 누르면 펼쳐지는 옵션(F3·F17). 음원 포맷이면 자막·자막 언어 비활성. */
@Composable
private fun OptionsPanel(
    state: InputUi,
    low: Dp?,
    onAction: (MainAction) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(top = 16.dp).testTag("options-panel")) {
        HorizontalDivider(Gutter)
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { open = !open }
                .heightIn(min = 72.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.main_options), style = MaterialTheme.typography.titleMedium)
                SubText(optionsSummary(state.saved).map { it.resolve() }.joinToString(), Modifier.testTag("options-summary"))
            }
            Icon(
                painterResource(R.drawable.ic_expand),
                stringResource(if (open) R.string.common_collapse else R.string.common_expand),
                Modifier.rotate(if (open) EXPANDED_ROTATION else 0f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (open) {
            SwitchOption("opt-subs", R.string.opt_subs, state.subsOn, state.subsEnabled) { onAction(MainAction.SetSubs(it)) }
            FieldOption(SettingsError.SubsLangInvalid, state, low, state.subsEnabled) { onAction(MainAction.SetSubsLang(it)) }
            SwitchOption("opt-thumb", R.string.opt_thumb, state.saved.thumbnail) { onAction(MainAction.SetThumbnail(it)) }
            SwitchOption("opt-structured", R.string.opt_structured, state.saved.structured) { onAction(MainAction.SetStructured(it)) }
            FieldOption(SettingsError.MaxNOutOfRange, state, low) { onAction(MainAction.SetMaxN(it)) }
            SwitchOption("opt-single", R.string.opt_single, state.saved.singleOnly) { onAction(MainAction.SetSingleOnly(it)) }
        }
    }
}

@Composable
private fun SwitchOption(
    tag: String,
    @StringRes label: Int,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    SettingRow(
        stringResource(label),
        Modifier.toggleable(checked, enabled, Role.Switch, onValueChange = onChange).testTag(tag),
        Modifier.alpha(if (enabled) 1f else DISABLED_ALPHA),
    ) { Switch(checked, onCheckedChange = null, enabled = enabled) }
}

/** 자막 언어·최대 N 입력칸. 칸은 거부 코드로 고른다(설정 화면과 같은 방식). */
@Composable
private fun FieldOption(
    field: SettingsError,
    state: InputUi,
    low: Dp?,
    enabled: Boolean = true,
    onChange: (String) -> Unit,
) {
    val maxN = field == SettingsError.MaxNOutOfRange
    val label = stringResource(if (maxN) R.string.opt_max_n else R.string.opt_subs_lang)
    val errorText = if (field in state.optionErrors) stringResource(Texts.settingsError(field)) else null
    val (text, setText) = rememberSyncedField(if (maxN) state.maxN else state.subsLang, onChange)
    SettingRow(
        label,
        // 자막 언어는 자막에 딸린 값이라 들여쓴다.
        Modifier.padding(start = if (maxN) 0.dp else 16.dp),
        Modifier.alpha(if (enabled) 1f else DISABLED_ALPHA),
    ) {
        OutlinedTextField(
            text,
            setText,
            Modifier.keepInView(low, text).width(120.dp).testTag(if (maxN) "opt-max-n" else "opt-subs-lang").semantics {
                contentDescription = label
                errorText?.let { error(it) }
            },
            enabled = enabled,
            isError = errorText != null,
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = if (maxN) KeyboardType.Number else KeyboardType.Ascii),
        )
    }
    errorText?.let { ErrorText(it, Gutter.padding(bottom = 8.dp).testTag(if (maxN) "opt-max-n-error" else "opt-subs-lang-error")) }
}

/** 새로 생긴 경고·오류가 키보드나 고정 버튼 뒤에 숨지 않게 그 자리로 스크롤한다. */
@Composable
private fun ErrorText(
    text: String,
    modifier: Modifier = Modifier,
) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(requester) { requester.bringIntoView() }
    Text(
        text,
        modifier.bringIntoViewRequester(requester).semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** [큐에 추가]가 도구 때문에 꺼져 있는 이유(F17). 준비 실패는 F1 배너와 같은 문구. */
@Composable
private fun ToolsLine(tools: ToolsState) {
    if (tools == ToolsState.Ready) return
    val failed = tools as? ToolsState.Failed
    Row(Gutter.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(
            painterResource(if (failed != null) R.drawable.ic_failed else R.drawable.ic_waiting),
            null,
            tint = if (failed != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            failed?.let { stringResource(R.string.main_tools_failed, stringResource(Texts.toolFailure(it.code))) }
                ?: stringResource(R.string.share_tools_preparing),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
