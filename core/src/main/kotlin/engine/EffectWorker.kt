package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.rules.FailStage
import io.github.gloriouslegacy.ytdownloader.rules.QueueEffect
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.rules.RunResult
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.time.Duration
import java.time.Instant

/**
 * 메시지·효과 하나를 자식 코루틴에서 끝까지 처리한다. 예상 밖 예외(버그)는 ERROR 로그 + [onCrash] 정리 뒤 다음으로 넘어간다 — 루프가 죽어
 * 큐가 영구히 멈추지 않게. supervisorScope 는 자식 실패만 격리하고 취소는 그대로 전파한다.
 */
internal suspend fun isolated(
    logger: Logger,
    target: Any,
    onCrash: (Throwable) -> Unit,
    block: suspend () -> Unit,
) {
    val handler =
        CoroutineExceptionHandler { _, e ->
            val fields = mapOf("target" to target::class.simpleName, "error" to e::class.simpleName, "detail" to e.message)
            logger.log(LogLevel.Error, "queue.crash", fields + ("stack" to e.stackTraceToString()))
            onCrash(e)
        }
    supervisorScope { launch(handler, start = CoroutineStart.UNDISPATCHED) { block() } }
}

/**
 * 효과 작업자(D5). [execute] 를 한 코루틴이 순서대로 부른다 — CancelRun 은 프로세스·코루틴 종료까지 기다린 뒤 돌아온다.
 * [runScope] 는 항목 실행용(엔진 스코프 + io 디스패처), [newJob] 은 진행·로그 콜백을 액터로 잇는 DownloadJob 을 만든다.
 */
internal class EffectWorker(
    private val ports: Ports,
    private val history: HistoryService,
    private val runScope: CoroutineScope,
    private val newJob: (QueueItem) -> DownloadJob,
    private val post: (QueueInput) -> Unit,
    private val emit: (QueueEvent) -> Unit,
) {
    private class Active(
        val id: ItemId,
        val job: DownloadJob,
        val coroutine: Job,
    )

    /** 작업자 코루틴만 읽고 쓴다(동시 진행 최대 1개). */
    private var active: Active? = null

    suspend fun deleteAll() {
        val started = ports.clock.now()
        logIo("workdir.deleteAll", ports.workDir.deleteAll(), started)
    }

    suspend fun execute(effect: QueueEffect) {
        when (effect) {
            is QueueEffect.StartRun -> startRun(effect.item)
            is QueueEffect.CancelRun -> cancelRun(effect.id)
            is QueueEffect.DeletePartials -> logIo("workdir.delete", ports.workDir.delete(effect.id), ports.clock.now(), effect.id)
            is QueueEffect.KeepPartials -> log(LogLevel.Debug, "workdir.keep", "item" to effect.id.value)
            // 저장 실패는 HistoryService 가 로그를 남기고 메모리 기록은 유지한다(F8).
            is QueueEffect.AddHistory -> history.add(historyEntry(effect.item))
            is QueueEffect.Drained -> emit(QueueEvent.Drained(effect.done, effect.failed))
            // 응답형 효과는 액터가 호출자에게 이미 돌려줬다.
            QueueEffect.EnqueueRejected, QueueEffect.ToolGateGranted, QueueEffect.ToolGateDenied -> Unit
        }
    }

    /** [execute] 가 죽었을 때 정리할 수 있는 건 시작 못 한 실행뿐이다(진행으로 표시된 항목을 실패로). 나머지 효과의 항목은 이미 끝난 상태다. */
    fun failStart(effect: QueueEffect) {
        val item = (effect as? QueueEffect.StartRun)?.item ?: return
        val failed = RunResult.Failed(FailureReason.Raw(QueueEngine.CRASH_REASON), FailStage.Download)
        post(QueueInput.RunFinished(item.id, item.attempt, failed))
    }

    /** 끝나면 RunFinished 를 액터에 보낸다. 취소된 Job 은 CancellationException 으로 끝나 보내지 않는다. */
    private fun startRun(item: QueueItem) {
        val job = newJob(item)
        val coroutine =
            runScope.launch(CoroutineName(QueueEngine.ITEM_RUN_NAME)) { post(QueueInput.RunFinished(item.id, item.attempt, job.run(item))) }
        active = Active(item.id, job, coroutine)
    }

    /** 프로세스 종료(리퍼 완료)와 코루틴 종료까지 기다린다 — 그 뒤에야 DeletePartials·다음 StartRun 이 돈다(D5). */
    private suspend fun cancelRun(id: ItemId) {
        val target = active?.takeIf { it.id == id } ?: return
        val started = ports.clock.now()
        target.job.cancelRun()
        target.coroutine.cancelAndJoin()
        active = null
        log(LogLevel.Debug, "run.cancelled", "item" to id.value, "ms" to msSince(started))
    }

    /** 기록 id 는 완료 시각(epoch ms)이되 기존 최대값보다 크게(같은 ms 에 끝난 항목끼리 겹치지 않게). */
    private fun historyEntry(item: QueueItem): HistoryEntry {
        val now = ports.clock.now().toEpochMilli()
        val last = history.entries.value.maxOfOrNull { it.id } ?: 0
        return HistoryEntry(
            id = maxOf(now, last + 1),
            title = item.title ?: item.url,
            url = item.url,
            format = item.options.format,
            finishedAt = now,
            failure = (item.state as? ItemState.Failed)?.reason,
            location = (item.state as? ItemState.Done)?.location,
        )
    }

    private fun logIo(
        event: String,
        result: IoResult<Unit>,
        started: Instant,
        id: ItemId? = null,
    ) {
        val err = result as? IoResult.Err
        log(
            if (err == null) LogLevel.Debug else LogLevel.Warn,
            event,
            "item" to id?.value,
            "ok" to (err == null),
            "error" to err?.error,
            "detail" to err?.detail,
            "ms" to msSince(started),
        )
    }

    private fun msSince(started: Instant) = Duration.between(started, ports.clock.now()).toMillis()

    private fun log(
        level: LogLevel,
        event: String,
        vararg fields: Pair<String, Any?>,
    ) = ports.logger.log(level, event, mapOf(*fields))
}
