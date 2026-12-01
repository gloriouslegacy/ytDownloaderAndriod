package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Format

/** F6 파일명 `제목 [화질].확장자`, 대체 문자, 255바이트(UTF-8) 규칙. 폴더 이름(업로더·재생목록)도 같은 규칙. */
object FileNames {
    const val MAX_BYTES = 255

    /** 작업 중 이름의 꼬리(`.f<포맷 id>.<확장자>.part-Frag<n>` 등) 몫으로 남겨 두는 바이트. */
    const val WORK_SUFFIX_BYTES = 40

    /** MediaStore 가 바꾸는 문자. 제어문자와 함께 `_` 로 미리 바꾼다. */
    private const val REPLACED = "/\\:*?\"<>|"

    /** UTF-8 바이트 수가 1씩 늘어나는 코드 포인트 경계: 1 + (경계 이상인 개수) = 1~4바이트. */
    private val utf8Steps = intArrayOf(0x80, 0x800, 0x10000)

    fun quality(format: Format): String =
        when (format) {
            Format.BEST -> "best"
            Format.P1080 -> "1080p"
            Format.P720 -> "720p"
            Format.P480 -> "480p"
            Format.MP3 -> "mp3"
            Format.AUDIO -> "audio"
            Format.FLAC -> "flac"
        }

    fun sanitize(text: String): String =
        buildString(text.length) {
            text.forEach { append(if (it in REPLACED || it.isISOControl()) '_' else it) }
        }

    /** 제목에 쓸 수 있는 바이트: 255 − 작업 꼬리 − ` [화질]`. yt-dlp 출력 템플릿도 이 값을 쓴다. */
    fun titleByteBudget(format: Format): Int = MAX_BYTES - WORK_SUFFIX_BYTES - " [${quality(format)}]".toByteArray(Charsets.UTF_8).size

    fun fileName(
        title: String,
        format: Format,
        ext: String,
    ): String = "${truncate(sanitize(title), titleByteBudget(format))} [${quality(format)}].$ext"

    /** 경로 조작이 되는 이름(빈 값·`.`·`..`)은 `_`. */
    fun folderName(name: String): String {
        val s = truncate(sanitize(name), MAX_BYTES)
        return if (s.isEmpty() || s == "." || s == "..") "_" else s
    }

    /** 코드 포인트를 쪼개지 않고 UTF-8 maxBytes 이하로 자른다. */
    private fun truncate(
        text: String,
        maxBytes: Int,
    ): String {
        var bytes = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            bytes += 1 + utf8Steps.count { cp >= it }
            if (bytes > maxBytes) break
            i += Character.charCount(cp)
        }
        return text.substring(0, i)
    }
}
