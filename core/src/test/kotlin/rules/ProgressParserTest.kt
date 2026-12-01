package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Progress
import io.github.gloriouslegacy.ytdownloader.model.Stage
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressParserTest {
    private fun download(line: String) = ProgressParser.parseLine(line) as LineInfo.Download

    // T7.1 진행 줄 파싱(%, 단위, ETA, n/m)
    @Test
    fun specExampleLine() {
        val p = download("[download]  42.0% of 50.00MiB at 3.10MiB/s ETA 00:37").progress
        assertEquals(42.0, p.percent!!, 0.0)
        assertEquals("3.1MB/s", ProgressParser.formatSpeed(p.speedBps!!))
        assertEquals(37L, p.etaSec)
        assertEquals("0:37", ProgressParser.formatEta(p.etaSec!!))
    }

    @Test
    fun unitsAndLongEta() {
        val p = download("[download]   5.5% of ~1.20GiB at  812.40KiB/s ETA 01:02:03 (frag 3/40)").progress
        assertEquals(5.5, p.percent!!, 0.0)
        assertEquals((812.40 * 1024).toLong(), p.speedBps)
        assertEquals("812.4KB/s", ProgressParser.formatSpeed(p.speedBps!!))
        assertEquals(3723L, p.etaSec)
        assertEquals("1:02:03", ProgressParser.formatEta(p.etaSec!!))
        assertEquals("1.5GB/s", ProgressParser.formatSpeed((1.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals("512B/s", ProgressParser.formatSpeed(512))
        assertEquals("10:05", ProgressParser.formatEta(605))
    }

    @Test
    fun unknownSpeedAndEtaAreOmitted() {
        val p = download("[download]  42.0% of 50.00MiB at Unknown B/s ETA Unknown").progress
        assertEquals(Progress(42.0, null, null), p)
    }

    @Test
    fun finishedLineHasNoEta() {
        val p = download("[download] 100% of 50.00MiB in 00:00:12 at 4.00MiB/s").progress
        assertEquals(Progress(100.0, 4L * 1024 * 1024, null), p)
    }

    @Test
    fun playlistCount() {
        assertEquals(LineInfo.Playlist(2, 5), ProgressParser.parseLine("[download] Downloading item 2 of 5"))
        assertEquals(LineInfo.Playlist(3, 10), ProgressParser.parseLine("[download] Downloading video 3 of 10"))
    }

    // T7.2 이상한 줄 무시
    @Test
    fun oddLinesAreUnrelated() {
        val odd =
            listOf(
                "[youtube] abc: Downloading webpage",
                "[download] Destination: a.webm",
                "",
                "\u0000\u001b[0m\u0007[download]  42.0% of 50.00MiB",
                "[download]  142.0% of 50.00MiB at 3.10MiB/s ETA 00:37",
                "[download] " + "9".repeat(1_000_000) + "% of 1MiB",
                "[download] Downloading item 7 of 5",
                "[download] Downloading item 99999999999 of 99999999999",
                "x".repeat(1_000_000),
            )
        odd.forEach { assertEquals(it.take(40), LineInfo.Unrelated, ProgressParser.parseLine(it)) }
    }

    @Test
    fun hugeNumbersAndLongTailsDoNotThrow() {
        val p = download("[download]  1.0% of 1MiB at 99999999999999MiB/s ETA 99999999:00").progress
        assertEquals(Progress(1.0, null, null), p)
        val tail = download("[download] 1% " + "at ".repeat(300_000)).progress
        assertEquals(Progress(1.0, null, null), tail)
    }

    // T7.5 단계 전환(다운로드→변환→저장)
    @Test
    fun stageTransitions() {
        var s = ItemState.Running(progress = null, stage = Stage.Downloading, n = null, m = null)
        s = ProgressParser.apply(s, "[youtube] abc: Downloading webpage")
        assertEquals(ItemState.Running(null, Stage.Downloading, null, null), s)
        s = ProgressParser.apply(s, "[download]  42.0% of 50.00MiB at 3.10MiB/s ETA 00:37")
        assertEquals(Stage.Downloading, s.stage)
        assertEquals(42.0, s.progress!!.percent!!, 0.0)
        listOf(
            "[Merger] Merging formats into \"a.mp4\"",
            "[ExtractAudio] Destination: a.mp3",
            "[EmbedThumbnail] ffmpeg: Adding thumbnail to \"a.mp3\"",
            "[Metadata] Adding metadata to \"a.mp4\"",
            "[FixupM3u8] Fixing MPEG-TS in MP4 container of \"a.mp4\"",
        ).forEach {
            val before = s.copy(stage = Stage.Downloading)
            assertEquals(it, Stage.Converting, ProgressParser.apply(before, it).stage)
        }
        s = ProgressParser.apply(s, "[Merger] Merging formats into \"a.mp4\"")
        assertEquals(Stage.Converting, s.stage)
        assertEquals(42.0, s.progress!!.percent!!, 0.0)
        s = ProgressParser.afterExit(s)
        assertEquals(Stage.Saving, s.stage)
    }

    @Test
    fun nextPlaylistItemRestartsDownload() {
        val converting = ItemState.Running(Progress(100.0, null, null), Stage.Converting, 1, 5)
        val s = ProgressParser.apply(converting, "[download] Downloading item 2 of 5")
        assertEquals(ItemState.Running(null, Stage.Downloading, 2, 5), s)
    }
}
