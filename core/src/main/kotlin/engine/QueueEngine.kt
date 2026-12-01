package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import io.github.gloriouslegacy.ytdownloader.rules.FailStage
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import io.github.gloriouslegacy.ytdownloader.rules.LogBuffer
import io.github.gloriouslegacy.ytdownloader.rules.NewItem
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import io.github.gloriouslegacy.ytdownloader.rules.QueueEffect
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.rules.QueueMachine
import io.github.gloriouslegacy.ytdownloader.rules.QueueState
import io.github.gloriouslegacy.ytdownloader.rules.RunResult
import io.github.gloriouslegacy.ytdownloader.rules.ShareText
import io.github.gloriouslegacy.ytdownloader.rules.UrlIntake
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/** 화면에 내는 큐 스냅샷(0001 D6). items 는 큐 순서. */
data class QueueView(
    val items: List<QueueItem>,
    val stopped: Boolean,
    val toolGate: Boolean,
)

/** 일회성 이벤트(토스트·알림). 문구가 아니라 코드다. */
sealed interface QueueEvent {
    /** F3·F4 경고(개수 1 이상만). */
    data class IntakeWarnings(
        val warnings: Map<IntakeWarning, Int>,
        val origin: Origin,
    ) : QueueEvent

    /**
     * 진행 항목이 완료·실패로 끝남(F10, D5). [item] 은 전이 뒤 항목, [Drained] 보다 먼저 온다.
     * 큐 상태 구독은 같은 틱의 ClearDone·Delete·Retry 로 이 전이를 놓칠 수 있어 따로 낸다.
     */
    data class ItemFinished(
        val item: QueueItem,
        val result: RunResult,
    ) : QueueEvent

    /** 대기·진행 항목이 0개가 됨(F10). */
    data class Drained(
        val done: Int,
        val failed: Int,
    ) : QueueEvent
}

/** enqueue 결과. remaining 은 입력창에 남길 줄(F3), rejected 는 도구 교체 중이라 하나도 넣지 않음(F2). */
data class EnqueueOutcome(
    val added: Int,
    val remaining: List<String>,
    val rejected: Boolean,
)

/**
 * 큐 액터(ADR 0003 D4·D5). 큐 상태는 액터 코루틴 하나만 바꾸고, 효과는 [EffectWorker] 하나가 받은 순서대로 끝까지 실행한다.
 * [begin] 전에는 명령이 쌓이기만 한다. 액터·작업자·로그 수집은 [scope] 문맥, 항목 실행은 [io] 에서 돈다.
 */
class QueueEngine(
    private val ports: Ports,
    tools: ToolPaths,
    history: HistoryService,
    private val scope: CoroutineScope,
    io: CoroutineDispatcher = Dispatchers.IO,
) : ToolGate {
    private sealed interface Msg {
        val reply: CompletableDeferred<*>?

        class Input(
            val input: QueueInput,
            override val reply: CompletableDeferred<List<QueueEffect>>?,
        ) : Msg

        class Intake(
            val text: String,
            val options: ItemOptions,
            val origin: Origin,
            override val reply: CompletableDeferred<EnqueueOutcome>,
        ) : Msg
    }

    private val inbox = Channel<Msg>(Channel.UNLIMITED)
    private val effects = Channel<QueueEffect>(Channel.UNLIMITED)
    private val logLines = Channel<String>(Channel.UNLIMITED)
    private val viewFlow = MutableStateFlow(QueueView(emptyList(), stopped = false, toolGate = false))
    private val logFlow = MutableStateFlow<List<String>>(emptyList())
    private val eventFlow = MutableSharedFlow<QueueEvent>(extraBufferCapacity = EVENT_BUFFER)
    private val worker =
        EffectWorker(
            ports,
            history,
            runScope = CoroutineScope(scope.coroutineContext + io),
            newJob = { item ->
                DownloadJob(ports, tools, { running, title -> post(QueueInput.Progressed(item.id, item.attempt, running, title)) }) {
                    logLines.trySend(it)
                }
            },
            post = ::post,
            emit = ::emit,
        )

    /** 액터 코루틴만 읽고 쓴다. */
    private var state = QueueState()

    val queue: StateFlow<QueueView> = viewFlow.asStateFlow()

    /** F7 로그 영역(마커 뺀 yt-dlp 원문). 첫 줄 뒤 [LOG_BATCH_MS] 동안 모인 줄을 한 번에 반영한다(D4). */
    val logs: StateFlow<List<String>> = logFlow.asStateFlow()
    val events: SharedFlow<QueueEvent> = eventFlow.asSharedFlow()

    /** 남은 작업 폴더를 지우고(F5·T10.5) 액터·작업자·로그 수집을 시작한다. 한 번만 부른다. */
    suspend fun begin() {
        worker.deleteAll()
        // 처리 실패한 명령의 호출자가 응답을 영원히 기다리지 않게 예외로 끝낸다.
        scope.launch { for (msg in inbox) isolated(ports.logger, msg, { msg.reply?.completeExceptionally(it) }) { handle(msg) } }
        scope.launch { for (effect in effects) isolated(ports.logger, effect, { worker.failStart(effect) }) { worker.execute(effect) } }
        scope.launch {
            for (first in logLines) {
                delay(LOG_BATCH_MS)
                logFlow.value =
                    generateSequence { logLines.tryReceive().getOrNull() }.fold(LogBuffer.append(logFlow.value, first), LogBuffer::append)
            }
        }
    }

    /** F3(App: 여러 줄 텍스트)·F4(Share: 공유 텍스트에서 URL 추출, 중지 상태면 재개). 경고는 [events] 로 낸다. */
    suspend fun enqueue(
        text: String,
        options: ItemOptions,
        origin: Origin,
    ): EnqueueOutcome = CompletableDeferred<EnqueueOutcome>().also { inbox.send(Msg.Intake(text, options, origin, it)) }.await()

    /**
     * 명령 입력(Skip·StopAll·Resume·Retry·Delete·ClearDone, 서비스 시간 한도 SystemLimit — F10·T10.6). 결과는 [queue] 로 본다.
     * 무제한 채널이라 닫히기 전에는 실패하지 않는다.
     */
    fun post(input: QueueInput) {
        inbox.trySend(Msg.Input(input, null))
    }

    /**
     * 응답은 취소와 무관하게 받는다. 대기 중 취소됐는데 허용됐다면 호출자는 [end] 를 부르지 않으므로 여기서 게이트를 되돌리고 취소를 다시 던진다.
     */
    override suspend fun start(): Boolean {
        val granted = QueueEffect.ToolGateGranted in withContext(NonCancellable) { ask(QueueInput.ToolGateStart) }
        if (granted && !currentCoroutineContext().isActive) {
            withContext(NonCancellable) { end() }
            ports.logger.log(LogLevel.Warn, "toolgate.rollback", mapOf("reason" to "cancelled"))
        }
        currentCoroutineContext().ensureActive()
        return granted
    }

    override suspend fun end() {
        ask(QueueInput.ToolGateEnd)
    }

    private suspend fun ask(input: QueueInput): List<QueueEffect> =
        CompletableDeferred<List<QueueEffect>>().also { inbox.send(Msg.Input(input, it)) }.await()

    private suspend fun handle(msg: Msg) {
        when (msg) {
            is Msg.Input -> apply(msg.input).also { msg.reply?.complete(it) }
            is Msg.Intake -> msg.reply.complete(intake(msg))
        }
    }

    /** ItemFinished 는 버리지 않게 suspend emit 으로, 효과(Drained 포함)를 작업자에 넘기기 전에 낸다 — 구독자가 버퍼만큼 밀리면 액터가 기다린다. */
    private suspend fun apply(input: QueueInput): List<QueueEffect> {
        val runningId = state.items.firstOrNull { it.state is ItemState.Running }?.id
        val t = QueueMachine.apply(state, input)
        state = t.state
        viewFlow.value = QueueView(t.state.items, t.state.stopped, t.state.toolGate)
        if (input !is QueueInput.Progressed) {
            val fields = mapOf("input" to input::class.simpleName, "effects" to t.effects.map { it::class.simpleName })
            ports.logger.log(LogLevel.Debug, "queue.apply", fields)
        }
        val finished = state.items.firstOrNull { it.id == runningId && (it.state is ItemState.Done || it.state is ItemState.Failed) }
        if (finished != null) {
            // 진행 항목을 완료·실패로 끝내는 전이는 RunFinished 와 SystemLimit(다운로드 단계 실패, T10.6)뿐이다.
            val result = (input as? QueueInput.RunFinished)?.result ?: RunResult.Failed(FailureReason.SystemLimit, FailStage.Download)
            eventFlow.emit(QueueEvent.ItemFinished(finished, result))
        }
        t.effects.forEach { effects.trySend(it) }
        return t.effects
    }

    private suspend fun intake(msg: Msg.Intake): EnqueueOutcome {
        val text = if (msg.origin == Origin.Share) ShareText.extract(msg.text).joinToString("\n") else msg.text
        val options = UrlIntake.lockSubs(msg.options)
        val active =
            state.items
                .filter { it.state == ItemState.Waiting || it.state is ItemState.Running }
                .mapTo(HashSet()) { it.url to it.options.format }
        val parsed = UrlIntake.parse(text, options.format, active)
        if (parsed.urls.isNotEmpty()) {
            val fx = apply(QueueInput.Enqueue(parsed.urls.map { NewItem(it, options) }, msg.origin))
            if (QueueEffect.EnqueueRejected in fx) {
                return EnqueueOutcome(0, text.lines().map(String::trim).filter(String::isNotEmpty), rejected = true)
            }
        }
        if (parsed.warnings.isNotEmpty()) emit(QueueEvent.IntakeWarnings(parsed.warnings, msg.origin))
        return EnqueueOutcome(parsed.urls.size, parsed.remaining, rejected = false)
    }

    private fun emit(event: QueueEvent) {
        if (!eventFlow.tryEmit(event)) {
            ports.logger.log(LogLevel.Warn, "queue.event", mapOf("ok" to false, "event" to event::class.simpleName))
        }
    }

    companion object {
        /** 항목 실행 코루틴의 [CoroutineName]. Engine 크래시 처리기는 이 이름일 때만 진행 항목을 실패로 돌린다. */
        const val ITEM_RUN_NAME = "queue.itemRun"

        /** 예상 밖 예외로 끝난 항목의 사유(내부 정보는 로그에만). */
        internal const val CRASH_REASON = "internal error"
        private const val LOG_BATCH_MS = 100L
        private const val EVENT_BUFFER = 64
    }
}

/**
 * 메시지·효과 하나를 자식 코루틴에서 끝까지 처리한다. 예상 밖 예외(버그)는 ERROR 로그 + [onCrash] 정리 뒤 다음으로 넘어간다 — 루프가 죽어
 * 큐가 영구히 멈추지 않게. supervisorScope 는 자식 실패만 격리하고 취소는 그대로 전파한다.
 */
private suspend fun isolated(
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
private class EffectWorker(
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
