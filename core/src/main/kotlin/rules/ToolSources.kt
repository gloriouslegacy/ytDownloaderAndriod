package io.github.gloriouslegacy.ytdownloader.rules

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** yt-dlp 업데이트 소스(F2·V2): GitHub 공식 릴리스의 zipimport `yt-dlp`. 순수 함수. */
object ToolSources {
    const val YTDLP_LATEST_RELEASE = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"

    private val YTDLP_TAG = Regex("""\d{4}\.\d{2}\.\d{2}(\.\d{1,9})?""")

    /** 릴리스 태그 형식(`YYYY.MM.DD[.N]`). 외부 응답의 태그는 이것을 통과해야 아래 URL 에 들어간다. */
    fun isYtDlpTag(tag: String): Boolean = YTDLP_TAG.matches(tag)

    /** 그 태그의 zipimport `yt-dlp`(앱에 든 Python 으로 실행, D14 와 같은 판). */
    fun ytDlpDownload(tag: String): String = "https://github.com/yt-dlp/yt-dlp/releases/download/$tag/yt-dlp"

    /** 같은 릴리스의 SHA-256 목록. */
    fun ytDlpSums(tag: String): String = "https://github.com/yt-dlp/yt-dlp/releases/download/$tag/SHA2-256SUMS"

    /** SUMS 파일 크기 상한(실제 목록은 2KiB 안팎). */
    const val SUMS_MAX_BYTES = 64 * 1024

    private val SUMS_LINE = Regex("""([0-9a-fA-F]{64}) [ *](.+)""")

    /**
     * `sha256sum` 형식 `<64hex>  <name>`(바이너리 표시 `*` 허용)에서 name 의 해시(소문자).
     * 상한 초과·형식이 어긋난 줄이 하나라도 있음·항목 없음·서로 다른 해시가 둘 이상이면 null.
     */
    fun sha256For(
        sums: String,
        name: String,
    ): String? {
        if (sums.length > SUMS_MAX_BYTES) return null
        val lines = sums.lines().map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        val parsed = lines.map { SUMS_LINE.matchEntire(it) ?: return null }
        return parsed
            .filter { it.groupValues[2] == name }
            .map { it.groupValues[1].lowercase() }
            .distinct()
            .singleOrNull()
    }

    /** 최신 릴리스 JSON 의 `tag_name`. JSON 이 아니거나 필드가 없으면 null. */
    fun latestTag(json: String): String? =
        try {
            ((Json.parseToJsonElement(json) as? JsonObject)?.get("tag_name") as? JsonPrimitive)
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
        } catch (expected: SerializationException) {
            null
        }

    /** F12 이 앱의 최신 정식 릴리스(GitHub API 는 draft·프리릴리스를 latest 로 주지 않는다). */
    const val APP_LATEST_RELEASE = "https://api.github.com/repos/gloriouslegacy/ytDownloaderAndriod/releases/latest"

    /** 이 앱 릴리스 목록 페이지. 응답의 html_url 이 이 레포 릴리스 태그 페이지가 아니면 이것을 연다. */
    const val APP_RELEASES_PAGE = "https://github.com/gloriouslegacy/ytDownloaderAndriod/releases"

    private val APP_RELEASE_TAG_PAGE = Regex(Regex.escape(APP_RELEASES_PAGE) + """/tag/[A-Za-z0-9][A-Za-z0-9._+-]*""")

    /** 최신 릴리스 JSON 의 `html_url` 이 APP_RELEASES_PAGE 또는 그 `/tag/<태그>` 면 그 값, 아니면(외부 URL·없음·JSON 아님) APP_RELEASES_PAGE. */
    fun appReleasePage(json: String): String {
        val url =
            try {
                ((Json.parseToJsonElement(json) as? JsonObject)?.get("html_url") as? JsonPrimitive)?.contentOrNull
            } catch (expected: SerializationException) {
                null
            }
        return url?.takeIf { it == APP_RELEASES_PAGE || APP_RELEASE_TAG_PAGE.matches(it) } ?: APP_RELEASES_PAGE
    }

    /** T1.4 APK 업데이트 뒤: F2 로 받은 yt-dlp 가 APK 것보다 새것일 때만 유지(D6, platform LibraryTools 가 판정에 쓴다). */
    fun keepUpdatedYtDlp(
        fromUpdate: Boolean,
        installed: String,
        apkVersion: String,
    ): Boolean = fromUpdate && Versions.isNewerYtDlp(installed, apkVersion)
}
