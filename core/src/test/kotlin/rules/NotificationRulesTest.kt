package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationRulesTest {
    private val loc = Location("Movies/ytDownloader/a.mp4", "content://media/1")

    private fun run(
        events: List<NotifyEvent>,
        notifyOn: Boolean,
    ): List<NotificationSpec> {
        var state = NotifyState()
        return events.flatMap { e ->
            val d = NotificationRules.handle(state, e, notifyOn)
            state = d.state
            d.specs
        }
    }

    // T10.1
    @Test
    fun eachEventYieldsItsSpec() {
        val specs =
            run(
                listOf(
                    NotifyEvent.ProgressTick("A", 42.0, 1, now = 0),
                    NotifyEvent.ItemDone("A", loc),
                    NotifyEvent.ItemFailed("B"),
                    NotifyEvent.Drained,
                ),
                notifyOn = true,
            )
        assertEquals(
            listOf(
                NotificationSpec.Progress("A", 42.0, 1),
                NotificationSpec.Done("A", loc),
                NotificationSpec.Failed("B"),
                NotificationSpec.Drained(done = 1, failed = 1),
            ),
            specs,
        )
    }

    @Test
    fun drainedSkippedWhenNothingFinishedSincePreviousDrain() {
        val specs = run(listOf(NotifyEvent.ItemDone("A", loc), NotifyEvent.Drained, NotifyEvent.Drained), notifyOn = true)
        assertEquals(listOf(NotificationSpec.Done("A", loc), NotificationSpec.Drained(1, 0)), specs)
    }

    @Test
    fun drainedResetsCounts() {
        val d = NotificationRules.handle(NotifyState(done = 2, failed = 1, lastProgressAt = 5), NotifyEvent.Drained, true)
        assertEquals(NotifyState(), d.state)
        assertEquals(listOf(NotificationSpec.Drained(2, 1)), d.specs)
    }

    // T10.2
    @Test
    fun notifyOffSendsOnlyProgress() {
        val specs =
            run(
                listOf(
                    NotifyEvent.ProgressTick("A", null, 0, now = 0),
                    NotifyEvent.ItemDone("A", loc),
                    NotifyEvent.ItemFailed("B"),
                    NotifyEvent.Drained,
                ),
                notifyOn = false,
            )
        assertEquals(listOf(NotificationSpec.Progress("A", null, 0)), specs)
    }

    @Test
    fun notifyOffStillCountsForLaterDrain() {
        val off = NotificationRules.handle(NotifyState(), NotifyEvent.ItemDone("A", loc), false)
        assertEquals(1, off.state.done)
        assertEquals(listOf(NotificationSpec.Drained(1, 0)), NotificationRules.handle(off.state, NotifyEvent.Drained, true).specs)
    }

    // T7.4
    @Test
    fun progressThrottledToOncePerSecond() {
        val specs =
            run(
                listOf(0L, 400L, 999L, 1000L, 1500L, 2100L).mapIndexed { i, t ->
                    NotifyEvent.ProgressTick("A", i.toDouble(), 0, now = t)
                },
                notifyOn = true,
            )
        assertEquals(
            listOf(
                NotificationSpec.Progress("A", 0.0, 0),
                NotificationSpec.Progress("A", 3.0, 0),
                NotificationSpec.Progress("A", 5.0, 0),
            ),
            specs,
        )
    }

    // T7.4 시계가 과거로 돌아가면(now < lastProgressAt) 진행 알림을 보내고 기준 시각을 다시 잡는다
    @Test
    fun progressSentWhenClockGoesBackwards() {
        val specs =
            run(
                listOf(10_000L, 5_000L, 5_400L).mapIndexed { i, t ->
                    NotifyEvent.ProgressTick("A", i.toDouble(), 0, now = t)
                },
                notifyOn = true,
            )
        assertEquals(listOf(NotificationSpec.Progress("A", 0.0, 0), NotificationSpec.Progress("A", 1.0, 0)), specs)
    }

    // T7.4 force(항목·단계·n·제목 바뀜)면 1초 안이라도 보내고 기준 시각을 다시 잡는다
    @Test
    fun forcedProgressBypassesThrottleAndResetsBase() {
        val specs =
            run(
                listOf(
                    NotifyEvent.ProgressTick("A", 10.0, 1, now = 0),
                    NotifyEvent.ProgressTick("B", 0.0, 0, now = 300, force = true),
                    NotifyEvent.ProgressTick("B", 5.0, 0, now = 900),
                    NotifyEvent.ProgressTick("B", 9.0, 0, now = 1300),
                ),
                notifyOn = false,
            )
        assertEquals(
            listOf(
                NotificationSpec.Progress("A", 10.0, 1),
                NotificationSpec.Progress("B", 0.0, 0),
                NotificationSpec.Progress("B", 9.0, 0),
            ),
            specs,
        )
    }
}
