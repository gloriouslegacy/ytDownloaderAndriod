package io.github.gloriouslegacy.ytdownloader.ui.main

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.gloriouslegacy.ytdownloader.App
import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.engine.EnqueueOutcome
import io.github.gloriouslegacy.ytdownloader.engine.SettingsUpdate
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import io.github.gloriouslegacy.ytdownloader.rules.UrlIntake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 메인 화면 명령(app-plan D6: onAction 하나). */
sealed interface MainAction {
    data class InputChanged(
        val text: String,
    ) : MainAction

    /** [붙여넣기](F3): 클립보드 텍스트를 입력창 끝에 줄로 덧붙인다. 비었거나 텍스트가 아니면 null — 아무것도 하지 않음. */
    data class Paste(
        val clip: String?,
    ) : MainAction

    /** 추가 시트 열기(F17): 지난 시트의 경고를 지운다. 닫은 뒤 늦게 온 결과까지 지우려고 닫을 때가 아니라 열 때 한다. */
    data object OpenAddSheet : MainAction

    data object AddToQueue : MainAction

    /** 행 [건너뛰기]·[삭제]·[재시도], [전체 중지]·[재개]·[끝난 항목 지우기](F5): QueueInput.Skip/Delete/Retry/StopAll/Resume/ClearDone. */
    data class Command(
        val input: QueueInput,
    ) : MainAction

    /** 도구 배너 [재시도](F1). */
    data object RetryTools : MainAction

    /** 로그 [복사](F7): 지금 로그 전체를 [MainMessage.CopyLog] 로 낸다. */
    data object CopyLog : MainAction

    /** 로그 [지우기](F7): QueueInput.ClearLogs — 확인 창 없이 버퍼를 비운다. */
    data object ClearLog : MainAction

    /** 알림을 보낼 수 있는지(F10, NotifPermission.enabled). 화면이 다시 보일 때마다 보낸다. */
    data class NotifPermissionChanged(
        val enabled: Boolean,
    ) : MainAction

    /** 포맷·옵션(F3) — 바로 설정 다운로드 기본값으로 저장한다(F9). */
    sealed interface Option : MainAction

    data class SetFormat(
        val format: Format,
    ) : Option

    data class SetSubs(
        val on: Boolean,
    ) : Option

    data class SetSubsLang(
        val text: String,
    ) : Option

    data class SetThumbnail(
        val on: Boolean,
    ) : Option

    data class SetStructured(
        val on: Boolean,
    ) : Option

    data class SetMaxN(
        val text: String,
    ) : Option

    data class SetSingleOnly(
        val on: Boolean,
    ) : Option
}

/** 일회성 메시지(토스트·클립보드·시트 닫기). 문구는 Composable 이 정한다. */
sealed interface MainMessage {
    /** [큐에 추가]가 경고 없이 끝남(F17) → 추가 시트를 닫는다. */
    data object Added : MainMessage

    data class CopyLog(
        val text: String,
    ) : MainMessage

    /** R.string.toast_settings_save_failed. */
    data object SettingsSaveFailed : MainMessage
}

/** 로그 [복사](F7) 글자: 줄을 잇고 [max] 자를 넘으면 마지막 [max] 자만 남겨 앞에 `…`(클립보드 바인더 한도 약 1MB). */
fun logClipText(
    logs: List<String>,
    max: Int = LOG_CLIP_MAX,
): String {
    val text = logs.joinToString("\n")
    return if (text.length <= max) text else "…" + text.takeLast(max)
}

private const val LOG_CLIP_MAX = 200_000

/**
 * [큐에 추가] 결과의 F3 경고. 엔진 경고 이벤트는 기록 [다시 큐에]와 구분되지 않아 줄 수로 가른다(F17):
 * 남은 줄은 한도 초과와 URL 아님, 추가되지도 남지도 않은 줄은 중복.
 */
private fun addWarnings(
    text: String,
    outcome: EnqueueOutcome,
): Map<IntakeWarning, Int> {
    val lines = text.lineSequence().count(String::isNotBlank)
    val overLimit = (lines - UrlIntake.MAX_LINES).coerceAtLeast(0)
    return mapOf(
        IntakeWarning.NotUrl to outcome.remaining.size - overLimit,
        IntakeWarning.Duplicate to lines - outcome.added - outcome.remaining.size,
        IntakeWarning.OverLimit to overLimit,
    ).filterValues { it > 0 }
}

/** 메인 화면(app-plan D6): 엔진 흐름 + [MainInputs] → [MainUiState.from], 명령은 [onAction] 하나. */
class MainViewModel(
    private val engine: Engine,
    private val logger: Logger,
    abis: List<String> = emptyList(),
) : ViewModel() {
    private val inputs = MutableStateFlow(MainInputs(appUpdate = engine.appUpdate.latest.value, abis = abis))
    private val messageFlow = MutableSharedFlow<MainMessage>(extraBufferCapacity = MESSAGE_BUFFER)
    val messages: SharedFlow<MainMessage> = messageFlow.asSharedFlow()

    // [큐에 추가] 처리 중(연타 가드) — 끝날 때까지 canAdd 를 끈다.
    private val adding = MutableStateFlow(false)
    private var addSeq = 0

    val state: StateFlow<MainUiState> =
        combine(engine.queue, engine.logs, engine.tools, engine.settings, inputs, MainUiState::from)
            .combine(adding) { s, busy -> if (busy) s.copy(canAdd = false) else s }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                MainUiState.from(engine.queue.value, engine.logs.value, engine.tools.value, engine.settings.value, inputs.value),
            )

    init {
        viewModelScope.launch { engine.appUpdate.latest.collect { u -> inputs.update { it.copy(appUpdate = u) } } }
        // F1: 준비 중 → 준비됨으로 바뀌면 "준비 완료"를 3초 보인다.
        viewModelScope.launch {
            var prev: ToolsState? = null
            engine.tools.collectLatest { cur ->
                val flash = prev == ToolsState.Preparing && cur == ToolsState.Ready
                prev = cur
                inputs.update { it.copy(toolsReadyFlash = flash) }
                if (flash) {
                    delay(READY_FLASH_MS)
                    inputs.update { it.copy(toolsReadyFlash = false) }
                }
            }
        }
    }

    fun onAction(action: MainAction) {
        when (action) {
            is MainAction.InputChanged -> inputs.update { it.copy(urls = action.text) }
            is MainAction.Paste -> paste(action.clip)
            MainAction.OpenAddSheet -> inputs.update { it.copy(warnings = emptyMap()) }
            MainAction.AddToQueue -> addToQueue()
            is MainAction.Command -> engine.command(action.input)
            MainAction.RetryTools -> viewModelScope.launch { engine.prepareTools() }
            MainAction.CopyLog -> messageFlow.tryEmit(MainMessage.CopyLog(logClipText(engine.logs.value)))
            MainAction.ClearLog -> engine.command(QueueInput.ClearLogs)
            is MainAction.NotifPermissionChanged -> inputs.update { it.copy(notifEnabled = action.enabled) }
            is MainAction.Option -> onOption(action)
        }
    }

    private fun paste(clip: String?) {
        if (clip.isNullOrBlank()) return
        inputs.update {
            val head = it.urls.trimEnd('\n')
            it.copy(urls = if (head.isBlank()) clip else "$head\n$clip")
        }
    }

    // 추가된 줄은 지우고 남길 줄만 둔다(F3). 그 사이 사용자가 입력을 고쳤으면 고친 글자를 덮어쓰지 않는다.
    // enqueue 가 실패하면 입력을 그대로 두고 로그만 남긴다(앱 종료 방지).
    private fun addToQueue() {
        if (adding.value || !state.value.canAdd) return
        adding.value = true
        val text = inputs.value.urls
        val op = "enqueue-${++addSeq}"
        inputs.update { it.copy(warnings = emptyMap()) }
        viewModelScope.launch {
            runCatching { engine.enqueue(text, Origin.App) }
                .onSuccess { outcome ->
                    inputs.update { if (it.urls == text) it.copy(urls = outcome.remaining.joinToString("\n")) else it }
                    // 거부(그 사이 도구 교체 시작)는 경고가 아니지만 추가된 것도 없어 시트를 남긴다.
                    if (!outcome.rejected) {
                        val warnings = addWarnings(text, outcome)
                        inputs.update { it.copy(warnings = warnings) }
                        if (warnings.isEmpty()) messageFlow.tryEmit(MainMessage.Added)
                    }
                }.onFailure { e ->
                    if (e is CancellationException) throw e
                    logger.log(LogLevel.Error, "enqueue", mapOf("op" to op, "result" to "failed", "detail" to e.toString()))
                }
            adding.value = false
        }
    }

    // 칸 글자(자막 언어·최대 N)는 저장될 때까지 초안으로 두고, 저장되면 같은 글자일 때만 초안·오류를 지운다(저장은 Mutex 순서대로 끝난다).
    private fun onOption(option: MainAction.Option) {
        when (option) {
            is MainAction.SetFormat -> save { it.copy(format = option.format) }
            is MainAction.SetSubs -> save { it.copy(subsOn = option.on) }
            is MainAction.SetThumbnail -> save { it.copy(thumbnail = option.on) }
            is MainAction.SetStructured -> save { it.copy(structured = option.on) }
            is MainAction.SetSingleOnly -> save { it.copy(singleOnly = option.on) }
            is MainAction.SetSubsLang -> {
                val err = SettingsError.SubsLangInvalid
                inputs.update { it.copy(subsLangDraft = option.text, optionErrors = it.optionErrors - err) }
                save({ if (it.subsLangDraft == option.text) it.copy(subsLangDraft = null, optionErrors = it.optionErrors - err) else it }) {
                    it.copy(subsLang = option.text)
                }
            }
            is MainAction.SetMaxN -> {
                val err = SettingsError.MaxNOutOfRange
                val n = option.text.toIntOrNull()
                inputs.update {
                    it.copy(maxNDraft = option.text, optionErrors = if (n == null) it.optionErrors + err else it.optionErrors - err)
                }
                if (n != null) {
                    save({ if (it.maxNDraft == option.text) it.copy(maxNDraft = null, optionErrors = it.optionErrors - err) else it }) {
                        it.copy(maxN = n)
                    }
                }
            }
        }
    }

    private fun save(
        onSaved: (MainInputs) -> MainInputs = { it },
        transform: (Settings) -> Settings,
    ) {
        viewModelScope.launch {
            when (val result = engine.updateSettings(transform)) {
                SettingsUpdate.Saved -> inputs.update(onSaved)
                is SettingsUpdate.Rejected -> inputs.update { it.copy(optionErrors = it.optionErrors + result.errors) }
                is SettingsUpdate.Failed -> messageFlow.tryEmit(MainMessage.SettingsSaveFailed)
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as App
                    MainViewModel(app.container.engine, app.container.logger, Build.SUPPORTED_ABIS.toList())
                }
            }

        private const val STOP_TIMEOUT_MS = 5_000L
        private const val READY_FLASH_MS = 3_000L
        private const val MESSAGE_BUFFER = 8
    }
}
