package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.fakes.VirtualClock
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import io.github.gloriouslegacy.ytdownloader.model.Progress
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.model.Stage
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.rules.FailStage
import io.github.gloriouslegacy.ytdownloader.rules.RunResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** NotifyDriver(D5): QueueEngine 출력(queue·events)을 가짜 흐름으로 주고 specs 를 가상 시간으로 본다. */
class NotifyDriverTest {
    private val options = ItemOptions(Format.BEST, Subs(false, "ko"), thumbnail = false, structured = false, maxN = 5, singleOnly = false)
    private val queue = MutableStateFlow(QueueView(emptyList(), stopped = false, toolGate = false))
    private val events = MutableSharedFlow<QueueEvent>(extraBufferCapacity = 8)
    private val settings = MutableStateFlow(Settings())
    private val specs = mutableListOf<NotificationSpec>()
    private val location = Location("Movies/ytDownloader/a.mp4", "content://media/1")

    private fun TestScope.started() {
        val driver = NotifyDriver(queue, events, settings, VirtualClock(testScheduler), RecordingLogger(), backgroundScope)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { driver.specs.toList(specs) }
        driver.begin()
        runCurrent()
    }

    private fun item(
        id: Long,
        state: ItemState,
        title: String? = "t$id",
    ) = QueueItem(ItemId(id), "https://y/$id", options, title, state, attempt = 1)

    private fun running(
        percent: Double?,
        stage: Stage = Stage.Downloading,
        n: Int? = null,
    ) = ItemState.Running(Progress(percent, null, null), stage, n, m = null)

    private fun TestScope.show(vararg items: QueueItem) {
        queue.value = QueueView(items.toList(), stopped = false, toolGate = false)
        runCurrent()
    }

    private fun progress(
        title: String,
        percent: Double?,
        waiting: Int = 0,
    ) = NotificationSpec.Progress(title, percent, waiting)

    @Test
    fun `T7_4 1초 안 두 번째 값은 버리고 남은 간격 뒤 마지막 값을 한 번 더 보낸다`() =
        runTest {
            started()
            show(item(1, running(10.0)), item(2, ItemState.Waiting))
            advanceTimeBy(300)
            show(item(1, running(20.0)), item(2, ItemState.Waiting))
            advanceTimeBy(300)
            show(item(1, running(30.0)), item(2, ItemState.Waiting))
            assertEquals(listOf(progress("t1", 10.0, 1)), specs)

            advanceTimeBy(399)
            runCurrent()
            assertEquals(1, specs.size)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(listOf(progress("t1", 10.0, 1), progress("t1", 30.0, 1)), specs)

            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(2, specs.size)
        }

    @Test
    fun `T7_4 단계·n·제목·항목이 바뀌면 1초 안이라도 바로 보내고 trailing 은 없다`() =
        runTest {
            started()
            show(item(1, running(10.0)))
            advanceTimeBy(100)
            show(item(1, running(50.0)))
            advanceTimeBy(100)
            show(item(1, running(null, Stage.Converting)))
            advanceTimeBy(100)
            show(item(1, running(null, Stage.Converting), title = "real"))
            advanceTimeBy(100)
            show(item(1, running(null, Stage.Converting, n = 2), title = "real"))
            advanceTimeBy(100)
            show(item(1, ItemState.Skipped), item(2, running(1.0)))
            advanceTimeBy(5_000)
            runCurrent()

            val expected =
                listOf(
                    progress("t1", 10.0),
                    progress("t1", null),
                    progress("real", null),
                    progress("real", null),
                    progress("t2", 1.0),
                )
            assertEquals(expected, specs)
        }

    @Test
    fun `T7_4 진행 항목이 없어지면 버린 값을 보내지 않는다`() =
        runTest {
            started()
            show(item(1, running(10.0)))
            advanceTimeBy(100)
            show(item(1, running(20.0)))
            show(item(1, ItemState.Skipped))
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(progress("t1", 10.0)), specs)
        }

    private fun done(id: Long) = QueueEvent.ItemFinished(item(id, ItemState.Done(false, location)), RunResult.Done(false, location))

    private fun failed(
        id: Long,
        title: String? = "t$id",
    ) = QueueEvent.ItemFinished(
        item(id, ItemState.Failed(FailureReason.LoginRequired, false), title),
        RunResult.Failed(FailureReason.LoginRequired, FailStage.Download),
    )

    @Test
    fun `T10_1 완료·실패 뒤 큐 종료 순으로 보낸다`() =
        runTest {
            started()
            show(item(1, running(10.0)), item(2, ItemState.Waiting, title = null))
            // 큐 상태에 완료·실패가 보이지 않아도(같은 틱 ClearDone·Retry) 이벤트로 보낸다.
            show()
            events.emit(done(1))
            events.emit(failed(2, title = null))
            events.emit(QueueEvent.Drained(done = 1, failed = 1))
            runCurrent()

            val expected =
                listOf(
                    progress("t1", 10.0, 1),
                    NotificationSpec.Done("t1", location),
                    NotificationSpec.Failed("https://y/2"),
                    NotificationSpec.Drained(done = 1, failed = 1),
                )
            assertEquals(expected, specs)
        }

    @Test
    fun `T10_1 완료·실패가 0이면 큐 종료 알림을 생략하고 다음 큐는 새로 센다`() =
        runTest {
            started()
            show(item(1, running(10.0)))
            show(item(1, ItemState.Done(false, location)))
            events.emit(done(1))
            events.emit(QueueEvent.Drained(1, 0))
            runCurrent()
            show(item(1, ItemState.Done(false, location)), item(2, ItemState.Skipped))
            events.emit(QueueEvent.Drained(0, 0))
            runCurrent()

            assertEquals(listOf(progress("t1", 10.0), NotificationSpec.Done("t1", location), NotificationSpec.Drained(1, 0)), specs)
        }

    @Test
    fun `T10_2 알림 끔이면 완료·실패·큐 종료는 보내지 않고 진행 알림만 보낸다`() =
        runTest {
            settings.value = Settings(notify = false)
            started()
            show(item(1, running(10.0)), item(2, ItemState.Waiting))
            events.emit(done(1))
            show(item(1, ItemState.Done(false, location)), item(2, running(null)))
            events.emit(failed(2))
            show(item(1, ItemState.Done(false, location)), item(2, ItemState.Failed(FailureReason.LoginRequired, false)))
            events.emit(QueueEvent.Drained(1, 1))
            runCurrent()

            assertEquals(listOf(progress("t1", 10.0, 1), progress("t2", null)), specs)
        }
}
