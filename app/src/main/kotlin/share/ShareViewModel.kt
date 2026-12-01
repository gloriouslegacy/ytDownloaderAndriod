package io.github.gloriouslegacy.ytdownloader.share

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.engine.QueueEvent
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import io.github.gloriouslegacy.ytdownloader.rules.ShareText
import io.github.gloriouslegacy.ytdownloader.ui.TextRes
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** F4 시트의 도구 안내(F1·F2). 준비 전·준비 중·교체 중은 Preparing, 준비 실패는 Failed + [앱 열기]. */
enum class ToolsNotice(
    @StringRes val text: Int,
    val openApp: Boolean,
) {
    Preparing(R.string.share_tools_preparing, openApp = false),
    Failed(R.string.share_tools_failed, openApp = true),
}

/**
 * F4 시트 표시 상태(순수). [picked] 는 시트에서 고른 포맷으로 enqueue 의 format 인자로만 간다(null = 설정 포맷, 설정은 바꾸지 않음).
 * [settingsFormat] 은 F9 현재 값 — 공유로 프로세스가 막 떠 설정을 읽기 전이면 읽은 뒤 값으로 바뀐다.
 */
data class ShareUiState(
    val urls: List<String>,
    val picked: Format?,
    val settingsFormat: Format,
    val tools: ToolsState,
    val starting: Boolean = false,
) {
    val sheetVisible: Boolean get() = urls.isNotEmpty()
    val format: Format get() = picked ?: settingsFormat
    val shownUrls: List<String> get() = urls.take(MAX_SHOWN)
    val moreCount: Int get() = (urls.size - MAX_SHOWN).coerceAtLeast(0)
    val toolsNotice: ToolsNotice?
        get() =
            when (tools) {
                ToolsState.Ready -> null
                ToolsState.NotReady, ToolsState.Preparing, ToolsState.Updating -> ToolsNotice.Preparing
                is ToolsState.Failed -> ToolsNotice.Failed
            }
    val startEnabled: Boolean get() = toolsNotice == null && !starting

    companion object {
        const val MAX_SHOWN = 3
    }
}

sealed interface ShareAction {
    data class Pick(
        val format: Format,
    ) : ShareAction

    data object Start : ShareAction
}

/** Activity 가 한 번씩 처리한다: 토스트(앱 Context)·finish. */
sealed interface ShareEffect {
    data class Toast(
        val text: TextRes,
    ) : ShareEffect

    data object Finish : ShareEffect
}

/** URL 이 없으면 시트 없이 토스트만 띄우고 닫는다(F4 예외). */
fun openingEffects(urls: List<String>): List<ShareEffect> =
    if (urls.isEmpty()) listOf(ShareEffect.Toast(TextRes(R.string.toast_share_no_url)), ShareEffect.Finish) else emptyList()

/** 공유 시트 1개 = VM 1개(app-plan D6). URL 추출·큐 규칙·중지 해제는 core 가 한다. */
class ShareViewModel(
    private val engine: Engine,
    private val text: String,
) : ViewModel() {
    private val urls = ShareText.extract(text)
    private val picked = MutableStateFlow<Format?>(null)
    private val starting = MutableStateFlow(false)
    private val effectChannel = Channel<ShareEffect>(Channel.BUFFERED)
    val effects: Flow<ShareEffect> = effectChannel.receiveAsFlow()

    val state: StateFlow<ShareUiState> =
        combine(picked, engine.settings, engine.tools, starting) { p, s, t, busy -> ShareUiState(urls, p, s.format, t, busy) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                ShareUiState(urls, null, engine.settings.value.format, engine.tools.value),
            )

    init {
        openingEffects(urls).forEach(effectChannel::trySend)
        // 중복 → F3 문구 토스트. 경고는 enqueue 응답보다 먼저 나오므로 시트가 떠 있는 동안 구독해 둔다.
        viewModelScope.launch {
            engine.events.filterIsInstance<QueueEvent.IntakeWarnings>().collect { e ->
                if (e.origin == Origin.Share) e.warnings.forEach { (w, n) -> effectChannel.send(ShareEffect.Toast(Texts.warning(w, n))) }
            }
        }
    }

    fun onAction(action: ShareAction) {
        when (action) {
            is ShareAction.Pick -> picked.value = action.format
            ShareAction.Start -> start()
        }
    }

    private fun start() {
        val s = state.value
        if (!s.startEnabled) return
        starting.value = true
        viewModelScope.launch {
            val outcome = engine.enqueue(text, Origin.Share, s.picked)
            // 도구 교체가 그 사이 시작돼 거부되면 시트를 남긴다(Updating 안내로 바뀌고 끝나면 다시 활성)
            if (outcome.rejected) {
                starting.value = false
                return@launch
            }
            if (outcome.added > 0) effectChannel.send(ShareEffect.Toast(TextRes(R.string.toast_share_added, listOf(outcome.added))))
            // app-plan D8: 보이는 Activity 가 있을 때 포그라운드 서비스가 시작되게 잠깐 기다린 뒤 닫는다
            withTimeoutOrNull(SERVICE_WAIT_MS) { engine.serviceNeeded.first { it } }
            effectChannel.send(ShareEffect.Finish)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val SERVICE_WAIT_MS = 1_000L
    }
}
