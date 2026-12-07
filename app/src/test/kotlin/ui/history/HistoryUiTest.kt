package io.github.gloriouslegacy.ytdownloader.ui.history

import io.github.gloriouslegacy.ytdownloader.engine.EnqueueOutcome
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNull

// F8: 기록 행 종류·행 메뉴·정렬·로컬 시각
class HistoryUiTest {
    private val utc = ZoneId.of("UTC")
    private val single = Location("Movies/ytDownloader/Lo-fi Mix [1080p].mp4", "content://media/external/video/media/7")
    private val playlist = Location("Music/ytDownloader/Lofi Girl/Mix/", null)

    private fun entry(
        id: Long,
        finishedAt: Long = id,
        location: Location? = single,
        failure: FailureReason? = null,
    ) = HistoryEntry(id, "t$id", "https://youtu.be/$id", Format.P1080, finishedAt, failure, location)

    private val success = entry(1)
    private val list = entry(2, location = playlist)
    private val failed = entry(3, location = null, failure = FailureReason.Unavailable("Video unavailable"))
    private val gone = entry(4)

    private fun rows(
        entries: List<HistoryEntry>,
        missing: Set<Long> = emptySet(),
        zone: ZoneId = utc,
    ) = HistoryUiState.from(entries, missing, zone).rows

    @Test
    fun fourRowKinds() {
        val byId = rows(listOf(success, list, failed, gone), missing = setOf(4)).associateBy { it.id }
        assertEquals(HistoryRowKind.Success, byId.getValue(1).kind)
        assertEquals(HistoryRowKind.Playlist, byId.getValue(2).kind)
        assertEquals(HistoryRowKind.Failed, byId.getValue(3).kind)
        assertEquals(HistoryRowKind.Missing, byId.getValue(4).kind)
        assertEquals(playlist.path, byId.getValue(2).location)
        assertNull(byId.getValue(3).location)
        assertEquals(FailureReason.Unavailable("Video unavailable"), byId.getValue(3).failure)
    }

    @Test
    fun failedRowMenuHasNoShare() {
        val byId = rows(listOf(success, failed)).associateBy { it.id }
        assertEquals(listOf(HistoryMenuItem.Requeue, HistoryMenuItem.Delete), byId.getValue(3).menu)
        assertEquals(listOf(HistoryMenuItem.Share, HistoryMenuItem.Requeue, HistoryMenuItem.Delete), byId.getValue(1).menu)
    }

    @Test
    fun requeueWarningFromOutcome() {
        assertNull(requeueWarning(EnqueueOutcome(1, emptyList(), rejected = false)))
        assertEquals(IntakeWarning.Duplicate, requeueWarning(EnqueueOutcome(0, emptyList(), rejected = false)))
        assertEquals(IntakeWarning.NotUrl, requeueWarning(EnqueueOutcome(0, listOf("hello"), rejected = false)))
        assertNull(requeueWarning(EnqueueOutcome(0, listOf("https://youtu.be/1"), rejected = true)))
    }

    @Test
    fun newestFirst() {
        val entries = listOf(entry(1, finishedAt = 200), entry(2, finishedAt = 900), entry(3, finishedAt = 500))
        assertEquals(listOf(2L, 3L, 1L), rows(entries).map { it.id })
    }

    @Test
    fun finishedAtShownInLocalTime() {
        val at = Instant.parse("2026-12-01T05:20:00Z").toEpochMilli()
        assertEquals("2026-12-01 14:20", rows(listOf(entry(1, finishedAt = at)), zone = ZoneId.of("Asia/Seoul")).single().time)
        assertEquals("2026-12-01 05:20", rows(listOf(entry(1, finishedAt = at))).single().time)
    }
}
