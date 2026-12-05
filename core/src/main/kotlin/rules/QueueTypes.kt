package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.QueueItem

/** 큐 추가 경로. 공유(F4)는 중지 상태면 재개하고, 앱(F3)은 중지를 유지한다. */
enum class Origin { App, Share }

/** 실패가 난 단계(F5). 다운로드 단계 실패만 부분 파일을 남겨 재시도 때 이어받는다(사유 예외는 ADR 0003 D1). */
enum class FailStage { Download, Convert, Save }

data class NewItem(
    val url: String,
    val options: ItemOptions,
)

/** 항목 1개 실행 결과(engine/DownloadJob 이 만든다). */
sealed interface RunResult {
    data class Done(
        val alreadyExists: Boolean,
        val location: Location,
    ) : RunResult

    data class Failed(
        val reason: FailureReason,
        val stage: FailStage,
    ) : RunResult
}

/**
 * stopped: [전체 중지] 상태(자동 시작 멈춤). toolGate: 도구 교체·다시 준비 중(F1·F2).
 * done·failed: 직전 Drained 이후 끝난 개수(F10 큐 종료 알림).
 */
data class QueueState(
    val items: List<QueueItem> = emptyList(),
    val stopped: Boolean = false,
    val toolGate: Boolean = false,
    val nextId: Long = 1,
    val done: Int = 0,
    val failed: Int = 0,
)

sealed interface QueueInput {
    data class Enqueue(
        val items: List<NewItem>,
        val origin: Origin,
    ) : QueueInput

    data class Skip(
        val id: ItemId,
    ) : QueueInput

    data object StopAll : QueueInput

    data object Resume : QueueInput

    data class Retry(
        val id: ItemId,
    ) : QueueInput

    data class Delete(
        val id: ItemId,
    ) : QueueInput

    data object ClearDone : QueueInput

    /** 로그 영역 [지우기](F7). 큐 상태는 바꾸지 않는다 — engine/QueueEngine 이 로그 버퍼만 비운다. */
    data object ClearLogs : QueueInput

    /** attempt 가 진행 중인 시도와 다르면(건너뛴 뒤 늦게 온 결과) 무시한다. */
    data class RunFinished(
        val id: ItemId,
        val attempt: Int,
        val result: RunResult,
    ) : QueueInput

    /** 진행·제목 갱신(D4). attempt 가 진행 중인 시도와 다르면 무시, title 이 null 이면 기존 제목 유지. 효과 없음. */
    data class Progressed(
        val id: ItemId,
        val attempt: Int,
        val running: ItemState.Running,
        val title: String?,
    ) : QueueInput

    /** 포그라운드 서비스 시간 한도(F10). */
    data object SystemLimit : QueueInput

    /** 도구 교체·다시 준비 시작 요청(F1·F2). 진행·대기 항목이 있으면 거부된다. */
    data object ToolGateStart : QueueInput

    data object ToolGateEnd : QueueInput
}

/** engine/QueueEngine 이 목록 순서대로 실행한다. */
sealed interface QueueEffect {
    data class StartRun(
        val item: QueueItem,
    ) : QueueEffect

    data class CancelRun(
        val id: ItemId,
    ) : QueueEffect

    data class DeletePartials(
        val id: ItemId,
    ) : QueueEffect

    data class KeepPartials(
        val id: ItemId,
    ) : QueueEffect

    /** 끝난 항목(완료·실패, 건너뜀 제외 — F8). */
    data class AddHistory(
        val item: QueueItem,
    ) : QueueEffect

    /** 대기·진행 항목이 0개가 됨(F10). done·failed 는 직전 Drained 이후 개수. */
    data class Drained(
        val done: Int,
        val failed: Int,
    ) : QueueEffect

    /** 교체 중 추가 거부(F2). */
    data object EnqueueRejected : QueueEffect

    data object ToolGateGranted : QueueEffect

    data object ToolGateDenied : QueueEffect
}

data class Transition(
    val state: QueueState,
    val effects: List<QueueEffect>,
)
