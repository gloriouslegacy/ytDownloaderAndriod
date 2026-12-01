package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpArgsTest {
    private val tools = ToolPaths(ffmpeg = "/t/ffmpeg", quickJs = "/t/qjs")
    private val url = "https://youtu.be/abc"

    private fun opts(
        format: Format,
        subs: Boolean = false,
        thumbnail: Boolean = false,
        maxN: Int = 5,
        singleOnly: Boolean = false,
    ) = ItemOptions(format, Subs(subs, "ko"), thumbnail, structured = false, maxN = maxN, singleOnly = singleOnly)

    private fun args(o: ItemOptions) = YtDlpArgs.build(RunMode.Probe(url), o, tools, "/w/1")

    private fun List<String>.valueOf(flag: String): String = this[indexOf(flag) + 1]

    // T6.1
    @Test
    fun formatTableForAllSevenFormats() {
        val heightSel = { h: Int -> "bv*[height<=$h][vcodec^=avc1]+ba[acodec^=mp4a]/bv*[height<=$h]+ba/b[height<=$h]" }
        val expected =
            mapOf(
                Format.BEST to listOf("-f", "bv*+ba/b", "--merge-output-format", "mp4"),
                Format.P1080 to listOf("-f", heightSel(1080), "--merge-output-format", "mp4"),
                Format.P720 to listOf("-f", heightSel(720), "--merge-output-format", "mp4"),
                Format.P480 to listOf("-f", heightSel(480), "--merge-output-format", "mp4"),
                Format.MP3 to
                    listOf(
                        "-f",
                        "ba/b",
                        "-x",
                        "--audio-format",
                        "mp3",
                        "--audio-quality",
                        "0",
                        "--embed-thumbnail",
                        "--embed-metadata",
                    ),
                // F6 [변경 2026-12-01]: webm 결과만 재인코딩 없이 mka 로
                Format.AUDIO to listOf("-f", "ba/b", "-x", "--remux-video", "webm>mka"),
                Format.FLAC to listOf("-f", "ba/b", "-x", "--audio-format", "flac"),
            )
        assertEquals(Format.entries.toSet(), expected.keys)
        for ((format, slice) in expected) {
            val a = args(opts(format))
            val start = a.indexOf("-f")
            assertEquals(format.name, slice, a.subList(start, start + slice.size))
            assertEquals(format.name, 1, a.count { it == "-f" })
            assertTrue(format.name, "--ignore-config" in a && "--newline" in a)
            assertEquals(format.name, listOf("--", url), a.takeLast(2))
            // 작업 이름은 영상 ID 기준(ADR 0003 D3) — 최종 이름·255바이트는 FileNames(T6.2)가 맡는다.
            assertEquals(format.name, "%(id).100B.%(ext)s", a.valueOf("-o"))
        }
        assertFalse("--audio-format" in args(opts(Format.AUDIO)))
        Format.entries.filter { it != Format.AUDIO }.forEach { assertFalse(it.name, "--remux-video" in args(opts(it))) }
        assertFalse("--embed-metadata" in args(opts(Format.FLAC)))
    }

    @Test
    fun thumbnailEmbedsCoverOnlyWhenOnExceptMp3Always() {
        for (f in Format.entries) {
            val on = args(opts(f, thumbnail = true))
            val off = args(opts(f, thumbnail = false))
            assertEquals(f.name, 1, on.count { it == "--embed-thumbnail" })
            assertEquals(f.name, if (f == Format.MP3) 1 else 0, off.count { it == "--embed-thumbnail" })
            assertFalse(f.name, "--write-thumbnail" in on)
        }
    }

    // T6.3
    @Test
    fun subtitlesEmbeddedForVideoOnlyWithAutoFallback() {
        val subFlags = listOf("--write-subs", "--write-auto-subs", "--sub-langs", "--embed-subs")
        for (f in Format.entries) {
            val on = args(opts(f, subs = true))
            val off = args(opts(f, subs = false))
            if (f.isAudio) {
                assertTrue(f.name, subFlags.none { it in on })
            } else {
                assertTrue(f.name, subFlags.all { it in on })
                assertEquals("ko", on.valueOf("--sub-langs"))
            }
            assertTrue(f.name, subFlags.none { it in off })
        }
    }

    // T6.5
    @Test
    fun maxNAndSingleOnly() {
        val a = args(opts(Format.BEST, maxN = 7, singleOnly = true))
        assertEquals("7", a.valueOf("--playlist-end"))
        assertTrue("--no-playlist" in a)
        assertFalse("--no-playlist" in args(opts(Format.BEST, singleOnly = false)))
    }

    // T6.5 · ADR 0003 D2: 1차는 평면 목록, 2차는 없는 항목 URL 만 재생목록 없이 오류 무시하고
    @Test
    fun probeIsFlatAndEntriesTakesAllUrlsWithoutPlaylist() {
        val probe = args(opts(Format.BEST, maxN = 7))
        assertTrue("--flat-playlist" in probe)
        assertFalse("-i" in probe)

        val urls = listOf("https://youtu.be/a1", "-b2", "https://youtu.be/c3")
        val entries = YtDlpArgs.build(RunMode.Entries(urls), opts(Format.MP3, maxN = 7, singleOnly = true), tools, "/w/1")
        assertEquals(listOf("--") + urls, entries.takeLast(urls.size + 1))
        assertEquals(1, entries.count { it == "--" })
        assertEquals(1, entries.count { it == "--no-playlist" })
        assertTrue("-i" in entries)
        assertFalse("--flat-playlist" in entries)
        assertFalse("--playlist-end" in entries)
        // 포맷 인자·공통 인자·작업 이름은 두 실행이 같다
        val common = listOf("--ignore-config", "--js-runtimes", "--ffmpeg-location", "-f", "--audio-format", "-o")
        val probeMp3 = args(opts(Format.MP3))
        for (flag in common) assertEquals(flag, probeMp3.valueOf(flag), entries.valueOf(flag))
    }

    // ADR 0003 D3: 두 실행 모두 마커 인자를 URL 구분자 앞에 넣는다
    @Test
    fun bothModesCarryMarkersBeforeUrls() {
        val modes = listOf(RunMode.Probe(url), RunMode.Entries(listOf(url)))
        for (mode in modes) {
            val a = YtDlpArgs.build(mode, opts(Format.BEST), tools, "/w/1")
            val markers = RunMarkers.printArgs()
            val start = a.indexOf("--no-quiet")
            assertEquals(mode.toString(), markers, a.subList(start, start + markers.size))
            assertTrue(mode.toString(), start + markers.size < a.indexOf("--"))
        }
    }

    // T6.6
    @Test
    fun quickJsFfmpegAndWorkPaths() {
        val a = args(opts(Format.P720))
        assertEquals("quickjs:/t/qjs", a.valueOf("--js-runtimes"))
        assertEquals("/t/ffmpeg", a.valueOf("--ffmpeg-location"))
        val paths = a.indices.filter { a[it] == "-P" }.map { a[it + 1] }
        assertEquals(listOf("home:/w/1", "temp:/w/1/tmp"), paths)
    }

    @Test
    fun urlStartingWithDashStaysAfterDoubleDash() {
        val a = YtDlpArgs.build(RunMode.Probe("-oops"), opts(Format.BEST), tools, "/w/1")
        assertEquals(listOf("--", "-oops"), a.takeLast(2))
    }

    @Test
    fun maskForLogKeepsArgsWhileTargetListEmpty() {
        val a = args(opts(Format.MP3, subs = true))
        assertEquals(a, YtDlpArgs.maskForLog(a))
    }
}
