package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** history.json 감싸개 `{"schema":1,"entries":[...]}`(D4). entries 는 최신 위. */
@Serializable
data class HistoryFile(
    val schema: Int = SCHEMA,
    val entries: List<HistoryEntry> = emptyList(),
) {
    companion object {
        const val SCHEMA = 1
    }
}

/** history.json 읽기 결과(F8). */
sealed interface HistoryLoad {
    val entries: List<HistoryEntry>

    data class Ok(
        override val entries: List<HistoryEntry>,
    ) : HistoryLoad

    /** 파일 손상 → 빈 기록, 호출자는 `history.json.bak` 으로 백업해야 한다. */
    data class Corrupt(
        val cause: CorruptCause,
    ) : HistoryLoad {
        override val entries: List<HistoryEntry> = emptyList()
    }
}

object HistoryRules {
    const val MAX_ENTRIES = 500

    /** 이보다 긴 텍스트는 읽지 않고 손상으로 본다(거대 입력 방어). 500개 × 약 8KB. */
    const val MAX_TEXT_CHARS = 4 * 1024 * 1024

    /** 저장할 때 실패 원문(Raw.text·Unavailable.raw)을 이만큼만 남긴다(500개가 MAX_TEXT_CHARS 안에 들도록). */
    const val MAX_RAW_CHARS = 1_000
    private val json =
        Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

    /** 새 항목을 맨 위에 넣고 500개를 넘으면 가장 오래된 것부터 버린다. */
    fun push(
        entries: List<HistoryEntry>,
        entry: HistoryEntry,
    ): List<HistoryEntry> = (listOf(trimRaw(entry)) + entries).take(MAX_ENTRIES)

    fun delete(
        entries: List<HistoryEntry>,
        id: Long,
    ): List<HistoryEntry> = entries.filterNot { it.id == id }

    fun clear(): List<HistoryEntry> = emptyList()

    fun parse(text: String): HistoryLoad {
        if (text.length > MAX_TEXT_CHARS) return HistoryLoad.Corrupt(CorruptCause.TooLarge)
        val element = decodingJson { json.parseToJsonElement(text) }.getOrElse { return HistoryLoad.Corrupt(CorruptCause.InvalidJson) }
        val file =
            decodingJson { json.decodeFromJsonElement(HistoryFile.serializer(), element) }
                .getOrElse { return HistoryLoad.Corrupt(CorruptCause.WrongShape) }
        // 최신(앞) 500개만, 같은 id 는 처음 것만.
        return HistoryLoad.Ok(file.entries.distinctBy { it.id }.take(MAX_ENTRIES))
    }

    fun encode(entries: List<HistoryEntry>): String =
        json.encodeToString(HistoryFile.serializer(), HistoryFile(entries = entries.map(::trimRaw)))

    private fun trimRaw(entry: HistoryEntry): HistoryEntry =
        when (val f = entry.failure) {
            is FailureReason.Raw -> entry.copy(failure = FailureReason.Raw(f.text.take(MAX_RAW_CHARS)))
            is FailureReason.Unavailable -> entry.copy(failure = FailureReason.Unavailable(f.raw.take(MAX_RAW_CHARS)))
            else -> entry
        }
}
