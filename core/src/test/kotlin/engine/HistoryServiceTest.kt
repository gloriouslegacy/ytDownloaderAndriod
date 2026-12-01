package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.FakeMediaSaver
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTextStore
import io.github.gloriouslegacy.ytdownloader.fakes.FixedClock
import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.TextStore
import io.github.gloriouslegacy.ytdownloader.rules.CorruptCause
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryServiceTest {
    private val store = FakeTextStore()
    private val media = FakeMediaSaver()
    private val logger = RecordingLogger()

    private fun service() = HistoryService(store, media, FixedClock(), logger)

    private fun entry(
        id: Long,
        uri: String? = "content://fake/$id",
    ) = HistoryEntry(id, "t$id", "https://y/$id", Format.BEST, 1_000L * id, location = Location("Movies/ytDownloader/t$id.mp4", uri))

    @Test
    fun t8_2_corruptFileGivesEmptyHistoryAndBackup() =
        runTest {
            store.files[HistoryService.NAME] = "[1,2"
            val svc = service().apply { load() }
            assertEquals(emptyList<HistoryEntry>(), svc.entries.value)
            assertEquals("[1,2", store.files["history.json.bak"])
            val line = logger.entries.single()
            assertEquals(LogLevel.Warn, line.level)
            assertEquals("store", line.fields["op"])
            assertEquals(CorruptCause.InvalidJson, line.fields["cause"])
        }

    @Test
    fun t8_2_readErrorKeepsFileAsBackupAndGivesEmptyHistory() =
        runTest {
            store.files[HistoryService.NAME] = "saved"
            val failing =
                object : TextStore by store {
                    override suspend fun read(name: String): IoResult<String> = IoResult.Err(IoError.Io, name)
                }
            val svc = HistoryService(failing, media, FixedClock(), logger).apply { load() }
            assertEquals(emptyList<HistoryEntry>(), svc.entries.value)
            assertEquals("saved", store.files["history.json.bak"])
            assertEquals(true, logger.entries.single().fields["backup"])
        }

    @Test
    fun addedEntriesSurviveRestartNewestFirst() =
        runTest {
            val svc = service().apply { load() }
            svc.add(entry(1))
            svc.add(entry(2))
            val restarted = service().apply { load() }
            assertEquals(listOf(2L, 1L), restarted.entries.value.map { it.id })
        }

    @Test
    fun t8_3_deleteAndClearTouchOnlyHistory() =
        runTest {
            media.alive["content://fake/1"] = true
            media.alive["content://fake/2"] = true
            val svc = service().apply { load() }
            svc.add(entry(1))
            svc.add(entry(2))
            assertEquals(IoResult.Ok(Unit), svc.delete(1))
            assertEquals(listOf(2L), svc.entries.value.map { it.id })
            assertEquals(IoResult.Ok(Unit), svc.clear())
            assertEquals(emptyList<HistoryEntry>(), svc.entries.value)
            assertEquals(emptyList<HistoryEntry>(), service().apply { load() }.entries.value)
            assertEquals(mapOf("content://fake/1" to true, "content://fake/2" to true), media.alive)
            assertEquals(emptyList<FakeMediaSaver.Saved>(), media.saved)
            assertEquals(setOf(HistoryService.NAME), store.writes.map { it.first }.toSet())
        }

    @Test
    fun writeFailureKeepsMemoryHistory() =
        runTest {
            val svc = service().apply { load() }
            store.writeFailure = IoError.Io
            assertEquals(IoResult.Err(IoError.Io, HistoryService.NAME), svc.add(entry(1)))
            assertEquals(listOf(1L), svc.entries.value.map { it.id })
            assertEquals(LogLevel.Warn, logger.entries.last().level)
        }

    @Test
    fun t8_4_missingFileIsJudgedByMediaSaver() =
        runTest {
            val svc = service()
            media.alive["content://fake/1"] = true
            media.alive["content://fake/2"] = false
            assertEquals(IoResult.Ok(false), svc.isMissing(entry(1)))
            assertEquals(IoResult.Ok(true), svc.isMissing(entry(2)))
            assertEquals(IoResult.Ok(false), svc.isMissing(entry(3, uri = null)))
            val failed = HistoryEntry(4, "t4", "https://y/4", Format.BEST, 4_000L, failure = FailureReason.LoginRequired)
            assertEquals(IoResult.Ok(false), svc.isMissing(failed))
        }
}
