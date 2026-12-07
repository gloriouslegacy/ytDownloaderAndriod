package io.github.gloriouslegacy.ytdownloader.ui.main

import io.github.gloriouslegacy.ytdownloader.engine.AppUpdateResult
import io.github.gloriouslegacy.ytdownloader.engine.QueueView
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.model.Stage
import io.github.gloriouslegacy.ytdownloader.model.ToolFailure
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import io.github.gloriouslegacy.ytdownloader.rules.ProgressParser
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import io.github.gloriouslegacy.ytdownloader.rules.UpdateAsset

/**
 * 메인 화면이 엔진 밖에서 들고 있는 입력(VM 소유). maxNDraft·subsLangDraft 는 저장 전·검증 실패 중인 칸 글자(null 이면 설정값 표시).
 * warnings 는 마지막 [큐에 추가]의 경고(F3 `url-warning`), toolsReadyFlash 는 "준비 완료" 3초 표시 중(F1),
 * appUpdate 는 engine.appUpdate.latest 를 옮겨 둔 값, abis 는 Build.SUPPORTED_ABIS 순서(F12 APK 고르기).
 */
data class MainInputs(
    val urls: String = "",
    val appUpdate: AppUpdateResult? = null,
    val abis: List<String> = emptyList(),
    val warnings: Map<IntakeWarning, Int> = emptyMap(),
    val maxNDraft: String? = null,
    val subsLangDraft: String? = null,
    val optionErrors: Set<SettingsError> = emptySet(),
    val notifEnabled: Boolean = true,
    val toolsReadyFlash: Boolean = false,
)

/** 상단 배너(F1·F12·F10). [MainUiState.banners] 는 도구 → 앱 새 버전 → 알림 꺼짐 순. */
sealed interface MainBanner {
    data object ToolsPreparing : MainBanner

    data class ToolsFailed(
        val code: ToolFailure,
    ) : MainBanner

    data object ToolsReady : MainBanner

    /** url 은 기기 ABI 에 맞는 APK asset 이 있으면(apk) 그 URL, 없으면 릴리스 페이지(F12). */
    data class AppUpdate(
        val tag: String,
        val url: String,
        val apk: Boolean,
    ) : MainBanner

    data object NotifOff : MainBanner
}

/** 목록 묶음(F17). 선언 순서가 화면 순서이고 Done 앞에만 "완료" 제목이 있다. */
enum class RowGroup { Running, Waiting, Ended, Done }

/** prototype `queue-row-*` 6종. */
enum class RowKind(
    val group: RowGroup,
) {
    Running(RowGroup.Running),
    Waiting(RowGroup.Waiting),
    Done(RowGroup.Done),
    DoneExists(RowGroup.Done),
    Skipped(RowGroup.Ended),
    Failed(RowGroup.Ended),
}

/** 요약 줄 오른쪽 버튼(F17). */
enum class QueueButton { StopAll, Resume }

/**
 * F7 진행 표시. 문구 없이 숫자 문자열만: percent `42%`, speed `3.1MB/s`, eta `0:37`(앞의 "남은"은 R.string.queue_eta), count `2/5`.
 * fraction 이 null 이면 불확정 바.
 */
data class RowProgress(
    val stage: Stage,
    val fraction: Float?,
    val percent: String?,
    val speed: String?,
    val eta: String?,
    val count: String?,
)

/** title 은 메타 제목, 없으면 URL(F3). progress 는 Running 만, reason 은 Failed 만. */
data class QueueRowUi(
    val id: ItemId,
    val title: String,
    val format: Format,
    val kind: RowKind,
    val progress: RowProgress? = null,
    val reason: FailureReason? = null,
)

/** "N개 대기, N개 진행, N개 실패"(R.string.queue_summary) 의 세 수. */
data class QueueSummary(
    val waiting: Int,
    val running: Int,
    val failed: Int,
)

/**
 * 메인 화면 상태(app-plan D6). 문구가 아니라 코드·숫자이고 Composable 이 Texts 로 바꾼다.
 * tools 는 큐 게이트가 잡혀 있으면 Updating, saved 는 저장된 설정(subsLang·maxN 은 입력 중인 글자일 수 있음).
 * rows 는 [RowGroup] 순(묶음 안은 큐 순서), canClearDone 은 끝난 항목(완료·이미 있음·실패·건너뜀)이 있는지(F17).
 */
data class MainUiState(
    val input: String,
    val canAdd: Boolean,
    val warnings: Map<IntakeWarning, Int>,
    val tools: ToolsState,
    val saved: Settings,
    val subsOn: Boolean,
    val subsEnabled: Boolean,
    val subsLang: String,
    val maxN: String,
    val optionErrors: Set<SettingsError>,
    val banners: List<MainBanner>,
    val summary: QueueSummary,
    val showSummary: Boolean,
    val queueButton: QueueButton?,
    val rows: List<QueueRowUi>,
    val canClearDone: Boolean,
    val logs: List<String>,
) {
    companion object {
        /** [큐에 추가] 활성 = 입력 있음 ∧ 도구 준비됨 ∧ 교체·다시 준비 중 아님(F3·F1·F2). 음원 포맷이면 자막 꺼진 채 비활성(F3). */
        fun from(
            queue: QueueView,
            logs: List<String>,
            tools: ToolsState,
            settings: Settings,
            inputs: MainInputs,
        ): MainUiState {
            val audio = settings.format.isAudio
            val rows = queue.items.map(::row).sortedBy { it.kind.group }
            val gated = if (tools == ToolsState.Ready && queue.toolGate) ToolsState.Updating else tools
            return MainUiState(
                input = inputs.urls,
                canAdd = inputs.urls.isNotBlank() && gated == ToolsState.Ready,
                warnings = inputs.warnings,
                tools = gated,
                saved = settings,
                subsOn = settings.subsOn && !audio,
                subsEnabled = !audio,
                subsLang = inputs.subsLangDraft ?: settings.subsLang,
                maxN = inputs.maxNDraft ?: settings.maxN.toString(),
                optionErrors = inputs.optionErrors,
                banners = banners(tools, inputs),
                summary =
                    QueueSummary(
                        waiting = queue.items.count { it.state == ItemState.Waiting },
                        running = queue.items.count { it.state is ItemState.Running },
                        failed = queue.items.count { it.state is ItemState.Failed },
                    ),
                showSummary = rows.isNotEmpty() || queue.stopped,
                queueButton =
                    when {
                        queue.stopped -> QueueButton.Resume
                        rows.any { it.kind.group < RowGroup.Ended } -> QueueButton.StopAll
                        else -> null
                    },
                rows = rows,
                canClearDone = rows.any { it.kind.group >= RowGroup.Ended },
                logs = logs,
            )
        }

        private fun banners(
            tools: ToolsState,
            inputs: MainInputs,
        ): List<MainBanner> =
            listOfNotNull(
                when {
                    tools == ToolsState.Preparing -> MainBanner.ToolsPreparing
                    tools is ToolsState.Failed -> MainBanner.ToolsFailed(tools.code)
                    tools == ToolsState.Ready && inputs.toolsReadyFlash -> MainBanner.ToolsReady
                    else -> null
                },
                (inputs.appUpdate as? AppUpdateResult.NewVersion)?.let {
                    val apk = UpdateAsset.pick(it.tag.removePrefix("v"), it.assets, inputs.abis)
                    MainBanner.AppUpdate(it.tag, apk ?: it.url, apk != null)
                },
                MainBanner.NotifOff.takeUnless { inputs.notifEnabled },
            )

        private fun row(item: QueueItem): QueueRowUi {
            val base = QueueRowUi(item.id, item.title ?: item.url, item.options.format, RowKind.Waiting)
            return when (val s = item.state) {
                ItemState.Waiting -> base
                is ItemState.Running -> base.copy(kind = RowKind.Running, progress = progress(s))
                is ItemState.Done -> base.copy(kind = if (s.alreadyExists) RowKind.DoneExists else RowKind.Done)
                ItemState.Skipped -> base.copy(kind = RowKind.Skipped)
                is ItemState.Failed -> base.copy(kind = RowKind.Failed, reason = s.reason)
            }
        }

        private fun progress(s: ItemState.Running): RowProgress {
            val p = s.progress
            return RowProgress(
                stage = s.stage,
                fraction = p?.percent?.let { (it / PERCENT).coerceIn(0.0, 1.0).toFloat() },
                percent = p?.percent?.let { "${it.toInt()}%" },
                speed = p?.speedBps?.let(ProgressParser::formatSpeed),
                eta = p?.etaSec?.let(ProgressParser::formatEta),
                count = if (s.n != null && s.m != null) "${s.n}/${s.m}" else null,
            )
        }

        private const val PERCENT = 100.0
    }
}
