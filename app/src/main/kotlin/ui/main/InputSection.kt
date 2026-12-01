package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.resolve
import kotlinx.coroutines.launch

/** F3 URL 입력·[붙여넣기]·포맷 칩·옵션 패널·경고·[큐에 추가](prototype main.html 순서). */
@Composable
fun InputSection(
    state: InputUi,
    onAction: (MainAction) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(R.string.main_url_label)
        val (urls, setUrls) = rememberSyncedField(state.input) { onAction(MainAction.InputChanged(it)) }
        OutlinedTextField(
            urls,
            setUrls,
            Modifier.fillMaxWidth().testTag("input-urls"),
            placeholder = { Text(stringResource(R.string.main_url_hint)) },
            minLines = 3,
        )
        PasteButton { onAction(MainAction.Paste(it)) }
        SectionLabel(R.string.format_label)
        FormatChips(state.format) { onAction(MainAction.SetFormat(it)) }
        OptionsPanel(state, onAction)
        if (state.warnings.isNotEmpty()) {
            Column(Modifier.testTag("url-warning")) {
                state.warnings.forEach { (warning, count) ->
                    Text(Texts.warning(warning, count).resolve(), color = MaterialTheme.colorScheme.tertiary)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button({ onAction(MainAction.AddToQueue) }, Modifier.testTag("btn-add-queue"), enabled = state.canAdd) {
                Text(stringResource(R.string.main_add_queue))
            }
        }
    }
}

@Composable
private fun SectionLabel(
    @StringRes label: Int,
) {
    Text(stringResource(label), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
}

/** 클립보드 첫 항목의 텍스트를 넘긴다(비었거나 텍스트가 아니면 null — VM 이 무시). */
@Composable
private fun PasteButton(onPaste: (String?) -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    OutlinedButton(
        {
            scope.launch {
                val clip = clipboard.getClipEntry()?.clipData
                val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text else null
                onPaste(text?.toString())
            }
        },
        Modifier.testTag("btn-paste"),
    ) { Text(stringResource(R.string.main_paste)) }
}

/** 영상·음원 묶음별 포맷 칩 7개. */
@Composable
private fun FormatChips(
    selected: Format,
    onPick: (Format) -> Unit,
) {
    FlowRow(Modifier.testTag("format-chips"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    modifier = Modifier.testTag(formatTag(f)),
                )
            }
        }
    }
}

private fun formatTag(format: Format): String =
    when (format) {
        Format.BEST -> "format-best"
        Format.P1080 -> "format-1080"
        Format.P720 -> "format-720"
        Format.P480 -> "format-480"
        Format.MP3 -> "format-mp3"
        Format.AUDIO -> "format-audio"
        Format.FLAC -> "format-flac"
    }

/** 접히는 옵션 패널(prototype `<details>`). 음원 포맷이면 자막·자막 언어 비활성(F3). */
@Composable
private fun OptionsPanel(
    state: InputUi,
    onAction: (MainAction) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val subsLangError = SettingsError.SubsLangInvalid in state.optionErrors
    val maxNError = SettingsError.MaxNOutOfRange in state.optionErrors
    val color = MaterialTheme.colorScheme.surfaceVariant
    Surface(Modifier.fillMaxWidth().testTag("options-panel"), shape = MaterialTheme.shapes.medium, color = color) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            Text(stringResource(R.string.main_options), Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 12.dp))
            if (open) {
                SwitchRow("opt-subs", R.string.opt_subs, state.subsOn, state.subsEnabled) { onAction(MainAction.SetSubs(it)) }
                OptionRow(R.string.opt_subs_lang) {
                    val (lang, setLang) = rememberSyncedField(state.subsLang) { onAction(MainAction.SetSubsLang(it)) }
                    OutlinedTextField(
                        lang,
                        setLang,
                        Modifier.width(FIELD_WIDTH.dp).testTag("opt-subs-lang"),
                        enabled = state.subsEnabled,
                        isError = subsLangError,
                        singleLine = true,
                    )
                }
                if (subsLangError) ErrorText(SettingsError.SubsLangInvalid, Modifier)
                SwitchRow("opt-thumb", R.string.opt_thumb, state.thumbnail) { onAction(MainAction.SetThumbnail(it)) }
                SwitchRow("opt-structured", R.string.opt_structured, state.structured) { onAction(MainAction.SetStructured(it)) }
                OptionRow(R.string.opt_max_n) {
                    val (maxN, setMaxN) = rememberSyncedField(state.maxN) { onAction(MainAction.SetMaxN(it)) }
                    OutlinedTextField(
                        maxN,
                        setMaxN,
                        Modifier.width(FIELD_WIDTH.dp).testTag("opt-max-n"),
                        isError = maxNError,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                if (maxNError) ErrorText(SettingsError.MaxNOutOfRange, Modifier.testTag("opt-max-n-error"))
                SwitchRow("opt-single", R.string.opt_single, state.singleOnly) { onAction(MainAction.SetSingleOnly(it)) }
            }
        }
    }
}

@Composable
private fun OptionRow(
    @StringRes label: Int,
    control: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 8.dp))
        control()
    }
}

@Composable
private fun SwitchRow(
    tag: String,
    @StringRes label: Int,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    OptionRow(label) { Switch(checked, onChange, Modifier.testTag(tag), enabled = enabled) }
}

@Composable
private fun ErrorText(
    error: SettingsError,
    modifier: Modifier,
) {
    Text(
        stringResource(Texts.settingsError(error)),
        modifier.padding(bottom = 4.dp),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}

/**
 * 칸 글자를 로컬 TextFieldValue 로 들고(StateFlow 왕복 지연에 커서가 튀지 않게) 바뀐 글자만 [onChange] 로 보낸다.
 * [value] 가 보낸 적 없는 값으로 바뀌면(붙여넣기·추가 후 남은 줄·저장 뒤 정규화) 그 값으로 맞추고 커서를 끝에 둔다.
 * 늦게 돌아온 내 옛 값(echo)은 [SyncedField] 가 걸러 칸을 되돌리지 않는다.
 */
@Composable
private fun rememberSyncedField(
    value: String,
    onChange: (String) -> Unit,
): Pair<TextFieldValue, (TextFieldValue) -> Unit> {
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    var sync by remember { mutableStateOf(SyncedField()) }
    LaunchedEffect(value) {
        val (next, adopt) = sync.receive(value, field.text)
        sync = next
        if (adopt) field = TextFieldValue(value, TextRange(value.length))
    }
    return field to { next ->
        val changed = next.text != field.text
        field = next
        if (changed) {
            sync = sync.sent(next.text)
            onChange(next.text)
        }
    }
}

private const val FIELD_WIDTH = 96
