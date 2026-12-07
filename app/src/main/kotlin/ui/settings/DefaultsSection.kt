package io.github.gloriouslegacy.ytdownloader.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.common.StopUpwardFling
import kotlinx.coroutines.launch

/** F9·F20 다운로드 기본값(메인 화면 옵션과 같은 값). 자막 언어는 자막이 꺼져도 고칠 수 있다. */
@Composable
internal fun DefaultsSection(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val s = state.settings
    SectionTitle(R.string.settings_defaults)
    FormatRow(s.format) { onAction(SettingsAction.SetFormat(it)) }
    SwitchRow(R.string.opt_subs, s.subsOn, "set-subs") { onAction(SettingsAction.SetSubs(it)) }
    InputRow(SettingsError.SubsLangInvalid, state, onAction)
    SwitchRow(R.string.opt_thumb, s.thumbnail, "set-thumb") { onAction(SettingsAction.SetThumbnail(it)) }
    SwitchRow(R.string.opt_structured, s.structured, "set-structured", R.string.opt_structured_desc) {
        onAction(SettingsAction.SetStructured(it))
    }
    InputRow(SettingsError.MaxNOutOfRange, state, onAction)
    SwitchRow(R.string.opt_single, s.singleOnly, "set-single", R.string.opt_single_desc) { onAction(SettingsAction.SetSingle(it)) }
}

@Composable
private fun FormatRow(
    format: Format,
    onSelect: (Format) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingRow(
        stringResource(R.string.settings_default_format),
        Modifier.clickable(role = Role.Button) { open = true }.testTag("set-default-format"),
    ) {
        Text(stringResource(Texts.format(format)), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(painterResource(R.drawable.ic_expand), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) FormatSheet(format, onSelect) { open = false }
}

/** 기본 포맷 시트(F20): 고르면 저장하고 닫는다. 제목 줄은 고정, 목록만 스크롤. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun FormatSheet(
    selected: Format,
    onSelect: (Format) -> Unit,
    onClosed: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { if (!sheet.isVisible) onClosed() } }
    ModalBottomSheet(
        onDismissRequest = onClosed,
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("set-format-sheet"),
        sheetState = sheet,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_default_format), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(close) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.common_close)) }
        }
        Column(
            Modifier
                .nestedScroll(StopUpwardFling)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
                .selectableGroup(),
        ) {
            Format.entries.groupBy { it.isAudio }.forEach { (audio, formats) ->
                Text(
                    stringResource(if (audio) R.string.format_group_audio else R.string.format_group_video),
                    Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.titleSmall,
                )
                formats.forEach { f ->
                    FormatOption(f, f == selected) {
                        onSelect(f)
                        close()
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatOption(
    format: Format,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val background = if (selected) colors.primaryContainer else colors.surfaceContainerLow
    Row(
        Modifier
            .fillMaxWidth()
            .background(background)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Text(stringResource(Texts.format(format)), color = contentColorFor(background))
        if (selected) Icon(painterResource(R.drawable.ic_check), null, tint = contentColorFor(background))
    }
}

/** 자막 언어·최대 N 입력칸. 칸은 거부 코드로 고르고, 오류 문구 태그는 `<칸 태그>-error`. */
@Composable
private fun InputRow(
    field: SettingsError,
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val maxN = field == SettingsError.MaxNOutOfRange
    val tag = if (maxN) "set-max-n" else "set-subs-lang"
    val label = stringResource(if (maxN) R.string.opt_max_n else R.string.opt_subs_lang)
    val errorText = if (field in state.errors) stringResource(Texts.settingsError(field)) else null
    SettingRow(
        label,
        // 자막 언어는 자막에 딸린 값이라 들여쓴다.
        Modifier.padding(start = if (maxN) 0.dp else 16.dp),
        sub = if (maxN) ({ SubText(stringResource(R.string.opt_max_n_desc)) }) else null,
    ) {
        OutlinedTextField(
            value = if (maxN) state.maxNText else state.subsLangText,
            onValueChange = { onAction(if (maxN) SettingsAction.SetMaxN(it) else SettingsAction.SetSubsLang(it)) },
            modifier =
                Modifier.width(120.dp).testTag(tag).semantics {
                    contentDescription = label
                    errorText?.let { error(it) }
                },
            isError = errorText != null,
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = if (maxN) KeyboardType.Number else KeyboardType.Ascii),
        )
    }
    errorText?.let {
        // 입력 중 생긴 오류 문구가 키보드 뒤에 숨지 않게 스크롤한다.
        val requester = remember { BringIntoViewRequester() }
        LaunchedEffect(requester) { requester.bringIntoView() }
        Text(
            it,
            Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(requester)
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .testTag("$tag-error"),
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
