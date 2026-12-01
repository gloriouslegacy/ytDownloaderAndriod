package io.github.gloriouslegacy.ytdownloader.rules

/** F7 로그 영역의 원문 줄. 최근 [MAX_LINES] 줄만 남기고 넘치면 앞에서 지운다. 돌려준 리스트가 그대로 스냅샷이다. */
object LogBuffer {
    const val MAX_LINES = 5_000

    fun append(lines: List<String>, line: String): List<String> = (lines + line).takeLast(MAX_LINES)
}
