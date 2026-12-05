package io.github.gloriouslegacy.ytdownloader.rules

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 최신 릴리스 JSON 의 asset 1개(`name`·`browser_download_url`). */
data class ReleaseAsset(
    val name: String,
    val url: String,
)

/** F12 APK 직접 내려받기: 릴리스 assets 파싱과 기기 ABI 에 맞는 APK 고르기. 순수 함수. */
object UpdateAsset {
    /** 이 레포 릴리스 asset 다운로드 URL 앞부분. 이것으로 시작하지 않는 URL 은 고르지 않는다. */
    const val DOWNLOAD_PREFIX = "${ToolSources.APP_RELEASES_PAGE}/download/"

    /** 최신 릴리스 JSON 의 `assets`. JSON 아님·필드 없음은 빈 목록, name·browser_download_url 이 문자열이 아닌 asset 은 건너뛴다. */
    fun parse(json: String): List<ReleaseAsset> {
        val assets =
            try {
                (Json.parseToJsonElement(json) as? JsonObject)?.get("assets") as? JsonArray
            } catch (expected: SerializationException) {
                null
            } ?: return emptyList()
        return assets.mapNotNull { element ->
            val obj = element as? JsonObject
            val name = (obj?.get("name") as? JsonPrimitive)?.takeIf { it.isString }?.content
            val url = (obj?.get("browser_download_url") as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (name != null && url != null) ReleaseAsset(name, url) else null
        }
    }

    /**
     * abis 앞쪽 우선으로 이름이 정확히 `ytDownloader_<version>_<abi>.apk` 이고 URL 이 DOWNLOAD_PREFIX 로 시작하는 asset 의 URL.
     * version 은 태그에서 `v` 를 뺀 값. 없으면 null(릴리스 페이지를 연다).
     */
    fun pick(
        version: String,
        assets: List<ReleaseAsset>,
        abis: List<String>,
    ): String? =
        abis.firstNotNullOfOrNull { abi ->
            assets.firstOrNull { it.name == "ytDownloader_${version}_$abi.apk" && it.url.startsWith(DOWNLOAD_PREFIX) }?.url
        }
}
