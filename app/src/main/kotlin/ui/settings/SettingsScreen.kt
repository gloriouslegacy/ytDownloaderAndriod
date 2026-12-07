package io.github.gloriouslegacy.ytdownloader.ui.settings

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.gloriouslegacy.ytdownloader.App
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.system.NotifPermission
import io.github.gloriouslegacy.ytdownloader.ui.common.AppTopBar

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
        topBar = { AppTopBar(stringResource(R.string.nav_settings), onBack, "btn-settings-back") },
        snackbarHost = { SnackbarHost(snackbar, Modifier.testTag("toast-settings-save-failed")) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            DefaultsSection(state, onAction)
            NotifSection(state.settings.notify, notifEnabled, onAction)
            ToolsSection(state.tools, state.settings.ytdlpLastCheck, onAction)
            // 파라미터 6개 상한(detekt LongParameterList) 때문에 라우트가 아닌 여기서 기기 ABI 를 읽는다.
            AppInfoSection(state.appChecking, state.appResult, remember { Build.SUPPORTED_ABIS.toList() }, onAction)
        }
    }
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
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("set-notif-perm-off"),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 8.dp, bottom = 4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(painterResource(R.drawable.ic_bell), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.common_notif_off), style = MaterialTheme.typography.bodyMedium)
                }
                TextButton({ onAction(SettingsAction.AllowNotif) }, Modifier.align(Alignment.End).testTag("btn-set-notif-allow")) {
                    Text(stringResource(R.string.common_allow))
                }
            }
        }
    }
}

/** 행 전체가 스위치 하나다: 어디를 눌러도 바뀌고 TalkBack 이 이름·설명·상태를 함께 읽는다. */
@Composable
internal fun SwitchRow(
    @StringRes label: Int,
    checked: Boolean,
    tag: String,
    @StringRes desc: Int? = null,
    onChange: (Boolean) -> Unit,
) {
    SettingRow(
        stringResource(label),
        Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange).testTag(tag),
        sub = desc?.let { { SubText(stringResource(it)) } },
    ) { Switch(checked, onCheckedChange = null) }
}

/** 왼쪽 라벨(+ 보조 줄) · 오른쪽 조작 한 줄. 좌우 여백이 안에 있어 [modifier] 의 누름 효과가 화면 폭을 채운다. */
@Composable
internal fun SettingRow(
    label: String,
    modifier: Modifier = Modifier,
    labelModifier: Modifier = Modifier,
    sub: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = if (sub == null) 56.dp else 72.dp).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, labelModifier, style = MaterialTheme.typography.bodyLarge)
            sub?.invoke()
        }
        trailing()
    }
}

/** 라벨 아래 보조 줄(설명·버전). */
@Composable
internal fun SubText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun SectionTitle(
    @StringRes id: Int,
) {
    Text(
        stringResource(id),
        Modifier.padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}
