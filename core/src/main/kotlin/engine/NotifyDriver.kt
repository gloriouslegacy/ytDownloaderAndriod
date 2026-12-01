package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.rules.NotificationRules
import io.github.gloriouslegacy.ytdownloader.rules.NotifyEvent
import io.github.gloriouslegacy.ytdownloader.rules.NotifyState
import io.github.gloriouslegacy.ytdownloader.rules.RunResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * 알림 구동(ADR 0003 D5, F7·F10). 큐 상태·이벤트를 구독해 [NotificationRules] 로 보낼 [NotificationSpec] 을 정하고 [specs] 로 낸다(문구는 :app Notifier).
 * - [QueueEvent.ItemFinished] 면 ItemDone/ItemFailed, [QueueEvent.Drained] 면 Drained. 같은 이벤트 흐름이라 완료·실패 → 큐 종료 순이 유지된다
 *   (큐 상태 구독은 같은 틱의 ClearDone·Retry 로 완료 전이를 놓칠 수 있어 쓰지 않는다).
 * - 진행 중 항목이 있으면 큐가 바뀔 때마다 ProgressTick. 항목 id·단계·n·제목이 바뀌면 force, 1초 제한으로 버린 마지막 값은 남은 간격 뒤 한 번 더(trailing).
 * 상태는 수집 코루틴 하나만 읽고 쓴다(trailing 도 신호로 같은 코루틴에 넣는다).
 */
class NotifyDriver(
    private val queue: StateFlow<QueueView>,
    private val events: SharedFlow<QueueEvent>,
    private val settings: StateFlow<Settings>,
    private val clock: Clock,
    private val logger: Logger,
    private val scope: CoroutineScope,
) {
    private enum class Signal { Queue, Trailing }

    private val specFlow = MutableSharedFlow<NotificationSpec>(extraBufferCapacity = SPEC_BUFFER)
    private val trailing = Channel<Unit>(Channel.CONFLATED)

    private var rules = NotifyState()
    private var last: QueueView? = null
    private var progressKey: List<Any?>? = null
    private var pending: NotifyEvent.ProgressTick? = null
    private var timer: Job? = null

    val specs: SharedFlow<NotificationSpec> = specFlow.asSharedFlow()

    /**
     * [events] 는 replay 가 없으므로 QueueEngine.begin 전에 부른다. 한 번만 부른다.
     * 돌아오기 전에 [events] 구독이 걸린다 — UNDISPATCHED 라 SharedFlow 구독 슬롯이 첫 중단 전에 잡히고, 받은 이벤트는 수집 코루틴으로 넘긴다.
     */
    fun begin() {
        val received = Channel<QueueEvent>()
        scope.launch(start = CoroutineStart.UNDISPATCHED) { events.collect { received.send(it) } }
        scope.launch {
            merge(
                queue.map { Signal.Queue },
                received.receiveAsFlow(),
                trailing.receiveAsFlow().map { Signal.Trailing },
            ).collect { signal ->
                when (signal) {
                    Signal.Queue -> sync()
                    Signal.Trailing -> pending?.let { tick(it.copy(now = nowMs())) }
                    is QueueEvent.ItemFinished -> finished(signal)
                    is QueueEvent.Drained -> handle(NotifyEvent.Drained)
                }
            }
        }
    }

    private fun finished(event: QueueEvent.ItemFinished) {
        val title = event.item.title ?: event.item.url
        when (val r = event.result) {
            is RunResult.Done -> handle(NotifyEvent.ItemDone(title, r.location))
            is RunResult.Failed -> handle(NotifyEvent.ItemFailed(title))
        }
    }

    /** 늘 최신 [queue] 값을 읽는다 — merge 버퍼에 남은 옛 스냅샷이 진행 알림을 거꾸로 돌리지 않게. */
    private fun sync() {
        val view = queue.value
        if (view == last) return
        last = view
        val item = view.items.firstOrNull { it.state is ItemState.Running }
        val running = item?.state as? ItemState.Running
        if (item == null || running == null) {
            progressKey = null
            pending = null
            timer?.cancel()
            return
        }
        val title = item.title ?: item.url
        val key = listOf(item.id, running.stage, running.n, title)
        val waiting = view.items.count { it.state == ItemState.Waiting }
        tick(NotifyEvent.ProgressTick(title, running.progress?.percent, waiting, nowMs(), force = key != progressKey))
        progressKey = key
    }

    /** 1초 제한으로 버려지면 마지막 값을 들고 남은 간격 뒤 [trailing] 신호를 건다. */
    private fun tick(event: NotifyEvent.ProgressTick) {
        if (handle(event).isNotEmpty()) {
            pending = null
            timer?.cancel()
            return
        }
        pending = event
        if (timer?.isActive == true) return
        val wait = NotificationRules.PROGRESS_MIN_INTERVAL_MS - (event.now - (rules.lastProgressAt ?: event.now))
        timer =
            scope.launch {
                delay(wait)
                trailing.send(Unit)
            }
    }

    private fun handle(event: NotifyEvent): List<NotificationSpec> {
        val decision = NotificationRules.handle(rules, event, settings.value.notify)
        rules = decision.state
        decision.specs.forEach { spec ->
            if (!specFlow.tryEmit(spec)) {
                logger.log(LogLevel.Warn, "notify.spec", mapOf("ok" to false, "spec" to spec::class.simpleName))
            }
        }
        return decision.specs
    }

    private fun nowMs() = clock.now().toEpochMilli()

    private companion object {
        const val SPEC_BUFFER = 64
    }
}
