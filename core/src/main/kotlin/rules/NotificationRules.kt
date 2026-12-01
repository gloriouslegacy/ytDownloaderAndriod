package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec

/** 알림 규칙 입력 이벤트(F10). 시각은 epoch ms 로 호출자가 넣는다(rules 는 시계를 모른다). */
sealed interface NotifyEvent {
    data class ItemDone(
        val title: String,
        val location: Location,
    ) : NotifyEvent

    data class ItemFailed(
        val title: String,
    ) : NotifyEvent

    /** 대기·진행 항목이 0개가 됨. */
    data object Drained : NotifyEvent

    data class ProgressTick(
        val title: String,
        val percent: Double?,
        val waiting: Int,
        val now: Long,
        /** 항목 id·단계·n·제목이 바뀌었으면 true — 1초 제한을 무시하고 보낸다(D5). 판정은 호출자. */
        val force: Boolean = false,
    ) : NotifyEvent
}

/** 직전 큐 종료 이후 완료·실패 수와 마지막 진행 알림 시각. */
data class NotifyState(
    val done: Int = 0,
    val failed: Int = 0,
    val lastProgressAt: Long? = null,
)

data class NotifyDecision(
    val state: NotifyState,
    val specs: List<NotificationSpec>,
)

/** F10 무엇을 보낼지(문구는 :app). 알림 끔이면 ②(완료·실패·큐 종료)만 생략, 진행 알림은 항상. 진행 갱신은 1초에 1회 이하(F7). */
object NotificationRules {
    const val PROGRESS_MIN_INTERVAL_MS: Long = 1000

    fun handle(
        state: NotifyState,
        event: NotifyEvent,
        notifyOn: Boolean,
    ): NotifyDecision {
        fun optional(spec: NotificationSpec) = if (notifyOn) listOf(spec) else emptyList()
        return when (event) {
            is NotifyEvent.ItemDone ->
                NotifyDecision(state.copy(done = state.done + 1), optional(NotificationSpec.Done(event.title, event.location)))
            is NotifyEvent.ItemFailed ->
                NotifyDecision(state.copy(failed = state.failed + 1), optional(NotificationSpec.Failed(event.title)))
            NotifyEvent.Drained -> {
                val specs =
                    if (state.done + state.failed ==
                        0
                    ) {
                        emptyList()
                    } else {
                        optional(NotificationSpec.Drained(state.done, state.failed))
                    }
                NotifyDecision(NotifyState(), specs)
            }
            is NotifyEvent.ProgressTick -> {
                val last = state.lastProgressAt
                // 시계가 과거로 가면(now < last) 통과시켜 기준을 다시 잡는다
                val throttled = last != null && event.now >= last && event.now - last < PROGRESS_MIN_INTERVAL_MS
                if (throttled && !event.force) {
                    NotifyDecision(state, emptyList())
                } else {
                    val spec = NotificationSpec.Progress(event.title, event.percent, event.waiting)
                    NotifyDecision(state.copy(lastProgressAt = event.now), listOf(spec))
                }
            }
        }
    }
}
