package io.github.gloriouslegacy.ytdownloader.rules

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** yt-dlp 업데이트 소스(F2·V2): GitHub 공식 릴리스의 zipimport `yt-dlp`. 순수 함수. */
object ToolSources {
    const val YTDLP_LATEST_RELEASE = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"

    /** 그 태그의 zipimport `yt-dlp`(앱에 든 Python 으로 실행, D14 와 같은 판). */
    fun ytDlpDownload(tag: String): String = "https://github.com/yt-dlp/yt-dlp/releases/download/$tag/yt-dlp"

    /** 최신 릴리스 JSON 의 `tag_name`. JSON 이 아니거나 필드가 없으면 null. */
    fun latestTag(json: String): String? =
        try {
            ((Json.parseToJsonElement(json) as? JsonObject)?.get("tag_name") as? JsonPrimitive)
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
        } catch (expected: SerializationException) {
            null
        }

    /** T1.4 APK 업데이트 뒤: F2 로 받은 yt-dlp 가 APK 것보다 새것일 때만 유지(D6, platform LibraryTools 가 판정에 쓴다). */
    fun keepUpdatedYtDlp(
        fromUpdate: Boolean,
        installed: String,
        apkVersion: String,
    ): Boolean = fromUpdate && Versions.isNewerYtDlp(installed, apkVersion)
}
