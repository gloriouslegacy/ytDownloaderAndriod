package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.Subs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.measureTimedValue

class UrlIntakeTest {
    private fun parse(
        text: String,
        format: Format = Format.BEST,
        active: Set<Pair<String, Format>> = emptySet(),
    ) = UrlIntake.parse(text, format, active)

    /** T3.1 여러 줄 파싱(공백·빈 줄·잘못된 줄) */
    @Test
    fun parsesLinesTrimmingAndSkippingBlank() {
        val r = parse("  https://youtu.be/abc  \n\n\t\nhello\r\nhttps://www.youtube.com/@chan\nftp://x.com/a\n")
        assertEquals(listOf("https://youtu.be/abc", "https://www.youtube.com/@chan"), r.urls)
        assertEquals(listOf("hello", "ftp://x.com/a"), r.remaining)
        assertEquals(mapOf(IntakeWarning.NotUrl to 2), r.warnings)
    }

    @Test
    fun emptyOrBlankInputYieldsNothing() {
        assertEquals(IntakeResult(emptyList(), emptyList(), emptyMap()), parse(""))
        assertEquals(IntakeResult(emptyList(), emptyList(), emptyMap()), parse(" \n\n \t "))
    }

    @Test
    fun schemeRule() {
        assertTrue(UrlIntake.isUrl("http://a.com"))
        assertTrue(UrlIntake.isUrl("HTTPS://a.com"))
        assertFalse(UrlIntake.isUrl("https://"))
        assertFalse(UrlIntake.isUrl("www.youtube.com/watch?v=1"))
        assertFalse(UrlIntake.isUrl("javascript:alert(1)"))
    }

    /** T3.3 중복 판정 */
    @Test
    fun duplicatesInInputAddedOnceAndRemoved() {
        val r = parse("https://a.com/1\n  https://a.com/1 \nhttps://a.com/2\nhttps://a.com/1")
        assertEquals(listOf("https://a.com/1", "https://a.com/2"), r.urls)
        assertEquals(emptyList<String>(), r.remaining)
        assertEquals(mapOf(IntakeWarning.Duplicate to 2), r.warnings)
    }

    @Test
    fun duplicateOfActiveItemOnlyWhenSameFormat() {
        val active = setOf("https://a.com/1" to Format.MP3)
        val sameFormat = parse("https://a.com/1\nhttps://a.com/2", Format.MP3, active)
        assertEquals(listOf("https://a.com/2"), sameFormat.urls)
        assertEquals(mapOf(IntakeWarning.Duplicate to 1), sameFormat.warnings)

        val otherFormat = parse("https://a.com/1", Format.FLAC, active)
        assertEquals(listOf("https://a.com/1"), otherFormat.urls)
        assertEquals(emptyMap<IntakeWarning, Int>(), otherFormat.warnings)
    }

    @Test
    fun duplicateIsExactStringMatch() {
        assertEquals(2, parse("https://a.com/x\nhttps://A.com/x").urls.size)
    }

    /** T3.4 음원 포맷이면 자막 옵션 꺼진 채 고정 */
    @Test
    fun audioFormatLocksSubsOff() {
        val base = ItemOptions(Format.MP3, Subs(on = true, lang = "en"), false, false, 5, false)
        for (f in Format.entries) {
            val locked = UrlIntake.lockSubs(base.copy(format = f))
            assertEquals(Subs(on = !f.isAudio, lang = "en"), locked.subs)
            assertEquals(f, locked.format)
        }
    }

    /** T3.5 상한: 10,000줄 */
    @Test
    fun overTenThousandLinesKeepsRest() {
        val text = (1..10_003).joinToString("\n\n") { "https://a.com/$it" }
        val r = parse(text)
        assertEquals(10_000, r.urls.size)
        assertEquals("https://a.com/10000", r.urls.last())
        assertEquals(listOf("https://a.com/10001", "https://a.com/10002", "https://a.com/10003"), r.remaining)
        assertEquals(mapOf(IntakeWarning.OverLimit to 3), r.warnings)
    }

    /** T3.5 상한: 8,192바이트(UTF-8 바이트 기준) */
    @Test
    fun lineByteLimit() {
        val prefix = "https://a.com/"
        assertTrue(UrlIntake.isUrl(prefix + "a".repeat(8_192 - prefix.length)))
        assertFalse(UrlIntake.isUrl(prefix + "a".repeat(8_193 - prefix.length)))
        // 한글 1자 = 3바이트: 글자 수는 상한 아래여도 바이트로 넘는다
        assertFalse(UrlIntake.isUrl(prefix + "가".repeat(3_000)))
        val r = parse(prefix + "a".repeat(8_193 - prefix.length))
        assertEquals(mapOf(IntakeWarning.NotUrl to 1), r.warnings)
    }

    /** T3.5 상한: 공백·NUL·제어문자 포함 줄은 URL 아님 */
    @Test
    fun whitespaceNulAndControlCharsAreNotUrl() {
        val bad =
            listOf(
                "https://a.com/x y",
                "https://a.com/x\u0000y",
                "https://a.com/\u0000",
                "https://a.com/x\u0007",
                "https://a.com/x\u001by",
                "https://a.com/x\u007fy",
                "https://a.com/x\u0085y",
                "https://a.com/x y",
                "https://a.com/x　y",
            )
        for (line in bad) assertFalse(line, UrlIntake.isUrl(line))
        val r = parse(bad.joinToString("\n"))
        assertEquals(emptyList<String>(), r.urls)
        assertEquals(bad.size, r.remaining.size)
        assertEquals(mapOf(IntakeWarning.NotUrl to bad.size), r.warnings)
    }

    /** T3.5 최악 조합: 10,000줄 × 8,192바이트가 1초 안 */
    @Test
    fun worstCaseInputWithinOneSecond() {
        val text =
            (0 until UrlIntake.MAX_LINES + 1).joinToString("\n") { i ->
                val head = "https://a.com/$i/"
                head + "a".repeat(UrlIntake.MAX_LINE_BYTES - head.length)
            }
        val (r, took) = measureTimedValue { parse(text) }
        assertEquals(UrlIntake.MAX_LINES, r.urls.size)
        assertEquals(mapOf(IntakeWarning.OverLimit to 1), r.warnings)
        assertTrue("took=$took", took.inWholeMilliseconds < 1_000)
    }
}
