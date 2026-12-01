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

    private fun args(o: ItemOptions) = YtDlpArgs.build(url, o, tools, "/w/1")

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
                Format.AUDIO to listOf("-f", "ba/b", "-x"),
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
            val template = "%(title).${FileNames.titleByteBudget(format)}B [${FileNames.quality(format)}].%(ext)s"
            assertEquals(format.name, template, a.valueOf("-o"))
        }
        assertFalse("--audio-format" in args(opts(Format.AUDIO)))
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
        val a = YtDlpArgs.build("-oops", opts(Format.BEST), tools, "/w/1")
        assertEquals(listOf("--", "-oops"), a.takeLast(2))
    }

    @Test
    fun maskForLogKeepsArgsWhileTargetListEmpty() {
        val a = args(opts(Format.MP3, subs = true))
        assertEquals(a, YtDlpArgs.maskForLog(a))
    }
}
