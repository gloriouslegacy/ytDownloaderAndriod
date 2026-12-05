package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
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
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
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
import kotlinx.coroutines.withContext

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

    /** null 은 [지우기](F7) — 줄과 같은 채널로 보내 앞뒤 순서를 지킨다. */
    private val logLines = Channel<String?>(Channel.UNLIMITED)
    private val viewFlow = MutableStateFlow(QueueView(emptyList(), stopped = false, toolGate = false))
    private val logFlow = MutableStateFlow<List<String>>(emptyList())
    private val eventFlow = MutableSharedFlow<QueueEvent>(extraBufferCapacity = EVENT_BUFFER)
    private val worker =
        EffectWorker(
            ports,
            history,
            runScope = CoroutineScope(scope.coroutineContext + io),
            // 작업자는 앞 실행의 취소 대기(≤3초)가 끝난 뒤 StartRun 에서만 newJob 을 부른다 — 머리줄을 여기서 넣어야
            // 앞 항목의 마지막 줄 뒤·이 실행의 첫 줄 앞에 온다(F7).
            newJob = { item ->
                logLines.trySend(LogBuffer.header(item.title ?: item.url))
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
                if (first != null) delay(LOG_BATCH_MS)
                val rest = generateSequence { logLines.tryReceive().takeIf { it.isSuccess } }.map { it.getOrThrow() }
                logFlow.value =
                    (sequenceOf(first) + rest).fold(logFlow.value) { acc, line ->
                        if (line == null) emptyList() else LogBuffer.append(acc, line)
                    }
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
     * 명령 입력(Skip·StopAll·Resume·Retry·Delete·ClearDone·ClearLogs, 서비스 시간 한도 SystemLimit — F10·T10.6). 결과는 [queue] 로 본다.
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
        if (input == QueueInput.ClearLogs) {
            logLines.trySend(null)
            ports.logger.log(LogLevel.Debug, "logs.clear", emptyMap())
            return emptyList()
        }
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
