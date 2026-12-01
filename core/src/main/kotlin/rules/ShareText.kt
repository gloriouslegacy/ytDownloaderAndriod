package io.github.gloriouslegacy.ytdownloader.rules

/** F4 공유 텍스트에서 URL 추출(순수 함수). */
object ShareText {
    const val MAX_BYTES = 64 * 1024

    /** Char.isWhitespace 와 같은 판정(JVM: isWhitespace || isSpaceChar). */
    private val WHITESPACE = Regex("[\\p{javaWhitespace}\\p{javaSpaceChar}]+")

    /** UTF-8 바이트 수가 1씩 늘어나는 코드 포인트 경계: 1 + (경계 이상인 개수) = 1~4바이트. */
    private val utf8Steps = intArrayOf(0x80, 0x800, 0x10000)

    /**
     * 앞 [MAX_BYTES] UTF-8 바이트만 보고, 잘린 지점에 걸친 토큰은 버린다.
     * 공백·줄바꿈으로 나눈 토큰 중 F3 줄 규칙([UrlIntake.isUrl])을 통과한 것을 순서대로 낸다(중복 유지).
     */
    fun extract(text: String): List<String> {
        val end = cutIndex(text)
        val head = text.substring(0, end)
        val kept = if (end < text.length && !text[end].isWhitespace()) head.dropLastWhile { !it.isWhitespace() } else head
        return kept.split(WHITESPACE).filter(UrlIntake::isUrl)
    }

    /** UTF-8 로 [MAX_BYTES] 바이트 안에 드는 앞부분의 끝 char 인덱스(코드 포인트 경계). */
    private fun cutIndex(text: String): Int {
        var bytes = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            bytes += 1 + utf8Steps.count { cp >= it }
            if (bytes > MAX_BYTES) return i
            i += Character.charCount(cp)
        }
        return text.length
    }
}
