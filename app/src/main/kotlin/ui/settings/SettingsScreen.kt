package io.github.gloriouslegacy.ytdownloader.ui.settings

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.gloriouslegacy.ytdownloader.App
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import io.github.gloriouslegacy.ytdownloader.system.NotifPermission
import io.github.gloriouslegacy.ytdownloader.ui.Texts

/** 설정 화면 진입점(D6 Route): ViewModel·알림 권한 상태를 모아 [SettingsScreen] 에 넘긴다. 뒤로 가기는 호출자(내비게이션)가 정한다. */
@Composable
fun SettingsRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as App).container
    val vm: SettingsViewModel = viewModel { SettingsViewModel(container.engine) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val saveFailedText = stringResource(R.string.toast_settings_save_failed)
    LaunchedEffect(vm) { vm.saveFailed.collect { snackbar.showSnackbar(saveFailedText) } }
    // 시스템 알림 설정에서 돌아오면 다시 읽는다(F10 [허용하기]).
    var notifEnabled by remember { mutableStateOf(NotifPermission.enabled(context)) }
    LifecycleResumeEffect(Unit) {
        notifEnabled = NotifPermission.enabled(context)
        onPauseOrDispose {}
    }
    SettingsScreen(state, notifEnabled, snackbar, onBack) { action ->
        // Opener 결과(NoApp 등)는 Opener 가 로그로 남긴다.
        when (action) {
            SettingsAction.AllowNotif -> container.opener.openNotificationSettings(context)
            is SettingsAction.OpenRelease -> container.opener.openBrowser(context, action.url)
            else -> vm.onAction(action)
        }
    }
}

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    notifEnabled: Boolean,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onAction: (SettingsAction) -> Unit,
) {
    Scaffold(
        topBar = { SettingsBar(onBack) },
        snackbarHost = { SnackbarHost(snackbar, Modifier.testTag("toast-settings-save-failed")) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            DefaultsSection(state, onAction)
            NotifSection(state.settings.notify, notifEnabled, onAction)
            ToolsSection(state.tools, state.settings.ytdlpLastCheck, onAction)
            // 파라미터 6개 상한(detekt LongParameterList) 때문에 라우트가 아닌 여기서 기기 ABI 를 읽는다.
            AppInfoSection(state.appChecking, state.appResult, remember { Build.SUPPORTED_ABIS.toList() }, onAction)
        }
    }
}

@Composable
private fun SettingsBar(onBack: () -> Unit) {
    val back = stringResource(R.string.nav_back)
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("btn-settings-back").semantics { contentDescription = back }) {
            Text(BACK_ARROW, style = MaterialTheme.typography.titleLarge)
        }
        Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.titleLarge)
    }
}

/** F9 다운로드 기본값(메인 화면 옵션과 같은 값). */
@Composable
private fun DefaultsSection(
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
) {
    val s = state.settings
    SectionTitle(R.string.settings_defaults)
    SettingRow(stringResource(R.string.settings_default_format)) { FormatPicker(s.format, onAction) }
    SwitchRow(R.string.opt_subs, s.subsOn, "set-subs") { onAction(SettingsAction.SetSubs(it)) }
    InputRow(SettingsError.SubsLangInvalid, state, onAction)
    SwitchRow(R.string.opt_thumb, s.thumbnail, "set-thumb") { onAction(SettingsAction.SetThumbnail(it)) }
    SwitchRow(R.string.opt_structured, s.structured, "set-structured") { onAction(SettingsAction.SetStructured(it)) }
    InputRow(SettingsError.MaxNOutOfRange, state, onAction)
    SwitchRow(R.string.opt_single, s.singleOnly, "set-single") { onAction(SettingsAction.SetSingle(it)) }
}

@Composable
private fun FormatPicker(
    format: Format,
    onAction: (SettingsAction) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    // 기본 포맷 목록의 영상 포맷은 "(mp4)" 를 붙인다(Texts.format 주석).
    val labels =
        Format.entries.associateWith { f ->
            stringResource(Texts.format(f)).let { if (f.isAudio) it else stringResource(R.string.format_video_option, it) }
        }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("set-default-format")) { Text(labels.getValue(format)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            labels.forEach { (f, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    onAction(SettingsAction.SetFormat(f))
                })
            }
        }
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
    val error = field in state.errors
    OutlinedTextField(
        value = if (maxN) state.maxNText else state.subsLangText,
        onValueChange = { onAction(if (maxN) SettingsAction.SetMaxN(it) else SettingsAction.SetSubsLang(it)) },
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag(tag),
        label = { Text(stringResource(if (maxN) R.string.opt_max_n else R.string.opt_subs_lang)) },
        isError = error,
        supportingText =
            if (error) {
                { Text(stringResource(Texts.settingsError(field)), Modifier.testTag("$tag-error")) }
            } else {
                null
            },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (maxN) KeyboardType.Number else KeyboardType.Ascii),
    )
}

/** F9·F10 알림: 완료·실패 알림 스위치, 알림이 꺼져 있으면 허용 안내. */
@Composable
private fun NotifSection(
    notify: Boolean,
    notifEnabled: Boolean,
    onAction: (SettingsAction) -> Unit,
) {
    SectionTitle(R.string.settings_notif)
    SwitchRow(R.string.settings_notif_switch, notify, "set-notif") { onAction(SettingsAction.SetNotify(it)) }
    if (!notifEnabled) {
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("set-notif-perm-off")) {
            Column(Modifier.padding(12.dp)) {
                Text(stringResource(R.string.common_notif_off))
                OutlinedButton(onClick = { onAction(SettingsAction.AllowNotif) }, modifier = Modifier.testTag("btn-set-notif-allow")) {
                    Text(stringResource(R.string.common_allow))
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    @StringRes label: Int,
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
) {
    SettingRow(stringResource(label)) { Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag(tag)) }
}

/** 왼쪽 라벨(+ 보조 줄) · 오른쪽 조작 한 줄. ToolsSection·AppInfoSection 도 쓴다. */
@Composable
internal fun SettingRow(
    label: String,
    sub: @Composable () -> Unit = {},
    trailing: @Composable RowScope.() -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            sub()
        }
        trailing()
    }
}

@Composable
internal fun SectionTitle(
    @StringRes id: Int,
) {
    Text(
        stringResource(id),
        Modifier.padding(top = 16.dp, bottom = 4.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
    )
}

private const val BACK_ARROW = "←"
