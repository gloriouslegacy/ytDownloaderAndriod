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
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** F8 [변경]·F6: 단일 영상 "이미 있음" 완료도 MediaSaver.find 의 uri 를 위치·기록에 남긴다([열기]). */
class ExistsUriTest {
    @Test
    fun singleAlreadyExistsKeepsUri() =
        runTest {
            val media = FakeMediaSaver(mutableSetOf("Movies/ytDownloader/" to "A [best].mp4"))
            val runner = FakeRunner()
            runner.enqueue(Script(listOf(entryLine("""{"_type":"video","id":"v1","title":"A","ext":"mp4"}""")), hold = true))
            val store = FakeTextStore()
            val clock = VirtualClock(testScheduler)
            val logger = RecordingLogger()
            val history = HistoryService(store, media, clock, logger)
            val ports = Ports(runner, FakeTools(), FakeHttp(), store, FakeWorkDir(), media, clock, logger)
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = CoroutineScope(dispatcher + Job())
            try {
                val engine = QueueEngine(ports, ToolPaths("/t/ffmpeg", "/t/qjs"), history, scope, dispatcher)
                engine.begin()
                val options =
                    ItemOptions(Format.BEST, Subs(false, "ko"), thumbnail = false, structured = false, maxN = 5, singleOnly = false)
                engine.enqueue("https://youtu.be/u1", options, Origin.App)
                advanceUntilIdle()
                val expected = Location("Movies/ytDownloader/A [best].mp4", "content://fake/existing/A [best].mp4")
                val items = engine.queue.value.items
                assertEquals(ItemState.Done(true, expected), items.single().state)
                val entry = history.entries.value.single()
                assertEquals(expected, entry.location)
            } finally {
                scope.cancel()
            }
        }
}
