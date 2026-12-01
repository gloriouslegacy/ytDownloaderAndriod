package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.Progress
import io.github.gloriouslegacy.ytdownloader.model.Stage
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.rules.QueueEffect.AddHistory
import io.github.gloriouslegacy.ytdownloader.rules.QueueEffect.CancelRun
import io.github.gloriouslegacy.ytdownloader.rules.QueueEffect.DeletePartials
import io.github.gloriouslegacy.ytdownloader.rules.QueueEffect.Drained
import io.github.gloriouslegacy.ytdownloader.rules.QueueEffect.KeepPartials
import io.github.gloriouslegacy.ytdownloader.rules.QueueEffect.StartRun
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput.Enqueue
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput.RunFinished
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueMachineTest {
    private val opts = ItemOptions(Format.MP3, Subs(false, "ko"), thumbnail = false, structured = false, maxN = 5, singleOnly = false)
    private val loc = Location("Music/ytDownloader/a.mp3", "content://a")
    private val id1 = ItemId(1)
    private val id2 = ItemId(2)
    private val id3 = ItemId(3)

    private fun add(
        n: Int,
        origin: Origin = Origin.App,
        s: QueueState = QueueState(),
    ) = QueueMachine.apply(s, Enqueue((1..n).map { NewItem("https://youtu.be/$it", opts) }, origin))

    private fun QueueState.then(input: QueueInput) = QueueMachine.apply(this, input)

    private fun QueueState.stateOf(id: ItemId) = items.first { it.id == id }.state

    private fun QueueState.runningIds() = items.filter { it.state is ItemState.Running }.map { it.id }

    private fun done(id: ItemId) = RunFinished(id, 1, RunResult.Done(false, loc))

    private fun failed(
        id: ItemId,
        stage: FailStage,
        reason: FailureReason = FailureReason.Raw("x"),
        attempt: Int = 1,
    ) = RunFinished(id, attempt, RunResult.Failed(reason, stage))

    @Test
    fun t5_1_waitingToRunningToDoneWithSingleRunning() {
        val (s, fx) = add(3)
        assertEquals(listOf(id1), s.runningIds())
        assertEquals(listOf(id1), fx.filterIsInstance<StartRun>().map { it.item.id })
        assertEquals(ItemState.Waiting, s.stateOf(id2))

        val (s2, fx2) = s.then(done(id1))
        assertEquals(ItemState.Done(false, loc), s2.stateOf(id1))
        assertEquals(listOf(id2), s2.runningIds())
        assertTrue(fx2.contains(AddHistory(s2.items[0])))
    }

    @Test
    fun t5_1_skipCancelsDeletesPartialsAndIgnoresLateResult() {
        val (s, fx) = add(2).state.then(QueueInput.Skip(id1))
        assertEquals(ItemState.Skipped, s.stateOf(id1))
        assertEquals(listOf(CancelRun(id1), DeletePartials(id1)), fx.take(2))
        assertEquals(listOf(id2), s.runningIds())
        assertTrue(fx.none { it is AddHistory })

        val (late, lateFx) = s.then(done(id1))
        assertEquals(s, late)
        assertTrue(lateFx.isEmpty())
    }

    @Test
    fun t5_2_failureStartsNext() {
        val (s, fx) = add(3).state.then(failed(id1, FailStage.Download))
        assertTrue(s.stateOf(id1) is ItemState.Failed)
        assertEquals(listOf(id2), s.runningIds())
        assertEquals(StartRun(s.items[1]), fx.last())
    }

    @Test
    fun t5_3_stopAllSkipsRunningAndHaltsAutoStart() {
        val (s, fx) = add(3).state.then(QueueInput.StopAll)
        assertTrue(s.stopped)
        assertEquals(ItemState.Skipped, s.stateOf(id1))
        assertEquals(ItemState.Waiting, s.stateOf(id2))
        assertTrue(s.runningIds().isEmpty())
        assertTrue(fx.contains(CancelRun(id1)))
        assertTrue(fx.none { it is StartRun || it is Drained })

        val (resumed, rfx) = s.then(QueueInput.Resume)
        assertEquals(listOf(id2), resumed.runningIds())
        assertTrue(rfx.single() is StartRun)
    }

    @Test
    fun t5_3_appEnqueueKeepsStoppedButShareResumes() {
        val stopped = add(1).state.then(QueueInput.StopAll).state
        val (app, appFx) = add(1, Origin.App, stopped)
        assertTrue(app.stopped)
        assertTrue(appFx.none { it is StartRun })

        val (share, shareFx) = add(1, Origin.Share, stopped)
        assertFalse(share.stopped)
        assertEquals(listOf(id2), shareFx.filterIsInstance<StartRun>().map { it.item.id })
    }

    @Test
    fun t5_4_retryRequeuesAtEndWithSameOptionsAndNextAttempt() {
        val s = add(2).state.then(failed(id1, FailStage.Download)).state
        val (r, _) = s.then(QueueInput.Retry(id1))
        val last = r.items.last()
        assertEquals(id1, last.id)
        assertEquals(opts, last.options)
        assertEquals(2, last.attempt)
        assertEquals(ItemState.Waiting, last.state)
        assertEquals(listOf(id2, id1), r.items.map { it.id })

        val skipped = add(1).state.then(QueueInput.Skip(id1)).state
        val (rs, rfx) = skipped.then(QueueInput.Retry(id1))
        assertEquals(2, rs.items.single().attempt)
        assertEquals(
            2,
            rfx
                .filterIsInstance<StartRun>()
                .single()
                .item.attempt,
        )
    }

    @Test
    fun t5_4_staleResultFromEarlierAttemptIsIgnored() {
        val retried =
            add(1)
                .state
                .then(QueueInput.Skip(id1))
                .state
                .then(QueueInput.Retry(id1))
                .state
        val (s, fx) = retried.then(failed(id1, FailStage.Download, attempt = 1))
        assertEquals(retried, s)
        assertTrue(fx.isEmpty())
    }

    @Test
    fun t5_6_partialsKeptOnlyForDownloadStageFailure() {
        val base = add(1).state
        val dl = base.then(failed(id1, FailStage.Download))
        assertEquals(ItemState.Failed(FailureReason.Raw("x"), keepPartial = true), dl.state.stateOf(id1))
        assertTrue(dl.effects.contains(KeepPartials(id1)))
        assertTrue(dl.effects.none { it is DeletePartials })

        for (stage in listOf(FailStage.Convert, FailStage.Save)) {
            val t = base.then(failed(id1, stage))
            assertEquals(ItemState.Failed(FailureReason.Raw("x"), keepPartial = false), t.state.stateOf(id1))
            assertTrue(t.effects.contains(DeletePartials(id1)))
            assertTrue(t.effects.none { it is KeepPartials })
        }
    }

    @Test
    fun t5_6_downloadStageFailureDeletesPartialsForNoSpaceLoginUnavailablePostprocess() {
        val base = add(1).state
        val deleted =
            listOf(FailureReason.NoSpace, FailureReason.LoginRequired, FailureReason.Unavailable("gone"), FailureReason.Postprocess)
        for (reason in deleted) {
            val t = base.then(failed(id1, FailStage.Download, reason))
            assertEquals(ItemState.Failed(reason, keepPartial = false), t.state.stateOf(id1))
            assertTrue(t.effects.contains(DeletePartials(id1)))
            assertTrue(t.effects.none { it is KeepPartials })
        }
        val partial = base.then(failed(id1, FailStage.Download, FailureReason.Partial(1, 3)))
        assertEquals(ItemState.Failed(FailureReason.Partial(1, 3), keepPartial = true), partial.state.stateOf(id1))
        assertTrue(partial.effects.contains(KeepPartials(id1)))
    }

    @Test
    fun t5_6_doneDeletesPartialsBeforeHistory() {
        val (s, fx) = add(1).state.then(done(id1))
        assertEquals(listOf(DeletePartials(id1), AddHistory(s.items[0])), fx.filter { it is DeletePartials || it is AddHistory })
    }

    @Test
    fun t5_1_progressedUpdatesRunningAndTitleWithoutEffects() {
        val base = add(2).state
        val running = ItemState.Running(Progress(42.0, 1000, 5), Stage.Converting, n = 2, m = 3)
        val (s, fx) = base.then(QueueInput.Progressed(id1, 1, running, "Title"))
        assertEquals(running, s.stateOf(id1))
        assertEquals("Title", s.items[0].title)
        assertTrue(fx.isEmpty())

        val kept = s.then(QueueInput.Progressed(id1, 1, running.copy(n = 3), title = null)).state
        assertEquals("Title", kept.items[0].title)
        assertEquals(3, (kept.stateOf(id1) as ItemState.Running).n)
    }

    @Test
    fun t5_1_progressedFromOtherAttemptOrItemIsIgnored() {
        val running = ItemState.Running(Progress(10.0, null, null), Stage.Downloading, n = null, m = null)
        val base = add(2).state
        for (input in listOf(QueueInput.Progressed(id1, 2, running, "x"), QueueInput.Progressed(id2, 1, running, "x"))) {
            val (s, fx) = base.then(input)
            assertEquals(base, s)
            assertTrue(fx.isEmpty())
        }

        val skipped = base.then(QueueInput.Skip(id1)).state
        val (late, lateFx) = skipped.then(QueueInput.Progressed(id1, 1, running, "x"))
        assertEquals(skipped, late)
        assertTrue(lateFx.isEmpty())
    }

    @Test
    fun t5_6_clearDoneRemovesEndedRowsAndDeletesKeptPartials() {
        val s =
            add(3)
                .state
                .then(failed(id1, FailStage.Download))
                .state
                .then(failed(id2, FailStage.Convert))
                .state
        val (c, fx) = s.then(QueueInput.ClearDone)
        assertEquals(listOf(id3), c.items.map { it.id })
        assertEquals(listOf(DeletePartials(id1)), fx)
    }

    @Test
    fun deleteRemovesOnlyWaiting() {
        val s = add(2).state
        assertEquals(s, s.then(QueueInput.Delete(id1)).state)
        val (d, fx) = s.then(QueueInput.Delete(id2))
        assertEquals(listOf(id1), d.items.map { it.id })
        assertEquals(listOf(DeletePartials(id2)), fx)
    }

    @Test
    fun toolMissingFailsItemAndStopsQueue() {
        val (s, fx) = add(2).state.then(failed(id1, FailStage.Download, FailureReason.ToolMissing))
        assertTrue(s.stopped)
        assertTrue(s.runningIds().isEmpty())
        assertTrue(fx.none { it is StartRun })
    }

    @Test
    fun t10_6_systemLimitFailsRunningKeepsPartialsAndStops() {
        val (s, fx) = add(2).state.then(QueueInput.SystemLimit)
        assertTrue(s.stopped)
        assertEquals(ItemState.Failed(FailureReason.SystemLimit, keepPartial = true), s.stateOf(id1))
        assertEquals(listOf(CancelRun(id1), KeepPartials(id1), AddHistory(s.items[0])), fx)
    }

    @Test
    fun drainedOnceWhenNothingWaitingOrRunningWithCountsSinceLastDrain() {
        val s = add(2).state.then(done(id1)).state
        val (d, fx) = s.then(failed(id2, FailStage.Convert))
        assertEquals(Drained(done = 1, failed = 1), fx.last())
        assertEquals(0, d.done)
        assertEquals(0, d.failed)

        val (_, again) = d.then(QueueInput.ClearDone)
        assertTrue(again.none { it is Drained })
    }

    @Test
    fun toolGateDeniedWhileActiveAndBlocksEnqueueWhileHeld() {
        val active = add(1).state
        val denied = active.then(QueueInput.ToolGateStart)
        assertEquals(listOf(QueueEffect.ToolGateDenied), denied.effects)
        assertFalse(denied.state.toolGate)

        val (gated, gfx) = QueueState().then(QueueInput.ToolGateStart)
        assertEquals(listOf(QueueEffect.ToolGateGranted), gfx)
        assertEquals(listOf(QueueEffect.ToolGateDenied), gated.then(QueueInput.ToolGateStart).effects)

        val (rejected, rfx) = add(1, Origin.Share, gated)
        assertEquals(gated, rejected)
        assertEquals(listOf(QueueEffect.EnqueueRejected), rfx)

        val (open, ofx) = gated.then(QueueInput.ToolGateEnd)
        assertFalse(open.toolGate)
        assertTrue(ofx.isEmpty())
    }
}
