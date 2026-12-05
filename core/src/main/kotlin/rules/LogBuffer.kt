package io.github.gloriouslegacy.ytdownloader.rules

/**
 * F7 로그 영역의 원문 줄. 최근 [MAX_LINES] 줄만 남기고 넘치면 앞에서 지운다.
 * 한 줄이 [MAX_LINE_CHARS] 자를 넘으면 앞부분만 남기고 끝에 `…`. 돌려준 리스트가 그대로 스냅샷이다.
 */
object LogBuffer {
    const val MAX_LINES = 5_000
    const val MAX_LINE_CHARS = 2_000

    fun append(
        lines: List<String>,
        line: String,
    ): List<String> {
        val cut = if (line.length > MAX_LINE_CHARS) line.take(MAX_LINE_CHARS) + "…" else line
        return if (lines.size < MAX_LINES) lines + cut else lines.drop(lines.size - MAX_LINES + 1) + cut
    }

    /** 항목 시작(재시도 포함) 머리줄. [name] 은 그 시점 제목, 모르면 URL. 번역할 말 없이 기호만 붙인다. */
    fun header(name: String): String = "── $name ──"
}
