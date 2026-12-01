package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FailureMapperTest {
    private fun map(vararg lines: String) = FailureMapper.map(lines.toList())

    @Test
    fun t5_5_eachRuleMaps() {
        assertEquals(
            FailureReason.Unavailable("[youtube] abc: Video unavailable"),
            map("[youtube] abc: Downloading webpage", "ERROR: [youtube] abc: Video unavailable"),
        )
        assertEquals(FailureReason.Unavailable("Private video"), map("ERROR: Private video"))
        assertEquals(FailureReason.LoginRequired, map("ERROR: [youtube] x: Sign in to confirm your age"))
        assertEquals(FailureReason.LoginRequired, map("ERROR: This video is Age-Restricted"))
        assertEquals(FailureReason.NoSpace, map("ERROR: unable to write data: [Errno 28] No space left on device"))
        assertEquals(FailureReason.Postprocess, map("ERROR: Postprocessing: Conversion failed!"))
        assertEquals(FailureReason.Postprocess, map("ERROR: ffmpeg exited with code 1"))
        assertEquals(FailureReason.Raw("Unsupported URL: https://e.com"), map("ERROR: Unsupported URL: https://e.com"))
    }

    @Test
    fun t5_5_matchingIgnoresCase() {
        assertEquals(FailureReason.Unavailable("video UNAVAILABLE"), map("ERROR: video UNAVAILABLE"))
        assertEquals(FailureReason.NoSpace, map("ERROR: NO SPACE LEFT"))
    }

    @Test
    fun t5_5_higherRuleWinsWhenSeveralMatch() {
        assertEquals(FailureReason.Unavailable("Private video, sign in to confirm"), map("ERROR: Private video, sign in to confirm"))
        assertEquals(FailureReason.LoginRequired, map("ERROR: Sign in to confirm; No space left"))
        assertEquals(FailureReason.NoSpace, map("ERROR: Postprocessing: No space left on device"))
    }

    @Test
    fun t5_5_lastErrorLineDecides() {
        assertEquals(FailureReason.NoSpace, map("ERROR: Video unavailable", "[download] 10%", "ERROR: No space left"))
        assertEquals(FailureReason.Postprocess, map("ERROR: Unsupported URL", "Postprocessing: Conversion failed!"))
    }

    @Test
    fun t5_5_noErrorLineIsNull() {
        assertNull(map("[download] 100%", "WARNING: something"))
    }

    @Test
    fun t5_5_reasonIsNeverBlank() {
        assertEquals(FailureReason.Raw("HTTP Error 403"), FailureMapper.reason(listOf("ERROR: HTTP Error 403", "ERROR: "), 1))
        assertEquals(FailureReason.Raw("WARNING: x"), FailureMapper.reason(listOf(" WARNING: x ", "ERROR:", "  "), 1))
        assertEquals(FailureReason.Raw("exit 2"), FailureMapper.reason(listOf("ERROR: ", ""), 2))
    }

    @Test
    fun errorTextInsideLineIsNotErrorLine() {
        assertNull(map("[download] Destination: ERROR: x.mp4"))
        assertEquals(FailureReason.NoSpace, map("  ERROR: No space left"))
    }

    @Test
    fun playlistPartialCountsOnlyLineHeadErrors() {
        val lines = listOf("[download] Destination: ERROR: a.mp4", "ERROR: [youtube] b: Private video")
        assertEquals(FailureReason.Partial(failed = 1, total = 5), FailureMapper.map(lines, playlistTotal = 5))
    }

    @Test
    fun playlistWithFailedEntriesIsPartial() {
        val lines =
            listOf("ERROR: [youtube] a: Video unavailable", "[download] Downloading item 2 of 5", "ERROR: [youtube] c: Private video")
        assertEquals(FailureReason.Partial(failed = 2, total = 5), FailureMapper.map(lines, playlistTotal = 5))
        assertNull(FailureMapper.map(listOf("[download] Downloading item 1 of 5"), playlistTotal = 5))
    }
}
