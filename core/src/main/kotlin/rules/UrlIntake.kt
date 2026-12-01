package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions

/** F3 경고 코드. 문구는 :app 이 개수와 함께 res 로 번역한다. */
enum class IntakeWarning { NotUrl, Duplicate, OverLimit }

/** urls: 큐에 추가할 URL(입력 순서), remaining: 입력창에 남길 줄, warnings: 개수가 1 이상인 경고만. */
data class IntakeResult(
    val urls: List<String>,
    val remaining: List<String>,
    val warnings: Map<IntakeWarning, Int>,
)

/** F3 URL 입력 규칙(순수 함수). */
object UrlIntake {
    const val MAX_LINES = 10_000
    const val MAX_LINE_BYTES = 8_192

    /**
     * 줄마다 앞뒤 공백을 지우고 빈 줄은 무시한다. 빈 줄을 뺀 앞 [MAX_LINES] 줄만 판정하고 나머지는 남긴다.
     * URL 아닌 줄은 남기고, 중복(같은 포맷으로 [active] 에 있거나 입력 안에서 반복)은 하나만 추가하고 지운다.
     * [active] 는 대기/진행 중 항목의 (URL, 포맷) 집합.
     */
    fun parse(
        text: String,
        format: Format,
        active: Set<Pair<String, Format>>,
    ): IntakeResult {
        val urls = mutableListOf<String>()
        val remaining = mutableListOf<String>()
        val seen = HashSet<String>()
        var notUrl = 0
        var duplicate = 0
        var overLimit = 0
        for ((i, line) in text
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .withIndex()) {
            when {
                i >= MAX_LINES -> {
                    overLimit++
                    remaining += line
                }
                !isUrl(line) -> {
                    notUrl++
                    remaining += line
                }
                (line to format) in active || !seen.add(line) -> duplicate++
                else -> urls += line
            }
        }
        val warnings =
            buildMap {
                if (notUrl > 0) put(IntakeWarning.NotUrl, notUrl)
                if (duplicate > 0) put(IntakeWarning.Duplicate, duplicate)
                if (overLimit > 0) put(IntakeWarning.OverLimit, overLimit)
            }
        return IntakeResult(urls, remaining, warnings)
    }

    /** 앞뒤 공백을 지운 한 줄(또는 토큰)이 URL 인지: http/https, [MAX_LINE_BYTES] 바이트 이하, 공백·제어문자 없음. */
    fun isUrl(line: String): Boolean {
        val scheme =
            when {
                line.startsWith("https://", ignoreCase = true) -> "https://"
                line.startsWith("http://", ignoreCase = true) -> "http://"
                else -> return false
            }
        return line.length > scheme.length &&
            line.none { it.isWhitespace() || it.isISOControl() } &&
            line.encodeToByteArray().size <= MAX_LINE_BYTES
    }

    /** 음원 포맷이면 자막을 끈 채 고정한다(F3). 항목 스냅샷을 만들 때 쓴다. */
    fun lockSubs(options: ItemOptions): ItemOptions =
        if (options.format.isAudio) options.copy(subs = options.subs.copy(on = false)) else options
}
