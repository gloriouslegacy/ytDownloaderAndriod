package io.github.gloriouslegacy.ytdownloader.fakes

import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.port.Exit
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class FakesTest {
    private val id = ItemId(7)

    @Test
    fun runnerPlaysScriptWithDelaysInVirtualTime() =
        runTest {
            val runner = FakeRunner()
            runner.enqueue(Script(listOf(entryLine("{\"id\":\"a\"}"), fileLine("{\"id\":\"a\"}")), delayMs = 500, exit = Exit.Code(1)))
            val lines = mutableListOf<String>()
            val exit = async { runner.run(listOf("--", "u"), "item-7-1") { lines += it } }
            advanceTimeBy(501)
            assertEquals(listOf("YTD1 ENTRY {\"id\":\"a\"}"), lines)
            assertEquals(Exit.Code(1), exit.await())
            assertEquals(1_000L, testScheduler.currentTime)
            assertEquals(2, lines.size)
            assertEquals(listOf(FakeRunner.Call(listOf("--", "u"), "item-7-1")), runner.calls)
        }

    @Test
    fun runnerCancelDuringDelayReturnsCancelResponse() =
        runTest {
            val journal = mutableListOf<String>()
            val runner = FakeRunner(journal)
            runner.enqueue(Script(listOf("a", "b"), delayMs = 1_000))
            val lines = mutableListOf<String>()
            val exit = async { runner.run(emptyList(), "r1") { lines += it } }
            advanceTimeBy(1_500)
            runner.cancel("r1")
            assertEquals(Exit.Cancelled, exit.await())
            assertEquals(listOf("a"), lines)
            assertEquals(listOf("runner.run r1", "runner.cancel r1"), journal)
        }

    @Test
    fun runnerHoldWaitsForCancelAndUsesScriptedCancelResponse() =
        runTest {
            val runner = FakeRunner()
            runner.enqueue(Script(listOf("x"), hold = true, onCancel = Exit.Code(143)))
            val exit = async { runner.run(emptyList(), "r1") {} }
            advanceTimeBy(60_000)
            assertFalse(exit.isCompleted)
            launch { runner.cancel("r1") }
            assertEquals(Exit.Code(143), exit.await())
            assertEquals(listOf("r1"), runner.cancels)
        }

    @Test
    fun runnerCancelBeforeRunAndScriptOrder() =
        runTest {
            val runner = FakeRunner()
            runner.enqueue(Script(listOf("a")), Script(exit = Exit.NotStarted("missing")))
            runner.cancel("r1")
            assertEquals(Exit.Cancelled, runner.run(emptyList(), "r1") {})
            assertEquals(Exit.NotStarted("missing"), runner.run(emptyList(), "r2") {})
        }

    @Test
    fun textStoreReadsWritesBacksUpAndInjectsWriteFailure() =
        runTest {
            val store = FakeTextStore()
            assertEquals(IoResult.Err(IoError.NotFound, "settings.json"), store.read("settings.json"))
            assertEquals(IoResult.Ok(Unit), store.write("settings.json", "{}"))
            assertEquals(IoResult.Ok("{}"), store.read("settings.json"))
            store.backup("settings.json")
            assertEquals(mapOf("settings.json.bak" to "{}"), store.files)
            store.writeFailure = IoError.NoSpace
            assertEquals(IoResult.Err(IoError.NoSpace, "h.json"), store.write("h.json", "[]"))
            assertEquals(listOf("settings.json" to "{}"), store.writes)
        }

    @Test
    fun workDirKeepsMemoryTreeAndRecordsDeletes() =
        runTest {
            val journal = mutableListOf<String>()
            val work = FakeWorkDir(journal = journal)
            assertEquals(IoResult.Ok("/work/7"), work.itemDir(id))
            val out = work.addOutput(id, "a.mp4")
            work.addPartial(id, "a.mp4.part")
            work.clearPartials(id)
            assertTrue(work.partials(id).isEmpty())
            assertEquals(IoResult.Ok(listOf(out)), work.outputs(id))
            work.delete(id)
            assertEquals(IoResult.Ok(emptyList<String>()), work.outputs(id))
            work.deleteAll()
            assertEquals(listOf(id), work.deleted)
            assertEquals(1, work.deleteAllCount)
            assertEquals(listOf("workdir.clearPartials 7", "workdir.delete 7", "workdir.deleteAll"), journal)
        }

    @Test
    fun mediaSaverExistsSaveFailureAndAliveTable() =
        runTest {
            val media = FakeMediaSaver(mutableSetOf("Movies/ytDownloader" to "a.mp4"))
            assertEquals(IoResult.Ok(true), media.exists("Movies/ytDownloader", "a.mp4"))
            val uri = (media.save("/work/7/b.mp4", "Movies/ytDownloader", "b.mp4", "video/mp4") as IoResult.Ok).value
            assertEquals(IoResult.Ok(true), media.exists("Movies/ytDownloader", "b.mp4"))
            assertEquals(IoResult.Ok(true), media.isAlive(uri))
            media.alive[uri] = false
            assertEquals(IoResult.Ok(false), media.isAlive(uri))
            media.saveFailure = IoError.Io
            assertEquals(IoResult.Err(IoError.Io, "c.mp4"), media.save("/f", "r", "c.mp4", "video/mp4"))
            assertEquals(1, media.saved.size)
        }

    @Test
    fun findReturnsUriOnlyForExisting() =
        runTest {
            val media = FakeMediaSaver(mutableSetOf("Movies/ytDownloader" to "a.mp4"))
            assertEquals(IoResult.Ok("content://fake/existing/a.mp4"), media.find("Movies/ytDownloader", "a.mp4"))
            assertEquals(IoResult.Ok(null), media.find("Movies/ytDownloader", "b.mp4"))
            val uri = (media.save("/work/7/b.mp4", "Movies/ytDownloader", "b.mp4", "video/mp4") as IoResult.Ok).value
            assertEquals(IoResult.Ok(uri), media.find("Movies/ytDownloader", "b.mp4"))
            assertEquals(IoResult.Ok(null), media.find("Music/ytDownloader", "b.mp4"))
        }

    @Test
    fun toolsAndHttpAnswerFromTables() =
        runTest {
            val v = ToolVersions(mapOf(ToolId.YtDlp to "2026.11.01"))
            val tools = FakeTools(prepareResult = IoResult.Ok(v), installResult = IoResult.Err(IoError.VersionCheck))
            assertEquals(IoResult.Ok(v), tools.prepare())
            assertEquals(IoResult.Ok(v), tools.versions())
            assertEquals(IoResult.Err(IoError.VersionCheck), tools.installYtDlp("/s/yt-dlp"))
            tools.reset()
            assertEquals(listOf(1, 1, "/s/yt-dlp"), listOf(tools.prepareCount, tools.resetCount, tools.installed.single()))

            val http = FakeHttp(json = mutableMapOf("u" to IoResult.Ok("{}")), files = mutableMapOf("f" to IoResult.Ok(3L)))
            assertEquals(IoResult.Ok("{}"), http.getJson("u"))
            assertEquals(IoResult.Err(IoError.HttpStatus, "404"), http.getJson("x"))
            assertEquals(IoResult.Ok(3L), http.download("f", "/d"))
            assertEquals(listOf("u", "x"), http.requests)
            assertEquals(listOf("f" to "/d"), http.downloads)
        }

    @Test
    fun clocksAndLogger() =
        runTest {
            val fixed = FixedClock(Instant.ofEpochMilli(1_000))
            fixed.advance(Duration.ofHours(24))
            assertEquals(Instant.ofEpochMilli(1_000 + 86_400_000), fixed.now())

            val virtual = VirtualClock(testScheduler, Instant.ofEpochMilli(5))
            delay(1_000)
            assertEquals(Instant.ofEpochMilli(1_005), virtual.now())

            val logger = RecordingLogger()
            logger.log(LogLevel.Info, "run_end", mapOf("item" to 7))
            assertEquals(listOf(RecordingLogger.Entry(LogLevel.Info, "run_end", mapOf("item" to 7))), logger.entries)
            assertEquals(listOf("run_end"), logger.events())
        }
}
