package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.FakeHttp
import io.github.gloriouslegacy.ytdownloader.fakes.FakeMediaSaver
import io.github.gloriouslegacy.ytdownloader.fakes.FakeRunner
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTextStore
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTools
import io.github.gloriouslegacy.ytdownloader.fakes.FakeWorkDir
import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.fakes.Script
import io.github.gloriouslegacy.ytdownloader.fakes.VirtualClock
import io.github.gloriouslegacy.ytdownloader.fakes.entryLine
import io.github.gloriouslegacy.ytdownloader.fakes.fileLine
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.port.Exit
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.TextStore
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import io.github.gloriouslegacy.ytdownloader.port.YtDlpRunner
import io.github.gloriouslegacy.ytdownloader.rules.FailStage
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.rules.RunResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueEngineTest {
    private val journal = mutableListOf<String>()
    private val runner = FakeRunner(journal)
    private val workDir = FakeWorkDir(journal = journal)
    private val store = FakeTextStore()
    private val media = FakeMediaSaver()
    private val events = mutableListOf<QueueEvent>()
    private val logger = RecordingLogger()
    private lateinit var history: HistoryService
    private var engineScope: CoroutineScope? = null
    private val options = ItemOptions(Format.BEST, Subs(false, "ko"), thumbnail = false, structured = false, maxN = 5, singleOnly = false)

    /** 취소가 리퍼 완료까지 3초 걸리는 실행기(D5 완료 대기 단언용). */
    private class SlowCancelRunner(
        private val inner: FakeRunner,
    ) : YtDlpRunner by inner {
        override suspend fun cancel(runId: String) {
            delay(3_000)
            inner.cancel(runId)
        }
    }

    @After
    fun cancelEngine() {
        engineScope?.cancel()
    }

    private suspend fun TestScope.started(
        runner: YtDlpRunner = this@QueueEngineTest.runner,
        textStore: TextStore = store,
    ): QueueEngine {
        val clock = VirtualClock(testScheduler)
        history = HistoryService(textStore, media, clock, logger)
        val ports = Ports(runner, FakeTools(), FakeHttp(), textStore, workDir, media, clock, logger)
        // backgroundScope 작업은 advanceUntilIdle 이 기다리지 않으므로 테스트 스케줄러 위 별도 스코프(끝에 취소)에 띄운다.
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + Job()).also { engineScope = it }
        val engine = QueueEngine(ports, ToolPaths("/t/ffmpeg", "/t/qjs"), history, scope, dispatcher)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { engine.events.toList(events) }
        engine.begin()
        return engine
    }

    private fun ok(
        id: Long,
        title: String,
    ) = Script(
        listOf(
            entryLine("""{"_type":"video","id":"v$id","title":"$title","ext":"mp4"}"""),
            fileLine("""{"id":"v$id","title":"$title","ext":"mp4","filepath":"/work/$id/v$id.mp4"}"""),
        ),
    )

    private val unavailable = Script(listOf("ERROR: [youtube] v2: Video unavailable"), exit = Exit.Code(1))
    private val hold = Script(hold = true)

    private fun urls(vararg n: Int) = n.joinToString("\n") { "https://youtu.be/u$it" }

    private suspend fun QueueEngine.add(text: String) = enqueue(text, options, Origin.App)

    private fun QueueEngine.item(id: Long) = queue.value.items.first { it.id == ItemId(id) }

    @Test
    fun t5_1_enqueueRunsToDoneWithTitleHistoryAndDrain() =
        runTest {
            runner.enqueue(ok(1, "A"))
            val engine = started()
            assertEquals(EnqueueOutcome(1, emptyList(), rejected = false), engine.add(urls(1)))
            assertTrue(engine.item(1).state is ItemState.Running)
            advanceUntilIdle()
            val item = engine.item(1)
            assertEquals(ItemState.Done(false, Location("Movies/ytDownloader/A [best].mp4", "content://fake/1")), item.state)
            assertEquals("A", item.title)
            assertEquals(listOf("workdir.deleteAll", "runner.run item-1-1-p1", "workdir.delete 1"), journal)
            val entry = history.entries.value.single()
            assertEquals("A", entry.title)
            val finished = QueueEvent.ItemFinished(item, RunResult.Done(false, (item.state as ItemState.Done).location))
            assertEquals(listOf(finished, QueueEvent.Drained(1, 0)), events)
        }

    @Test
    fun t5_2_failureStartsNextAutomatically() =
        runTest {
            runner.enqueue(ok(1, "A"), unavailable, ok(3, "C"))
            val engine = started()
            engine.add(urls(1, 2, 3))
            advanceUntilIdle()
            assertTrue(engine.item(1).state is ItemState.Done)
            val failed = engine.item(2).state as ItemState.Failed
            assertTrue(failed.reason is FailureReason.Unavailable)
            assertFalse(failed.keepPartial)
            assertTrue(engine.item(3).state is ItemState.Done)
            assertEquals(listOf("item-1-1-p1", "item-2-1-p1", "item-3-1-p1"), runner.calls.map { it.runId })
            // 완료·실패 이벤트가 모두 큐 종료보다 먼저 온다.
            val finished = events.dropLast(1).map { (it as QueueEvent.ItemFinished).item }
            assertEquals(listOf(engine.item(1), engine.item(2), engine.item(3)), finished)
            assertEquals(QueueEvent.Drained(2, 1), events.last())
        }

    @Test
    fun t5_3_t10_4_stopAllSkipsRunningHaltsAutoStartUntilResume() =
        runTest {
            runner.enqueue(hold, ok(2, "B"))
            val engine = started()
            engine.add(urls(1, 2))
            advanceUntilIdle()
            engine.post(QueueInput.StopAll)
            advanceUntilIdle()
            assertEquals(ItemState.Skipped, engine.item(1).state)
            assertEquals(ItemState.Waiting, engine.item(2).state)
            assertTrue(engine.queue.value.stopped)
            assertEquals(listOf("item-1-1-p1"), runner.cancels)
            assertEquals(1, runner.calls.size)
            assertEquals(listOf(ItemId(1)), workDir.deleted)
            engine.post(QueueInput.Resume)
            advanceUntilIdle()
            assertTrue(engine.item(2).state is ItemState.Done)
            assertEquals(2, runner.calls.size)
        }

    @Test
    fun t5_1_skipWaitsForCancelThenDeletesThenStartsNext() =
        runTest {
            val engine = started(SlowCancelRunner(runner))
            runner.enqueue(hold, ok(2, "B"))
            engine.add(urls(1, 2))
            advanceUntilIdle()
            engine.post(QueueInput.Skip(ItemId(1)))
            runCurrent()
            // 화면 상태는 즉시 다음 항목이 진행 중, 실제 실행은 이전 프로세스 종료·폴더 삭제 뒤(D5).
            assertEquals(ItemState.Skipped, engine.item(1).state)
            assertTrue(engine.item(2).state is ItemState.Running)
            assertEquals(listOf("workdir.deleteAll", "runner.run item-1-1-p1"), journal)
            advanceUntilIdle()
            val expected =
                listOf(
                    "workdir.deleteAll",
                    "runner.run item-1-1-p1",
                    "runner.cancel item-1-1-p1",
                    "workdir.delete 1",
                    "runner.run item-2-1-p1",
                    "workdir.delete 2",
                )
            assertEquals(expected, journal)
            assertTrue(testScheduler.currentTime >= 3_000)
            assertTrue(engine.item(2).state is ItemState.Done)
        }

    @Test
    fun t5_4_retryRequeuesAtEndWithSameIdOptionsAndNextAttempt() =
        runTest {
            runner.enqueue(unavailable, hold, ok(1, "A"))
            val engine = started()
            engine.add(urls(1, 2))
            advanceUntilIdle()
            engine.post(QueueInput.Retry(ItemId(1)))
            advanceUntilIdle()
            val items = engine.queue.value.items
            assertEquals(listOf(ItemId(2), ItemId(1)), items.map { it.id })
            val again = engine.item(1)
            assertEquals(ItemState.Waiting, again.state)
            assertEquals(2, again.attempt)
            assertEquals(options, again.options)
            engine.post(QueueInput.Skip(ItemId(2)))
            advanceUntilIdle()
            assertEquals("item-1-2-p1", runner.calls.last().runId)
            assertTrue(engine.item(1).state is ItemState.Done)
        }

    @Test
    fun t10_6_systemLimitFailsRunningKeepsPartialsStopsAndCancels() =
        runTest {
            runner.enqueue(hold)
            val engine = started()
            engine.add(urls(1, 2))
            advanceUntilIdle()
            engine.post(QueueInput.SystemLimit)
            advanceUntilIdle()
            assertEquals(ItemState.Failed(FailureReason.SystemLimit, keepPartial = true), engine.item(1).state)
            assertEquals(ItemState.Waiting, engine.item(2).state)
            assertTrue(engine.queue.value.stopped)
            assertEquals(listOf("item-1-1-p1"), runner.cancels)
            assertTrue(workDir.deleted.isEmpty())
            val entry = history.entries.value.single()
            assertEquals(FailureReason.SystemLimit, entry.failure)
            assertEquals(1, runner.calls.size)
            val failed = RunResult.Failed(FailureReason.SystemLimit, FailStage.Download)
            assertEquals(listOf<QueueEvent>(QueueEvent.ItemFinished(engine.item(1), failed)), events)
        }

    /** 알림 구동을 엔진 스코프(같은 테스트 디스패처)에 붙이고 낸 알림을 모은다. begin 이 돌아오면 이벤트 구독이 걸려 있어야 한다(D5). */
    private fun TestScope.notifySpecs(engine: QueueEngine): List<NotificationSpec> {
        val specs = mutableListOf<NotificationSpec>()
        val clock = VirtualClock(testScheduler)
        val driver = NotifyDriver(engine.queue, engine.events, MutableStateFlow(Settings()), clock, RecordingLogger(), engineScope!!)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { driver.specs.toList(specs) }
        driver.begin()
        return specs
    }

    @Test
    fun t10_1_itemFinishedRightAfterNotifyBeginIsNotMissed() =
        runTest {
            runner.enqueue(hold)
            val engine = started()
            engine.add(urls(1))
            advanceUntilIdle()
            // Engine.start 처럼 begin 직후 바로 이벤트가 나도(스케줄러를 돌리지 않음) 놓치지 않는다.
            val specs = notifySpecs(engine)
            engine.post(QueueInput.RunFinished(ItemId(1), 1, RunResult.Failed(FailureReason.LoginRequired, FailStage.Download)))
            advanceUntilIdle()
            val expected = listOf(NotificationSpec.Failed("https://youtu.be/u1"), NotificationSpec.Drained(0, 1))
            assertEquals(expected, specs.filterNot { it is NotificationSpec.Progress })
        }

    @Test
    fun effectCrashIsLoggedAndQueueKeepsRunning() =
        runTest {
            // 기록 저장(AddHistory 효과)이 예상 밖 예외를 던져도 작업자 루프가 살아 다음 추가·실행이 진행된다.
            val broken =
                object : TextStore by store {
                    override suspend fun write(
                        name: String,
                        text: String,
                    ): IoResult<Unit> = error("write bug")
                }
            runner.enqueue(ok(1, "A"), ok(2, "B"))
            val engine = started(textStore = broken)
            engine.add(urls(1))
            advanceUntilIdle()
            assertEquals(1, engine.add(urls(2)).added)
            advanceUntilIdle()
            assertTrue(engine.item(2).state is ItemState.Done)
            assertEquals(2, logger.entries.count { it.event == "queue.crash" && it.level == LogLevel.Error })
        }

    @Test
    fun t10_1_doneThenClearDoneInSameTickStillNotifiesDone() =
        runTest {
            runner.enqueue(hold)
            val engine = started()
            val specs = notifySpecs(engine)
            engine.add(urls(1))
            advanceUntilIdle()
            val location = Location("Movies/ytDownloader/a.mp4", null)
            engine.post(QueueInput.RunFinished(ItemId(1), 1, RunResult.Done(false, location)))
            engine.post(QueueInput.ClearDone)
            advanceUntilIdle()
            assertEquals(emptyList<Any>(), engine.queue.value.items)
            val expected = listOf(NotificationSpec.Done("https://youtu.be/u1", location), NotificationSpec.Drained(1, 0))
            assertEquals(expected, specs.filterNot { it is NotificationSpec.Progress })
        }

    @Test
    fun t10_1_failedThenRetryInSameTickStillNotifiesFailed() =
        runTest {
            runner.enqueue(hold, hold)
            val engine = started()
            val specs = notifySpecs(engine)
            engine.add(urls(1))
            advanceUntilIdle()
            engine.post(QueueInput.RunFinished(ItemId(1), 1, RunResult.Failed(FailureReason.LoginRequired, FailStage.Download)))
            engine.post(QueueInput.Retry(ItemId(1)))
            advanceUntilIdle()
            assertEquals(2, engine.item(1).attempt)
            // 실패 전이 직후 대기·진행이 0개였으므로 큐 종료도 그 뒤에 나간다.
            val expected = listOf(NotificationSpec.Failed("https://youtu.be/u1"), NotificationSpec.Drained(0, 1))
            assertEquals(expected, specs.filterNot { it is NotificationSpec.Progress })
        }

    @Test
    fun logsAreBatchedEvery100ms() =
        runTest {
            val lines = listOf("[youtube] u1: Downloading webpage", "[info] u1: Downloading 1 format(s): 18")
            runner.enqueue(Script(lines, hold = true))
            val engine = started()
            engine.add(urls(1))
            advanceTimeBy(99)
            assertEquals(emptyList<String>(), engine.logs.value)
            advanceTimeBy(2)
            assertEquals(listOf("── https://youtu.be/u1 ──") + lines, engine.logs.value)
        }

    @Test
    fun t7_6_clearLogsEmptiesAtOnceKeepsRunningItemAndNewLinesAccumulate() =
        runTest {
            runner.enqueue(Script(listOf("[youtube] u1: one"), hold = true), Script(listOf("[youtube] u2: two"), hold = true))
            val engine = started()
            engine.add(urls(1, 2))
            advanceUntilIdle()
            assertEquals(2, engine.logs.value.size)
            engine.post(QueueInput.ClearLogs)
            runCurrent()
            assertEquals(emptyList<String>(), engine.logs.value)
            assertTrue(engine.item(1).state is ItemState.Running)
            engine.post(QueueInput.Skip(ItemId(1)))
            advanceUntilIdle()
            assertEquals(listOf("── https://youtu.be/u2 ──", "[youtube] u2: two"), engine.logs.value)
        }

    @Test
    fun t7_7_headerLineBeforeEachStartAndRetryUsesTitleWhenKnown() =
        runTest {
            val entry = entryLine("""{"_type":"video","id":"v1","title":"A","ext":"mp4"}""")
            val fail = Script(listOf(entry, "ERROR: [youtube] v1: Video unavailable"), exit = Exit.Code(1))
            runner.enqueue(fail, Script(listOf("[youtube] v1: again"), hold = true))
            val engine = started()
            engine.add(urls(1))
            advanceUntilIdle()
            assertEquals("A", engine.item(1).title)
            engine.post(QueueInput.Retry(ItemId(1)))
            advanceUntilIdle()
            val expected = listOf("── https://youtu.be/u1 ──", "ERROR: [youtube] v1: Video unavailable", "── A ──", "[youtube] v1: again")
            assertEquals(expected, engine.logs.value)
        }

    @Test
    fun t7_7_skipHeaderOfNextItemComesAfterLinesEmittedWhileCancelWaits() =
        runTest {
            // 항목1 은 1초마다 한 줄, 취소(리퍼)는 3초 걸린다 — 그동안 나온 줄이 항목2 머리줄보다 앞서야 한다(F7).
            val engine = started(SlowCancelRunner(runner))
            runner.enqueue(Script(listOf("a1", "a2", "a3"), delayMs = 1_000, hold = true), Script(listOf("b1"), hold = true))
            engine.add(urls(1, 2))
            advanceTimeBy(1_500)
            engine.post(QueueInput.Skip(ItemId(1)))
            advanceUntilIdle()
            assertEquals(listOf("── https://youtu.be/u1 ──", "a1", "a2", "a3", "── https://youtu.be/u2 ──", "b1"), engine.logs.value)
        }

    @Test
    fun f3_duplicateAndNotUrlWarningsGoToEvents() =
        runTest {
            runner.enqueue(hold)
            val engine = started()
            engine.add(urls(1))
            assertEquals(EnqueueOutcome(0, listOf("hello"), rejected = false), engine.add(urls(1) + "\nhello"))
            advanceUntilIdle()
            val warnings = mapOf(IntakeWarning.NotUrl to 1, IntakeWarning.Duplicate to 1)
            assertEquals(listOf<QueueEvent>(QueueEvent.IntakeWarnings(warnings, Origin.App)), events)
            assertEquals(1, engine.queue.value.items.size)
        }

    @Test
    fun f4_shareExtractsUrlsAndResumesStoppedQueue() =
        runTest {
            runner.enqueue(ok(1, "S"))
            val engine = started()
            engine.post(QueueInput.StopAll)
            val outcome = engine.enqueue("이거 봐 https://youtu.be/s?si=x 좋아", options, Origin.Share)
            assertEquals(1, outcome.added)
            assertFalse(engine.queue.value.stopped)
            assertEquals("https://youtu.be/s?si=x", engine.item(1).url)
            advanceUntilIdle()
            assertTrue(engine.item(1).state is ItemState.Done)
        }

    @Test
    fun toolGateBlocksEnqueueWhileHeldAndIsDeniedWhileActive() =
        runTest {
            runner.enqueue(hold)
            val engine = started()
            assertTrue(engine.start())
            assertEquals(EnqueueOutcome(0, listOf("https://youtu.be/u1"), rejected = true), engine.add(urls(1)))
            engine.end()
            assertEquals(1, engine.add(urls(1)).added)
            assertFalse(engine.start())
        }

    @Test
    fun toolGateIsReleasedWhenStartCallerIsCancelledWhileWaiting() =
        runTest {
            runner.enqueue(hold)
            val engine = started()
            // 즉시 실행돼 ToolGateStart 를 보내고 응답 대기에서 멈춘다(액터는 아직 안 돎).
            val caller = launch(UnconfinedTestDispatcher(testScheduler)) { engine.start() }
            caller.cancel()
            advanceUntilIdle()
            assertTrue(caller.isCancelled)
            assertFalse(engine.queue.value.toolGate)
            assertEquals(EnqueueOutcome(1, emptyList(), rejected = false), engine.add(urls(1)))
        }
}
