package io.github.gloriouslegacy.ytdownloader.model

import kotlinx.serialization.Serializable

/** settings.json(F9). 없는 키는 아래 기본값. 키 이름 변경·삭제는 schema 올림 + 이관(D4). */
@Serializable
data class Settings(
    val schema: Int = SCHEMA,
    val format: Format = Format.BEST,
    val subsOn: Boolean = false,
    val subsLang: String = "ko",
    val thumbnail: Boolean = false,
    val structured: Boolean = false,
    val maxN: Int = 5,
    val singleOnly: Boolean = false,
    val notify: Boolean = true,
    /** yt-dlp 마지막 확인 시각(epoch ms, F2). */
    val ytdlpLastCheck: Long? = null,
) {
    companion object {
        const val SCHEMA = 1
    }
}

/** history.json 의 한 줄(F8). failure 가 null 이면 성공, 실패면 location 은 null. finishedAt 은 epoch ms. */
@Serializable
data class HistoryEntry(
    val id: Long,
    val title: String,
    val url: String,
    val format: Format,
    val finishedAt: Long,
    val failure: FailureReason? = null,
    val location: Location? = null,
)

enum class ToolId { YtDlp, Ffmpeg, Ffprobe, QuickJs }

/** 버전 확인 명령이 낸 문자열(F1). */
data class ToolVersions(
    val versions: Map<ToolId, String>,
)

/** F1 준비 실패 코드: 압축 해제 실패 / 저장 공간 부족 / 버전 확인 명령 실패. */
enum class ToolFailure { Unpack, NoSpace, VersionCheck }

sealed interface ToolsState {
    data object NotReady : ToolsState

    data object Preparing : ToolsState

    data object Ready : ToolsState

    data class Failed(
        val code: ToolFailure,
    ) : ToolsState

    data object Updating : ToolsState
}

/** 보낼 알림(F10). 무엇을 언제 보낼지는 rules/NotificationRules, 문구는 :app. */
sealed interface NotificationSpec {
    data class Progress(
        val title: String,
        val percent: Double?,
        val waiting: Int,
    ) : NotificationSpec

    /** location.uri 가 null(재생목록)이면 탭 → 기록 탭. */
    data class Done(
        val title: String,
        val location: Location,
    ) : NotificationSpec

    data class Failed(
        val title: String,
    ) : NotificationSpec

    data class Drained(
        val done: Int,
        val failed: Int,
    ) : NotificationSpec
}
