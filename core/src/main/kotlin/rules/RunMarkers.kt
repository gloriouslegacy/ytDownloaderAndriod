package io.github.gloriouslegacy.ytdownloader.rules

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** yt-dlp 가 우리 `--print` 템플릿으로 내는 마커 줄 1개(ADR 0003 D3). 필드가 없거나 null 이면 null — 쓰는 쪽이 판단한다. */
sealed interface RunMarker {
    /** `video` 시점: 평면 재생목록 항목(`_type=url`) 또는 형식 선택 뒤 단일 영상(`_type` 없음 — P0 실측). */
    @Serializable
    data class Entry(
        @SerialName("_type") val type: String? = null,
        val id: String? = null,
        val url: String? = null,
        val title: String? = null,
        val ext: String? = null,
        val acodec: String? = null,
        val uploader: String? = null,
        val channel: String? = null,
        @SerialName("playlist_title") val playlistTitle: String? = null,
        @SerialName("playlist_uploader") val playlistUploader: String? = null,
        @SerialName("playlist_channel") val playlistChannel: String? = null,
        @SerialName("playlist_index") val playlistIndex: Int? = null,
        @SerialName("n_entries") val nEntries: Int? = null,
    ) : RunMarker

    /** `after_move` 시점: 후처리·이동이 끝난 완성 파일. */
    @Serializable
    data class File(
        val id: String? = null,
        val title: String? = null,
        val ext: String? = null,
        val filepath: String? = null,
        val uploader: String? = null,
        val channel: String? = null,
    ) : RunMarker
}

/**
 * 마커 템플릿과 파서(D3). 형식은 #P0 스모크 실측 전이라 아래 상수만 바꾸면 템플릿·파서가 함께 바뀐다.
 * 필드 목록은 [RunMarker.Entry]·[RunMarker.File] 의 직렬화 이름과 같아야 한다.
 */
object RunMarkers {
    const val PREFIX = "YTD1"
    const val ENTRY_HEAD = "$PREFIX ENTRY "
    const val FILE_HEAD = "$PREFIX FILE "
    private const val ENTRY_WHEN = "video"
    private const val FILE_WHEN = "after_move"
    private const val ENTRY_FIELDS =
        "_type,id,url,title,ext,acodec,uploader,channel,playlist_title,playlist_uploader,playlist_channel,playlist_index,n_entries"
    private const val FILE_FIELDS = "id,title,ext,filepath,uploader,channel"

    /** 이보다 긴 줄은 마커로 보지 않는다(외부 프로세스 출력 상한). 필드는 제목·경로뿐이라 실제 마커는 수 KB. */
    const val MAX_LINE_CHARS = 256 * 1024

    private val json = Json { ignoreUnknownKeys = true }

    /** `--print` 는 `--quiet` 를 함축하므로 `--no-quiet` 로 진행·후처리 줄(F7)을 살린다. `j` 변환은 한 줄 JSON. */
    fun printArgs(): List<String> =
        listOf(
            "--no-quiet",
            "--print",
            "$ENTRY_WHEN:$ENTRY_HEAD%(.{$ENTRY_FIELDS})j",
            "--print",
            "$FILE_WHEN:$FILE_HEAD%(.{$FILE_FIELDS})j",
        )

    /** 마커가 아니거나 깨진 줄(JSON 오류·객체 아님·타입 불일치·상한 초과)은 null. */
    fun parse(line: String): RunMarker? =
        when {
            line.length > MAX_LINE_CHARS -> null
            line.startsWith(ENTRY_HEAD) -> decode(RunMarker.Entry.serializer(), line.substring(ENTRY_HEAD.length))
            line.startsWith(FILE_HEAD) -> decode(RunMarker.File.serializer(), line.substring(FILE_HEAD.length))
            else -> null
        }

    private fun decode(
        serializer: KSerializer<out RunMarker>,
        text: String,
    ): RunMarker? = decodingJson { json.decodeFromString(serializer, text) }.getOrNull()
}
