package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.model.Stage

/** 큐 추가 경로. 공유(F4)는 중지 상태면 재개하고, 앱(F3)은 중지를 유지한다. */
enum class Origin { App, Share }

/** 실패가 난 단계(F5). 다운로드 단계 실패만 부분 파일을 남겨 재시도 때 이어받는다. */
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

    /** attempt 가 진행 중인 시도와 다르면(건너뛴 뒤 늦게 온 결과) 무시한다. */
    data class RunFinished(
        val id: ItemId,
        val attempt: Int,
        val result: RunResult,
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

/** F5 큐 상태 머신(D6). 동시 진행 최대 1개, 중지·교체 중이 아니면 맨 앞 대기 항목을 자동 시작한다. */
object QueueMachine {
    fun apply(
        state: QueueState,
        input: QueueInput,
    ): Transition {
        val fx = mutableListOf<QueueEffect>()
        val next =
            when (input) {
                is QueueInput.Enqueue -> enqueue(state, input, fx)
                is QueueInput.Skip -> skip(state, input.id, fx)
                QueueInput.StopAll -> stopAll(state, fx)
                QueueInput.Resume -> state.copy(stopped = false)
                is QueueInput.Retry -> retry(state, input.id)
                is QueueInput.Delete -> delete(state, input.id, fx)
                QueueInput.ClearDone -> clearDone(state, fx)
                is QueueInput.RunFinished -> finished(state, input, fx)
                QueueInput.SystemLimit -> systemLimit(state, fx)
                QueueInput.ToolGateStart -> toolGateStart(state, fx)
                QueueInput.ToolGateEnd -> state.copy(toolGate = false)
            }
        val started = startNext(next, fx)
        return Transition(drain(state, started, fx), fx)
    }

    private fun enqueue(
        s: QueueState,
        input: QueueInput.Enqueue,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        if (s.toolGate) {
            fx += QueueEffect.EnqueueRejected
            return s
        }
        val added =
            input.items.mapIndexed { i, n ->
                QueueItem(ItemId(s.nextId + i), n.url, n.options, title = null, state = ItemState.Waiting, attempt = 1)
            }
        return s.copy(
            items = s.items + added,
            nextId = s.nextId + added.size,
            stopped = s.stopped && input.origin == Origin.App,
        )
    }

    private fun skip(
        s: QueueState,
        id: ItemId,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        val item = s.running()?.takeIf { it.id == id } ?: return s
        fx += QueueEffect.CancelRun(id)
        fx += QueueEffect.DeletePartials(id)
        return s.replace(item.copy(state = ItemState.Skipped))
    }

    private fun stopAll(
        s: QueueState,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        val running = s.running()
        val skipped = if (running == null) s else skip(s, running.id, fx)
        return skipped.copy(stopped = true)
    }

    /** 같은 ID·같은 고정 옵션으로 큐 끝에 대기(ID 가 같아야 남긴 부분 파일을 이어받는다). */
    private fun retry(
        s: QueueState,
        id: ItemId,
    ): QueueState {
        val item = s.find(id)?.takeIf { it.state is ItemState.Failed || it.state == ItemState.Skipped } ?: return s
        val again = item.copy(state = ItemState.Waiting, attempt = item.attempt + 1)
        return s.copy(items = s.items.filter { it.id != id } + again)
    }

    private fun delete(
        s: QueueState,
        id: ItemId,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        s.find(id)?.takeIf { it.state == ItemState.Waiting } ?: return s
        fx += QueueEffect.DeletePartials(id)
        return s.copy(items = s.items.filter { it.id != id })
    }

    private fun clearDone(
        s: QueueState,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        val (ended, kept) = s.items.partition { it.state.isEnded() }
        ended
            .filter { (it.state as? ItemState.Failed)?.keepPartial == true }
            .forEach { fx += QueueEffect.DeletePartials(it.id) }
        return s.copy(items = kept)
    }

    private fun finished(
        s: QueueState,
        input: QueueInput.RunFinished,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        val item = s.running()?.takeIf { it.id == input.id && it.attempt == input.attempt } ?: return s
        return when (val r = input.result) {
            is RunResult.Done -> {
                val done = item.copy(state = ItemState.Done(r.alreadyExists, r.location))
                fx += QueueEffect.AddHistory(done)
                s.replace(done).copy(done = s.done + 1)
            }
            is RunResult.Failed -> {
                val failed = fail(s, item, r.reason, keepPartial = r.stage == FailStage.Download, fx)
                failed.copy(stopped = failed.stopped || r.reason == FailureReason.ToolMissing)
            }
        }
    }

    private fun systemLimit(
        s: QueueState,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        val running = s.running()
        if (running != null) fx += QueueEffect.CancelRun(running.id)
        val failed = if (running == null) s else fail(s, running, FailureReason.SystemLimit, keepPartial = true, fx)
        return failed.copy(stopped = true)
    }

    private fun toolGateStart(
        s: QueueState,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        if (s.toolGate || s.activeCount() > 0) {
            fx += QueueEffect.ToolGateDenied
            return s
        }
        fx += QueueEffect.ToolGateGranted
        return s.copy(toolGate = true)
    }

    private fun fail(
        s: QueueState,
        item: QueueItem,
        reason: FailureReason,
        keepPartial: Boolean,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        val failed = item.copy(state = ItemState.Failed(reason, keepPartial))
        fx += if (keepPartial) QueueEffect.KeepPartials(item.id) else QueueEffect.DeletePartials(item.id)
        fx += QueueEffect.AddHistory(failed)
        return s.replace(failed).copy(failed = s.failed + 1)
    }

    private fun startNext(
        s: QueueState,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        if (s.stopped || s.toolGate || s.running() != null) return s
        val waiting = s.items.firstOrNull { it.state == ItemState.Waiting } ?: return s
        val running = waiting.copy(state = ItemState.Running(progress = null, stage = Stage.Downloading, n = null, m = null))
        fx += QueueEffect.StartRun(running)
        return s.replace(running)
    }

    private fun drain(
        before: QueueState,
        after: QueueState,
        fx: MutableList<QueueEffect>,
    ): QueueState {
        if (before.activeCount() == 0 || after.activeCount() > 0) return after
        fx += QueueEffect.Drained(after.done, after.failed)
        return after.copy(done = 0, failed = 0)
    }

    private fun QueueState.running() = items.firstOrNull { it.state is ItemState.Running }

    private fun QueueState.find(id: ItemId) = items.firstOrNull { it.id == id }

    private fun QueueState.activeCount() = items.count { !it.state.isEnded() }

    private fun QueueState.replace(item: QueueItem) = copy(items = items.map { if (it.id == item.id) item else it })

    private fun ItemState.isEnded() = this is ItemState.Done || this is ItemState.Failed || this == ItemState.Skipped
}
