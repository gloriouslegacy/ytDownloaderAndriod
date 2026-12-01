package io.github.gloriouslegacy.ytdownloader.ui.history

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 기록 행 종류(F8, prototype history-row-*). */
enum class HistoryRowKind { Success, Playlist, Failed, Missing }

enum class HistoryMenuItem { Share, Requeue, Delete }

/** 기록 행 1개. 문구가 아니라 코드(포맷·실패 사유)를 들고 Composable 이 Texts 로 번역한다(D6). */
data class HistoryRowUi(
    val id: Long,
    val kind: HistoryRowKind,
    val title: String,
    val url: String,
    val format: Format,
    val time: String,
    val failure: FailureReason?,
    val location: String?,
    val menu: List<HistoryMenuItem>,
)

data class HistoryUiState(
    val rows: List<HistoryRowUi> = emptyList(),
    val menuFor: Long? = null,
    val confirmClear: Boolean = false,
) {
    companion object {
        private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

        /** 최신 위. [missing] 은 [열기] 때 파일이 지워진 것으로 판정된 기록 id. */
        fun from(
            entries: List<HistoryEntry>,
            missing: Set<Long>,
            zone: ZoneId,
            menuFor: Long? = null,
            confirmClear: Boolean = false,
        ): HistoryUiState =
            HistoryUiState(
                entries.sortedByDescending { it.finishedAt }.map { row(it, it.id in missing, zone) },
                menuFor,
                confirmClear,
            )

        private fun row(
            entry: HistoryEntry,
            missing: Boolean,
            zone: ZoneId,
        ): HistoryRowUi {
            val location = entry.location
            val kind =
                when {
                    entry.failure != null -> HistoryRowKind.Failed
                    missing -> HistoryRowKind.Missing
                    location?.path?.endsWith('/') == true -> HistoryRowKind.Playlist
                    else -> HistoryRowKind.Success
                }
            // 공유는 열 수 있는 파일(uri)이 있는 성공 행만. 실패 행 메뉴는 [다시 큐에]·[삭제]뿐(F8).
            val share = kind == HistoryRowKind.Success && location?.uri != null
            return HistoryRowUi(
                id = entry.id,
                kind = kind,
                title = entry.title,
                url = entry.url,
                format = entry.format,
                time = TIME.format(Instant.ofEpochMilli(entry.finishedAt).atZone(zone)),
                failure = entry.failure,
                location = location?.path.takeIf { kind != HistoryRowKind.Failed },
                menu = listOfNotNull(HistoryMenuItem.Share.takeIf { share }, HistoryMenuItem.Requeue, HistoryMenuItem.Delete),
            )
        }
    }
}

/** 일회성 토스트 코드(F8). 문구는 화면이 만든다. */
sealed interface HistoryMessage {
    data object NoApp : HistoryMessage

    data class FolderHint(
        val path: String,
    ) : HistoryMessage

    data object SaveFailed : HistoryMessage
}
