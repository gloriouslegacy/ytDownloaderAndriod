package io.github.gloriouslegacy.ytdownloader.ui.main

import android.content.ClipData
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.gloriouslegacy.ytdownloader.App
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.system.NotifPermission
import io.github.gloriouslegacy.ytdownloader.ui.common.AppTopBar
import io.github.gloriouslegacy.ytdownloader.ui.common.rememberFormatMemory
import io.github.gloriouslegacy.ytdownloader.ui.history.windowTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val Gutter = 16.dp

/** 목록 아래 여백: FAB 높이 56 + 위아래 16. 끝까지 내리면 마지막 행이 FAB 위로 올라온다. */
private val FabSpace = 88.dp

private enum class OpenSheet { Add, Log }

/** 큐 탭(D6 Route, F3·F5·F7·F10·F17): 상단 바, 목록, FAB, 추가·로그 시트. 하단 탭은 Nav 가 감싼다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainRoute(
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    vm: MainViewModel = viewModel(factory = MainViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val opener = (context.applicationContext as App).container.opener
    val listState = rememberLazyListState()
    val formats = rememberFormatMemory(state.saved.format)
    var open by rememberSaveable { mutableStateOf<OpenSheet?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) open = null } }
    MainMessages(vm, onAdded = { if (open == OpenSheet.Add) close() })
    NotifPermissionEffects(vm, active = state.summary.running > 0)
    Scaffold(
        modifier,
        topBar = { MainTopBar(state.canClearDone, vm::onAction, onLog = { open = OpenSheet.Log }, onSettings) },
        floatingActionButton = {
            AddFab(listState) {
                vm.onAction(MainAction.OpenAddSheet)
                open = OpenSheet.Add
            }
        },
        // safeDrawing 에서 키보드만 뺀다. 키보드는 시트 것이라 뒤의 FAB 이 밀려 올라가지 않게.
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { padding ->
        MainScreen(state, listState, vm::onAction, Modifier.padding(padding)) {
            // Opener 결과(NoApp 등)는 Opener 가 로그로 남긴다.
            Banners(
                state.banners,
                vm::onAction,
                onOpenRelease = { opener.openBrowser(context, it) },
                onAllowNotif = { opener.openNotificationSettings(context) },
            )
        }
    }
    when (open) {
        OpenSheet.Add -> AddSheet(state.inputUi(), formats, sheetState, vm::onAction, close)
        OpenSheet.Log -> LogSheet(state.logs, sheetState, vm::onAction, close)
        null -> Unit
    }
}

/** 설정 버튼과 더보기 메뉴([끝난 항목 지우기]·[로그]). */
@Composable
private fun MainTopBar(
    canClearDone: Boolean,
    onAction: (MainAction) -> Unit,
    onLog: () -> Unit,
    onSettings: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    AppTopBar(stringResource(R.string.app_name)) {
        IconButton(onSettings, Modifier.testTag("btn-settings")) {
            Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.nav_settings))
        }
        Box {
            IconButton({ menu = true }, Modifier.testTag("btn-more")) {
                Icon(painterResource(R.drawable.ic_more), stringResource(R.string.common_more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.queue_clear_done)) },
                    onClick = {
                        menu = false
                        onAction(MainAction.Command(QueueInput.ClearDone))
                    },
                    modifier = Modifier.windowTag("btn-clear-done"),
                    enabled = canClearDone,
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.log_title)) },
                    onClick = {
                        menu = false
                        onLog()
                    },
                    modifier = Modifier.windowTag("menu-log"),
                )
            }
        }
    }
}

/** [링크 추가]: 목록 맨 위에서만 글자까지, 내리면 아이콘만. */
@Composable
private fun AddFab(
    listState: LazyListState,
    onClick: () -> Unit,
) {
    val expanded by remember { derivedStateOf { listState.atTop() } }
    ExtendedFloatingActionButton(
        text = { Text(stringResource(R.string.main_add_link)) },
        icon = { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.main_add_link)) },
        onClick = onClick,
        modifier = Modifier.testTag("btn-add-link"),
        expanded = expanded,
        shape = CircleShape,
    )
}

private fun LazyListState.atTop(): Boolean = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

/** CopyLog → 클립보드(실패는 토스트 없이 로그만), SettingsSaveFailed → 토스트(toast-settings-save-failed). */
@Composable
private fun MainMessages(
    vm: MainViewModel,
    onAdded: () -> Unit,
) {
    val added by rememberUpdatedState(onAdded)
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val clipLabel = stringResource(R.string.log_title)
    LaunchedEffect(vm) {
        vm.messages.collect { message ->
            when (message) {
                MainMessage.Added -> added()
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

/** 본문 전체를 스크롤 하나로: 배너 → 요약 줄 → 큐(F17). [banners] 는 배너가 있을 때만 그린다. */
@Composable
fun MainScreen(
    state: MainUiState,
    listState: LazyListState,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier,
    banners: @Composable () -> Unit,
) {
    // 목록은 첫 항목의 key 를 따라가므로 위에 배너·요약 줄이 생기면 화면이 내려간다. 맨 위를 보고 있었으면 맨 위에 둔다.
    SideEffect { if (listState.atTop()) listState.requestScrollToItem(0) }
    LazyColumn(
        modifier.fillMaxSize().testTag("queue-list"),
        state = listState,
        contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = FabSpace),
        verticalArrangement = if (state.rows.isEmpty()) CenterLast else Arrangement.Top,
    ) {
        if (state.banners.isNotEmpty()) item { banners() }
        queueItems(state, onAction)
    }
}
