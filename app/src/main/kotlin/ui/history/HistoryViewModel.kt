package io.github.gloriouslegacy.ytdownloader.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.gloriouslegacy.ytdownloader.App
import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import io.github.gloriouslegacy.ytdownloader.system.OpenResult
import io.github.gloriouslegacy.ytdownloader.system.OpenTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

sealed interface HistoryAction {
    /** 행 탭: 단일 완료는 파일, 재생목록은 폴더, 실패는 아무것도 안 함. */
    data class Open(
        val id: Long,
    ) : HistoryAction

    data class ShowMenu(
        val id: Long,
    ) : HistoryAction

    data object HideMenu : HistoryAction

    data class Share(
        val id: Long,
    ) : HistoryAction

    data class Requeue(
        val id: Long,
    ) : HistoryAction

    data class Delete(
        val id: Long,
    ) : HistoryAction

    data object AskClear : HistoryAction

    data object CancelClear : HistoryAction

    data object ConfirmClear : HistoryAction
}

/**
 * F8 기록 화면(D6). Intent 실행은 앱 Context 를 묶은 함수로 받아 VM 에 Context 를 두지 않는다.
 * 파일 없음 판정은 [열기] 때 Engine.isMissing 으로 하고, 그 결과는 프로세스 동안 메모리에만 둔다.
 */
class HistoryViewModel(
    private val engine: Engine,
    private val openFile: (String) -> OpenResult,
    private val openFolder: (String) -> OpenResult,
    private val share: (String) -> OpenResult,
    zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {
    private val missing = MutableStateFlow(emptySet<Long>())
    private val menuFor = MutableStateFlow<Long?>(null)
    private val confirmClear = MutableStateFlow(false)
    private val mutableMessages = MutableSharedFlow<HistoryMessage>(extraBufferCapacity = MESSAGE_BUFFER)
    val messages: SharedFlow<HistoryMessage> = mutableMessages

    val state: StateFlow<HistoryUiState> =
        combine(engine.history, missing, menuFor, confirmClear) { entries, gone, menu, ask ->
            HistoryUiState.from(entries, gone, zone, menu, ask)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HistoryUiState())

    fun onAction(action: HistoryAction) {
        // 행 메뉴는 메뉴 열기 말고는 어떤 조작에도 닫힌다.
        if (action !is HistoryAction.ShowMenu) menuFor.value = null
        when (action) {
            is HistoryAction.Open -> withEntry(action.id) { open(it) }
            is HistoryAction.ShowMenu -> menuFor.value = action.id
            HistoryAction.HideMenu -> Unit
            is HistoryAction.Share ->
                withEntry(action.id) { e -> e.location?.uri?.let { handle(e.id, withContext(Dispatchers.IO) { share(it) }) } }
            is HistoryAction.Requeue ->
                withEntry(action.id) { e ->
                    val warning = requeueWarning(engine.enqueue(e.url, Origin.App, e.format))
                    if (warning != null) mutableMessages.tryEmit(HistoryMessage.RequeueWarning(warning))
                }
            is HistoryAction.Delete -> save { engine.deleteHistory(action.id) }
            HistoryAction.AskClear -> confirmClear.value = true
            HistoryAction.CancelClear -> confirmClear.value = false
            HistoryAction.ConfirmClear -> {
                confirmClear.value = false
                save { engine.clearHistory() }
            }
        }
    }

    private fun withEntry(
        id: Long,
        block: suspend (HistoryEntry) -> Unit,
    ) {
        val entry = engine.history.value.firstOrNull { it.id == id } ?: return
        viewModelScope.launch { block(entry) }
    }

    // Opener 는 contentResolver.getType(동기 IPC)·startActivity 를 하므로 Main 밖(IO)에서 부른다.
    private suspend fun open(entry: HistoryEntry) {
        val result =
            when (val target = OpenTarget.of(entry)) {
                OpenTarget.None -> return
                is OpenTarget.Folder -> withContext(Dispatchers.IO) { openFolder(target.path) }
                // isMissing 확인 실패(Err)면 열기를 시도하고, 정말 지워졌으면 Opener 가 Missing 을 낸다.
                is OpenTarget.File ->
                    if (engine.isMissing(entry) == IoResult.Ok(true)) {
                        OpenResult.Missing
                    } else {
                        withContext(Dispatchers.IO) { openFile(target.uri) }
                    }
            }
        handle(entry.id, result)
    }

    private fun handle(
        id: Long,
        result: OpenResult,
    ) {
        when (result) {
            OpenResult.Opened -> Unit
            OpenResult.NoApp -> mutableMessages.tryEmit(HistoryMessage.NoApp)
            OpenResult.Missing -> missing.update { it + id }
            is OpenResult.FolderHint -> mutableMessages.tryEmit(HistoryMessage.FolderHint(result.path))
        }
    }

    private fun save(write: suspend () -> IoResult<Unit>) {
        viewModelScope.launch {
            if (write() is IoResult.Err) mutableMessages.tryEmit(HistoryMessage.SaveFailed)
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val MESSAGE_BUFFER = 8

        val Factory: ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as App
                    val opener = app.container.opener
                    HistoryViewModel(
                        app.container.engine,
                        openFile = { opener.openFile(app, it) },
                        openFolder = { opener.openFolder(app, it) },
                        share = { opener.share(app, it) },
                    )
                }
            }
    }
}
