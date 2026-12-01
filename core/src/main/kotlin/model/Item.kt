package io.github.gloriouslegacy.ytdownloader.model

import kotlinx.serialization.Serializable

/** 큐 항목 ID. 세션 안에서 증가한다(D3). */
@JvmInline
value class ItemId(
    val value: Long,
)

data class Subs(
    val on: Boolean,
    val lang: String,
)

/** [큐에 추가] 시점에 고정되는 옵션 스냅샷(F3). */
data class ItemOptions(
    val format: Format,
    val subs: Subs,
    val thumbnail: Boolean,
    val structured: Boolean,
    val maxN: Int,
    val singleOnly: Boolean,
)

/** title 이 null 이면 화면은 url 을 제목 자리에 쓴다(F3). attempt 는 1부터, [재시도]마다 증가. */
data class QueueItem(
    val id: ItemId,
    val url: String,
    val options: ItemOptions,
    val title: String?,
    val state: ItemState,
    val attempt: Int,
)

/** F7 진행 값. 해석하지 못한 값은 null(불확정 표시). */
data class Progress(
    val percent: Double?,
    val speedBps: Long?,
    val etaSec: Long?,
)

enum class Stage { Downloading, Converting, Saving }

/** 공용 폴더 위치(F6·F8). path 는 `Movies/ytDownloader/…` 형태, uri 는 열기용(재생목록 폴더면 null). */
@Serializable
data class Location(
    val path: String,
    val uri: String?,
)

sealed interface ItemState {
    data object Waiting : ItemState

    /** n/m: 재생목록·채널의 현재 순번/전체(F7), 단일 영상이면 null. */
    data class Running(
        val progress: Progress?,
        val stage: Stage,
        val n: Int?,
        val m: Int?,
    ) : ItemState

    data class Done(
        val alreadyExists: Boolean,
        val location: Location,
    ) : ItemState

    /** keepPartial: 다운로드 단계 실패라 .part 를 남겨 재시도 때 이어받는다(F5). */
    data class Failed(
        val reason: FailureReason,
        val keepPartial: Boolean,
    ) : ItemState

    data object Skipped : ItemState
}

/** 실패 사유 코드(F5 ①~⑤ 등). 문구가 아니라 코드이고 :app 이 res 로 번역한다. */
@Serializable
sealed interface FailureReason {
    @Serializable
    data class Unavailable(
        val raw: String,
    ) : FailureReason

    @Serializable
    data object LoginRequired : FailureReason

    @Serializable
    data object NoSpace : FailureReason

    @Serializable
    data object Postprocess : FailureReason

    @Serializable
    data object ToolMissing : FailureReason

    @Serializable
    data object SaveFailed : FailureReason

    @Serializable
    data object SystemLimit : FailureReason

    @Serializable
    data class Partial(
        val failed: Int,
        val total: Int,
    ) : FailureReason

    @Serializable
    data class Raw(
        val text: String,
    ) : FailureReason
}
