package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.FailureReason

/** F5 실패 사유 매핑. 문구가 아니라 FailureReason 코드를 낸다. */
object FailureMapper {
    private const val ERROR = "ERROR:"
    private const val POSTPROCESSING = "Postprocessing:"

    private val unavailable = listOf("Private video", "Video unavailable")
    private val login = listOf("Sign in to confirm", "age-restricted")
    private val noSpace = listOf("No space left")
    private val postprocess = listOf("Postprocessing", "ffmpeg")

    /**
     * 실행 로그 줄 → 사유. 줄 머리(앞 공백 무시)가 `ERROR:` 인 마지막 줄(후처리 실패의 `Postprocessing:` 줄 포함)을
     * ①~⑤ 순서로 위부터 대소문자 무시 부분 일치. 원문이 빈 오류 줄(`ERROR: `)은 건너뛴다. playlistTotal(재생목록·채널 전체 개수)이
     * 있으면 오류 줄 수를 실패 개수로 Partial. 쓸 오류 줄이 없으면 null(대체 사유는 [reason]).
     */
    fun map(
        lines: List<String>,
        playlistTotal: Int? = null,
    ): FailureReason? {
        val errors = lines.filter(::isError)
        if (errors.isEmpty()) return null
        if (playlistTotal != null) return FailureReason.Partial(minOf(errors.size, playlistTotal), playlistTotal)
        return errors.lastOrNull { text(it).isNotEmpty() }?.let(::classify)
    }

    /** 비정상 종료 사유. 빈 원문이 나오지 않는다: [map] → 마지막 비어 있지 않은 줄(빈 오류 줄 제외) → `exit <코드>`. */
    fun reason(
        lines: List<String>,
        exitCode: Int,
    ): FailureReason =
        map(lines)
            ?: lines.lastOrNull { it.isNotBlank() && !isError(it) }?.let { FailureReason.Raw(it.trim()) }
            ?: FailureReason.Raw("exit $exitCode")

    private fun isError(line: String) = line.trimStart().let { it.startsWith(ERROR) || it.startsWith(POSTPROCESSING) }

    private fun text(line: String) = line.substringAfter(ERROR).trim()

    private fun classify(line: String): FailureReason {
        val raw = text(line)

        fun has(keys: List<String>) = keys.any { line.contains(it, ignoreCase = true) }
        return when {
            has(unavailable) -> FailureReason.Unavailable(raw)
            has(login) -> FailureReason.LoginRequired
            has(noSpace) -> FailureReason.NoSpace
            has(postprocess) -> FailureReason.Postprocess
            else -> FailureReason.Raw(raw)
        }
    }
}
