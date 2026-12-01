package io.github.gloriouslegacy.ytdownloader.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.gloriouslegacy.ytdownloader.engine.AppUpdateResult
import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.engine.QueueView
import io.github.gloriouslegacy.ytdownloader.engine.SettingsUpdate
import io.github.gloriouslegacy.ytdownloader.engine.UpdateResult
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 설정 화면 입력(D6 onAction 하나). [Edit] 는 설정 키 하나를 바꾸는 변환이다. */
sealed interface SettingsAction {
    sealed interface Edit : SettingsAction {
        /** 텍스트 칸이면 그 칸의 거부 코드(거부된 입력을 남길 자리), 스위치·선택이면 null. */
        val field: SettingsError? get() = null
        val text: String get() = ""

        fun apply(s: Settings): Settings
    }

    data class SetFormat(
        val format: Format,
    ) : Edit {
        override fun apply(s: Settings) = s.copy(format = format)
    }

    data class SetSubs(
        val on: Boolean,
    ) : Edit {
        override fun apply(s: Settings) = s.copy(subsOn = on)
    }

    data class SetSubsLang(
        override val text: String,
    ) : Edit {
        override val field = SettingsError.SubsLangInvalid

        override fun apply(s: Settings) = s.copy(subsLang = text)
    }

    data class SetThumbnail(
        val on: Boolean,
    ) : Edit {
        override fun apply(s: Settings) = s.copy(thumbnail = on)
    }

    data class SetStructured(
        val on: Boolean,
    ) : Edit {
        override fun apply(s: Settings) = s.copy(structured = on)
    }

    data class SetMaxN(
        override val text: String,
    ) : Edit {
        override val field = SettingsError.MaxNOutOfRange

        // 숫자가 아니거나 Int 를 넘으면 0 으로 넘겨 core SettingsRules 가 거부하게 한다(범위 규칙을 app 에 다시 쓰지 않음).
        override fun apply(s: Settings) = s.copy(maxN = text.toIntOrNull() ?: 0)
    }

    data class SetSingle(
        val on: Boolean,
    ) : Edit {
        override fun apply(s: Settings) = s.copy(singleOnly = on)
    }

    data class SetNotify(
        val on: Boolean,
    ) : Edit {
        override fun apply(s: Settings) = s.copy(notify = on)
    }

    data object UpdateYtDlp : SettingsAction

    data object ResetTools : SettingsAction

    data object CheckApp : SettingsAction

    /** 시스템 화면 열기 — ViewModel 이 아니라 [SettingsRoute] 가 Opener 로 처리한다. */
    data object AllowNotif : SettingsAction

    data class OpenRelease(
        val url: String,
    ) : SettingsAction
}

/** 엔진 흐름에 없는, 이 화면에서 생긴 상태. */
data class SettingsLocal(
    /** 저장 중이거나 거부된 텍스트 칸 입력(칸의 거부 코드 → 입력 그대로). 없으면 칸은 설정 값을 보인다. */
    val drafts: Map<SettingsError, String> = emptyMap(),
    /** 입력칸 아래 오류 문구를 보일 칸. */
    val errors: Set<SettingsError> = emptySet(),
    val toolWorking: Boolean = false,
    val update: UpdateResult? = null,
    val resetDenied: Boolean = false,
    val appChecking: Boolean = false,
    val appResult: AppUpdateResult? = null,
)

/** F1·F2 도구 영역 상태(코드만, 문구는 ToolsSection). */
data class ToolsUi(
    val versions: ToolVersions? = null,
    /** 큐에 대기·진행 항목이 있음 → 두 버튼 비활성 + 사유(F1·F2). */
    val busy: Boolean = false,
    /** 이 화면의 업데이트·다시 준비가 진행 중이거나 도구 준비·교체 중. */
    val working: Boolean = false,
    val needsNewApp: Boolean = false,
    val update: UpdateResult? = null,
    val resetDenied: Boolean = false,
) {
    val enabled: Boolean get() = !busy && !working

    companion object {
        fun from(
            queue: QueueView,
            tools: ToolsState,
            versions: ToolVersions?,
            needsNewApp: Boolean,
            local: SettingsLocal,
        ) = ToolsUi(
            versions = versions,
            busy = queue.items.any { it.state == ItemState.Waiting || it.state is ItemState.Running },
            working = local.toolWorking || tools == ToolsState.Preparing || tools == ToolsState.Updating,
            needsNewApp = needsNewApp,
            update = local.update,
            resetDenied = local.resetDenied,
        )
    }
}

/** 안내 문구(ToolsSection): 문자열 id, reason 이 있으면 그 문자열을 %1$s 로 넣는다("업데이트하지 못했어요: <사유>"). */
data class Note(
    @StringRes val id: Int,
    @StringRes val reason: Int? = null,
)

data class SettingsUiState(
    val settings: Settings = Settings(),
    val drafts: Map<SettingsError, String> = emptyMap(),
    val errors: Set<SettingsError> = emptySet(),
    val tools: ToolsUi = ToolsUi(),
    val appChecking: Boolean = false,
    val appResult: AppUpdateResult? = null,
) {
    val maxNText: String get() = drafts[SettingsError.MaxNOutOfRange] ?: settings.maxN.toString()
    val subsLangText: String get() = drafts[SettingsError.SubsLangInvalid] ?: settings.subsLang
}

/**
 * 저장 결과 반영: 그 칸이 거부되면 입력을 남기고 오류를 보이며, 저장·저장 실패(이전 값 유지)면 입력과 오류를 지운다.
 * 결과를 기다리는 사이 더 입력했으면 입력은 둔다(뒤 저장이 다시 정한다).
 */
fun SettingsLocal.after(
    edit: SettingsAction.Edit,
    result: SettingsUpdate,
): SettingsLocal {
    val field = edit.field ?: return this
    val rejected = result is SettingsUpdate.Rejected && field in result.errors
    return copy(
        drafts = if (rejected || drafts[field] != edit.text) drafts else drafts - field,
        errors = if (rejected) errors + field else errors - field,
    )
}

/** F9 설정 화면(D6): 엔진 호출·표시 변환만. */
class SettingsViewModel(
    private val engine: Engine,
) : ViewModel() {
    private val local = MutableStateFlow(SettingsLocal())
    private val saveFailedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** 토스트 "설정을 저장하지 못했어요"(F9). */
    val saveFailed: SharedFlow<Unit> = saveFailedFlow.asSharedFlow()

    private val tools =
        combine(engine.queue, engine.tools, engine.toolVersions, engine.ytDlpNeedsNewApp, local, ToolsUi::from)

    val state: StateFlow<SettingsUiState> =
        combine(engine.settings, tools, local) { s, t, l -> SettingsUiState(s, l.drafts, l.errors, t, l.appChecking, l.appResult) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsUiState(engine.settings.value))

    fun onAction(action: SettingsAction) {
        when (action) {
            is SettingsAction.Edit -> {
                // 입력칸은 저장 결과를 기다리지 않고 바로 입력을 보인다(빠른 입력에서 글자가 사라지지 않게).
                action.field?.let { f -> local.update { it.copy(drafts = it.drafts + (f to action.text)) } }
                viewModelScope.launch {
                    val result = engine.updateSettings(action::apply)
                    local.update { it.after(action, result) }
                    if (result is SettingsUpdate.Failed) saveFailedFlow.tryEmit(Unit)
                }
            }
            SettingsAction.UpdateYtDlp ->
                viewModelScope.launch {
                    local.update { it.copy(toolWorking = true, update = null, resetDenied = false) }
                    val result = engine.updateYtDlp()
                    local.update { it.copy(toolWorking = false, update = result) }
                }
            SettingsAction.ResetTools ->
                viewModelScope.launch {
                    local.update { it.copy(toolWorking = true, update = null, resetDenied = false) }
                    val reset = engine.resetTools()
                    local.update { it.copy(toolWorking = false, resetDenied = !reset) }
                }
            SettingsAction.CheckApp ->
                viewModelScope.launch {
                    local.update { it.copy(appChecking = true) }
                    val result = engine.appUpdate.check(manual = true)
                    local.update { it.copy(appChecking = false, appResult = result) }
                }
            SettingsAction.AllowNotif, is SettingsAction.OpenRelease -> Unit
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
