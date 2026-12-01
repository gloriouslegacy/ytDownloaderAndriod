package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesPlacementTest {
    private fun bytes(s: String) = s.toByteArray(Charsets.UTF_8).size

    // T6.2
    @Test
    fun qualityLabels() {
        val expected = listOf("best", "1080p", "720p", "480p", "mp3", "audio", "flac")
        assertEquals(expected, Format.entries.map { FileNames.quality(it) })
    }

    @Test
    fun fileNameExample() {
        assertEquals("Lo-fi Mix [1080p].mp4", FileNames.fileName("Lo-fi Mix", Format.P1080, "mp4"))
        assertEquals("곡 [mp3].mp3", FileNames.fileName("곡", Format.MP3, "mp3"))
    }

    @Test
    fun replacedCharsAndControlCharsBecomeUnderscore() {
        assertEquals("a_b_c_d_e_f_g_h_i_j", FileNames.sanitize("a/b\\c:d*e?f\"g<h>i|j"))
        assertEquals("x_y_z_", FileNames.sanitize("x\u0001y\nz\u007f"))
        assertEquals("AC_DC [best].mp4", FileNames.fileName("AC/DC", Format.BEST, "mp4"))
    }

    @Test
    fun workingNameStaysWithin255Bytes() {
        val title = "가".repeat(200) // 600 bytes
        for (f in Format.entries) {
            val name = FileNames.fileName(title, f, "webm")
            val stem = name.removeSuffix(".webm")
            val working = "$stem.f251-drc.webm.part-Frag12345"
            assertTrue("${f.name} ${bytes(working)}", bytes(working) <= FileNames.MAX_BYTES)
            assertTrue(stem.endsWith(" [${FileNames.quality(f)}]"))
            assertTrue(stem.removeSuffix(" [${FileNames.quality(f)}]").all { it == '가' })
        }
    }

    @Test
    fun truncationDoesNotSplitSurrogatePairs() {
        val name = FileNames.fileName("🎵".repeat(100), Format.BEST, "mp4") // 4 bytes each
        val title = name.removeSuffix(" [best].mp4")
        assertTrue(bytes(title) <= FileNames.titleByteBudget(Format.BEST))
        assertEquals(0, title.length % 2)
        assertFalse(title.last().isHighSurrogate())
    }

    @Test
    fun folderNameSameRules() {
        assertEquals("a_b", FileNames.folderName("a/b"))
        assertEquals("나".repeat(85), FileNames.folderName("나".repeat(100))) // 255바이트
        assertEquals("_", FileNames.folderName(".."))
        assertEquals("_", FileNames.folderName("."))
        assertEquals("_", FileNames.folderName(""))
    }

    // T6.4
    @Test
    fun publicFolderByFormat() {
        for (f in Format.entries) {
            val expected = if (f.isAudio) "Music/ytDownloader/" else "Movies/ytDownloader/"
            assertEquals(f.name, expected, Placement.relativePath(f, structured = false, uploader = "U", playlist = "P"))
        }
    }

    @Test
    fun structuredPathUploaderThenPlaylist() {
        val path = Placement.relativePath(Format.P720, true, "Up/Loader", "My:List")
        assertEquals("Movies/ytDownloader/Up_Loader/My_List/", path)
        assertEquals("Music/ytDownloader/Uploader/", Placement.relativePath(Format.FLAC, true, "Uploader", null))
    }

    @Test
    fun mimeByExtension() {
        assertEquals("video/mp4", Placement.mime(Format.BEST, "mp4"))
        assertEquals("audio/mpeg", Placement.mime(Format.MP3, "mp3"))
        assertEquals("audio/flac", Placement.mime(Format.FLAC, "flac"))
        assertEquals("audio/mp4", Placement.mime(Format.AUDIO, "m4a"))
        assertEquals("audio/ogg", Placement.mime(Format.AUDIO, "opus"))
        assertEquals("audio/webm", Placement.mime(Format.AUDIO, "webm"))
        assertEquals("video/webm", Placement.mime(Format.P480, "webm"))
    }
}
