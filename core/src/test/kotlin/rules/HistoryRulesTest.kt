package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.model.Location
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryRulesTest {
    private fun ok(id: Long) =
        HistoryEntry(
            id,
            "제목 $id",
            "https://youtu.be/$id",
            Format.BEST,
            1_700_000_000_000 + id,
            null,
            Location("Movies/ytDownloader/$id.mp4", "content://media/$id"),
        )

    private fun failed(id: Long) = ok(id).copy(failure = FailureReason.Partial(2, 10), location = null)

    @Test
    fun t8_1_cap500DropsOldest() {
        var entries = HistoryRules.clear()
        for (id in 1L..501L) entries = HistoryRules.push(entries, ok(id))
        assertEquals(500, entries.size)
        assertEquals(501L, entries.first().id)
        assertEquals(2L, entries.last().id)
        assertEquals((501L downTo 2L).toList(), entries.map { it.id })
    }

    @Test
    fun pushPutsNewestOnTop() {
        val entries = HistoryRules.push(listOf(ok(1)), ok(2))
        assertEquals(listOf(2L, 1L), entries.map { it.id })
    }

    @Test
    fun deleteRemovesOnlyThatIdAndClearEmpties() {
        val entries = listOf(ok(3), ok(2), ok(1))
        assertEquals(listOf(3L, 1L), HistoryRules.delete(entries, 2).map { it.id })
        assertEquals(entries, HistoryRules.delete(entries, 99))
        assertEquals(emptyList<HistoryEntry>(), HistoryRules.clear())
    }

    @Test
    fun encodeWrapsWithSchemaAndRoundTrips() {
        val entries =
            listOf(
                failed(4),
                ok(3).copy(location = Location("Movies/ytDownloader/list", null)),
                ok(2).copy(failure = FailureReason.Raw("ERROR: x"), location = null),
                ok(1).copy(failure = FailureReason.LoginRequired, location = null),
            )
        val text = HistoryRules.encode(entries)
        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals(1, root.getValue("schema").jsonPrimitive.int)
        assertEquals(4, root.getValue("entries").jsonArray.size)
        assertEquals(HistoryLoad.Ok(entries), HistoryRules.parse(text))
    }

    @Test
    fun missingEntriesKeyIsEmptyAndUnknownKeysIgnored() {
        assertEquals(HistoryLoad.Ok(emptyList()), HistoryRules.parse("{\"schema\":1}"))
        val text = HistoryRules.encode(listOf(ok(1))).replace("\"schema\":1", "\"schema\":2,\"future\":[1]")
        assertEquals(HistoryLoad.Ok(listOf(ok(1))), HistoryRules.parse(text))
    }

    @Test
    fun corruptTextGivesEmptyHistoryAndBackup() {
        val inputs =
            listOf(
                "" to CorruptCause.InvalidJson,
                // kotlinx 는 따옴표 없는 단일 토큰을 원시값으로 읽는다 → 객체가 아니라서 WrongShape.
                "garbage" to CorruptCause.WrongShape,
                "null" to CorruptCause.WrongShape,
                "[]" to CorruptCause.WrongShape,
                "{\"schema\":1,\"entries\":{}}" to CorruptCause.WrongShape,
                "{\"schema\":1,\"entries\":[{\"id\":1}]}" to CorruptCause.WrongShape,
                "{\"schema\":1,\"entries\":[" to CorruptCause.InvalidJson,
                HistoryRules.encode(listOf(ok(1))).replace("\"BEST\"", "\"WEBM\"") to CorruptCause.WrongShape,
                "\u0000\u0000\u0000" to CorruptCause.InvalidJson,
                "{\u0001\"schema\":1}" to CorruptCause.InvalidJson,
                "\u001b[31m{}" to CorruptCause.InvalidJson,
                "[".repeat(1_000_000) to CorruptCause.InvalidJson,
            )
        for ((text, cause) in inputs) {
            val load = HistoryRules.parse(text)
            assertEquals(text.take(30), HistoryLoad.Corrupt(cause), load)
            assertEquals(emptyList<HistoryEntry>(), load.entries)
        }
    }

    @Test
    fun rawFailureTextIsTrimmedTo1000OnPushAndEncode() {
        val long = "x".repeat(5_000)
        val raw = ok(2).copy(failure = FailureReason.Raw(long), location = null)
        val unavailable = ok(1).copy(failure = FailureReason.Unavailable(long), location = null)
        val pushed = HistoryRules.push(emptyList(), raw)
        assertEquals(FailureReason.Raw("x".repeat(1_000)), pushed.single().failure)
        val loaded = HistoryRules.parse(HistoryRules.encode(listOf(raw, unavailable))).entries
        assertEquals(FailureReason.Raw("x".repeat(1_000)), loaded[0].failure)
        assertEquals(FailureReason.Unavailable("x".repeat(1_000)), loaded[1].failure)
        val worst = List(500) { raw.copy(id = it.toLong(), title = "t".repeat(200), url = "u".repeat(2_000)) }
        assertTrue(HistoryRules.encode(worst).length < HistoryRules.MAX_TEXT_CHARS)
    }

    @Test
    fun parseKeepsFirst500AndFirstOfDuplicateIds() {
        val many = (600L downTo 1L).map { ok(it) }
        assertEquals((600L downTo 101L).toList(), HistoryRules.parse(HistoryRules.encode(many)).entries.map { it.id })
        val dup = listOf(ok(3), ok(2).copy(title = "first"), ok(2).copy(title = "second"), ok(1))
        val loaded = HistoryRules.parse(HistoryRules.encode(dup)).entries
        assertEquals(listOf(3L, 2L, 1L), loaded.map { it.id })
        assertEquals("first", loaded[1].title)
    }

    @Test
    fun hugeValidJsonIsCorrupt() {
        val text = "{\"schema\":1,\"entries\":[],\"pad\":\"" + "a".repeat(10 * 1024 * 1024) + "\"}"
        assertEquals(HistoryLoad.Corrupt(CorruptCause.TooLarge), HistoryRules.parse(text))
    }
}
