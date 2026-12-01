package io.github.gloriouslegacy.ytdownloader.ui.main

import android.content.ClipData
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.gloriouslegacy.ytdownloader.App
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.system.NotifPermission
import kotlinx.coroutines.CancellationException

private val Gutter = 16.dp

/** 큐 탭 본문(D6 Route, F3·F5·F7·F10). 상단 바·하단 탭은 Nav 가 감싼다. */
@Composable
fun MainRoute(
    modifier: Modifier = Modifier,
    vm: MainViewModel = viewModel(factory = MainViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val opener = (context.applicationContext as App).container.opener
    MainMessages(vm)
    NotifPermissionEffects(vm, active = state.summary.running > 0)
    // Opener 결과(NoApp 등)는 Opener 가 로그로 남긴다.
    MainScreen(
        state,
        vm::onAction,
        onOpenRelease = { opener.openBrowser(context, it) },
        onAllowNotif = { opener.openNotificationSettings(context) },
        modifier = modifier,
    )
}

/** CopyLog → 클립보드(실패는 토스트 없이 로그만), SettingsSaveFailed → 토스트(toast-settings-save-failed). */
@Composable
private fun MainMessages(vm: MainViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val clipLabel = stringResource(R.string.log_title)
    LaunchedEffect(vm) {
        vm.messages.collect { message ->
            when (message) {
                is MainMessage.CopyLog ->
                    runCatching { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(clipLabel, message.text))) }.onFailure { e ->
                        if (e is CancellationException) throw e
                        val fields = mapOf("result" to "failed", "chars" to message.text.length, "detail" to e.toString())
                        (context.applicationContext as App).container.logger.log(LogLevel.Warn, "log.copy", fields)
                    }
                MainMessage.SettingsSaveFailed ->
                    Toast.makeText(context, R.string.toast_settings_save_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/**
 * F10: 화면이 다시 보일 때마다 알림 가능 여부를 VM 에 알린다(시스템 설정에서 돌아온 경우 포함).
 * 큐에 진행 항목이 생기면 프로세스당 1회 POST_NOTIFICATIONS 를 요청한다(app-plan D8, 요청 여부는 NotifPermission 이 지킴).
 */
@Composable
private fun NotifPermissionEffects(
    vm: MainViewModel,
    active: Boolean,
) {
    val context = LocalContext.current
    val refresh = { vm.onAction(MainAction.NotifPermissionChanged(NotifPermission.enabled(context))) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    LifecycleResumeEffect(vm) {
        refresh()
        onPauseOrDispose {}
    }
    LaunchedEffect(active) {
        if (active && NotifPermission.claimRequest(context)) launcher.launch(NotifPermission.PERMISSION)
    }
}

/** 메인 화면 전체를 스크롤 하나로: 배너 → 입력·포맷·옵션 → 큐 → 로그(prototype main.html 순서). */
@Composable
fun MainScreen(
    state: MainUiState,
    onAction: (MainAction) -> Unit,
    onOpenRelease: (String) -> Unit,
    onAllowNotif: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(Gutter),
        verticalArrangement = Arrangement.spacedBy(Gutter),
    ) {
        if (state.banners.isNotEmpty()) item { Banners(state.banners, onAction, onOpenRelease, onAllowNotif) }
        item { InputSection(state.inputUi(), onAction) }
        queueItems(state.summary, state.stopped, state.rows, onAction)
        item { LogPanel(state.logs, onAction) }
    }
}
