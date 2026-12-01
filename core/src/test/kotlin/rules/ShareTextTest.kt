package io.github.gloriouslegacy.ytdownloader.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.measureTimedValue

class ShareTextTest {
    /** T4.1 공유 텍스트 URL 추출(앞뒤 문구·여러 URL·URL 없음) */
    @Test
    fun extractsSingleSharedUrl() {
        assertEquals(listOf("https://youtu.be/abc?si=xyz"), ShareText.extract("https://youtu.be/abc?si=xyz"))
    }

    @Test
    fun extractsUrlsAmongTextInOrder() {
        val text = "이 영상 봐 https://youtu.be/b\n그리고\thttp://a.com/1 끝 https://youtu.be/b"
        assertEquals(listOf("https://youtu.be/b", "http://a.com/1", "https://youtu.be/b"), ShareText.extract(text))
    }

    @Test
    fun noUrlYieldsEmpty() {
        assertEquals(emptyList<String>(), ShareText.extract("좋은 노래"))
        assertEquals(emptyList<String>(), ShareText.extract(""))
        assertEquals(emptyList<String>(), ShareText.extract("링크:https://a.com ftp://b.com"))
    }

    @Test
    fun unicodeSpacesSplitTokensAndControlCharsRejectToken() {
        assertEquals(listOf("https://a.com/1", "https://a.com/2"), ShareText.extract("https://a.com/1 https://a.com/2"))
        assertEquals(emptyList<String>(), ShareText.extract("https://a.com/\u0000x"))
    }

    @Test
    fun appliesLineByteLimitToTokens() {
        val long = "https://a.com/" + "a".repeat(UrlIntake.MAX_LINE_BYTES)
        assertEquals(listOf("https://a.com/ok"), ShareText.extract("$long https://a.com/ok"))
    }

    /** T4.3 64KiB 상한: 잘린 지점에 걸친 토큰은 버린다 */
    @Test
    fun tokenCrossingCutIsDropped() {
        val first = "https://a.com/1 "
        val filler = "x ".repeat((ShareText.MAX_BYTES - first.length - 10) / 2)
        val pad = " ".repeat(ShareText.MAX_BYTES - first.length - filler.length - 10)
        // 앞 64KiB 의 끝 10바이트 + 뒤로 넘어가는 URL 토큰
        val text = first + filler + pad + "https://a.com/cut"
        assertEquals(listOf("https://a.com/1"), ShareText.extract(text))
    }

    @Test
    fun tokenEndingExactlyAtCutIsKept() {
        val url = "https://a.com/end"
        val text = " ".repeat(ShareText.MAX_BYTES - url.length) + url + " https://a.com/after"
        assertEquals(listOf(url), ShareText.extract(text))
    }

    @Test
    fun cutCountsUtf8BytesNotChars() {
        // 한글 1자 = 3바이트. 글자 수는 64Ki 아래지만 바이트로 넘어 뒤 URL 은 버려진다
        val text = "가".repeat(ShareText.MAX_BYTES / 3) + " https://a.com/after"
        assertEquals(emptyList<String>(), ShareText.extract(text))
        val within = "가".repeat(100) + " https://a.com/in"
        assertEquals(listOf("https://a.com/in"), ShareText.extract(within))
    }

    @Test
    fun cutInsideMultibyteCharDropsThatToken() {
        val url = "https://a.com/"
        // 마지막 4바이트 이모지가 64KiB 경계에 걸침
        val text = " ".repeat(ShareText.MAX_BYTES - url.length - 2) + url + "😀"
        assertEquals(emptyList<String>(), ShareText.extract(text))
    }

    /** 최악 조합: 64KiB 를 넘는 공유 텍스트가 1초 안 */
    @Test
    fun worstCaseShareTextWithinOneSecond() {
        val text = (0 until 20_000).joinToString(" ") { "https://a.com/$it" }
        val (urls, took) = measureTimedValue { ShareText.extract(text) }
        assertTrue(urls.isNotEmpty())
        assertTrue(urls.joinToString(" ").encodeToByteArray().size <= ShareText.MAX_BYTES)
        assertTrue("took=$took", took.inWholeMilliseconds < 1_000)
    }
}
