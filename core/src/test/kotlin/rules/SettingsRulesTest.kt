package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.Settings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsRulesTest {
    private val full = Settings(format = Format.FLAC, subsOn = true, subsLang = "en-US", maxN = 20, ytdlpLastCheck = 1_700_000_000_000)

    /** full 을 인코딩한 뒤 키 하나를 바꾸거나(value) 지운(null) 텍스트. */
    private fun withKey(
        key: String,
        value: JsonElement?,
    ): String {
        val obj = Json.parseToJsonElement(SettingsRules.encode(full)).jsonObject.toMutableMap()
        if (value == null) obj.remove(key) else obj[key] = value
        return JsonObject(obj).toString()
    }

    @Test
    fun t9_1_emptyObjectGivesAllDefaults() {
        val load = SettingsRules.parse("{}")
        assertEquals(Settings(), load.settings)
        assertEquals(
            setOf("format", "subsOn", "subsLang", "thumbnail", "structured", "maxN", "singleOnly", "notify", "ytdlpLastCheck"),
            (load as SettingsLoad.Partial).defaulted,
        )
        assertEquals(emptySet<SettingsError>(), SettingsRules.validate(Settings()))
    }

    @Test
    fun t9_4_maxNRange() {
        for (n in listOf(1, 5, 999)) assertEquals(emptySet<SettingsError>(), SettingsRules.validate(Settings(maxN = n)))
        for (n in listOf(0, -1, 1000)) assertEquals(setOf(SettingsError.MaxNOutOfRange), SettingsRules.validate(Settings(maxN = n)))
    }

    @Test
    fun t9_4_subsLangFormat() {
        for (lang in listOf("ko", "en-US", "zh-Hant", "abcdefghij", "--")) {
            assertEquals(lang, emptySet<SettingsError>(), SettingsRules.validate(Settings(subsLang = lang)))
        }
        for (lang in listOf("", "k", "abcdefghijk", "ko1", "en_US", "한국어", "ko ", "k\u0000")) {
            assertEquals(lang, setOf(SettingsError.SubsLangInvalid), SettingsRules.validate(Settings(subsLang = lang)))
        }
        assertEquals(
            setOf(SettingsError.MaxNOutOfRange, SettingsError.SubsLangInvalid),
            SettingsRules.validate(Settings(maxN = 0, subsLang = "x")),
        )
    }

    @Test
    fun roundTripIsOkWithSchema1() {
        val text = SettingsRules.encode(full.copy(schema = 7))
        assertEquals(
            1,
            Json
                .parseToJsonElement(text)
                .jsonObject
                .getValue("schema")
                .jsonPrimitive.int,
        )
        assertEquals(SettingsLoad.Ok(full), SettingsRules.parse(text))
    }

    @Test
    fun outOfRangeOrWrongTypeKeyFallsBackOnlyForThatKey() {
        val cases =
            listOf(
                "maxN" to JsonPrimitive(0),
                "maxN" to JsonPrimitive(1000),
                "maxN" to JsonPrimitive("abc"),
                "maxN" to JsonPrimitive(1e100),
                "subsLang" to JsonPrimitive("ko1"),
                "format" to JsonPrimitive("WEBM"),
                "notify" to JsonPrimitive("yes"),
                "ytdlpLastCheck" to JsonObject(emptyMap()),
            )
        for ((key, value) in cases) {
            val load = SettingsRules.parse(withKey(key, value)) as SettingsLoad.Partial
            assertEquals("$key=$value", setOf(key), load.defaulted)
            val expected = Json.parseToJsonElement(SettingsRules.encode(Settings())).jsonObject.getValue(key)
            assertEquals(expected, Json.parseToJsonElement(SettingsRules.encode(load.settings)).jsonObject.getValue(key))
        }
        val maxNZero = SettingsRules.parse(withKey("maxN", JsonPrimitive(0))).settings
        assertEquals(full.copy(maxN = 5), maxNZero)
    }

    @Test
    fun missingKeyFallsBackOnlyForThatKey() {
        val load = SettingsRules.parse(withKey("notify", null))
        assertEquals(SettingsLoad.Partial(full.copy(notify = true), setOf("notify")), load)
    }

    @Test
    fun unknownKeysAndNewerSchemaAreIgnored() {
        val text = withKey("futureKey", JsonPrimitive("x")).replace("\"schema\":1", "\"schema\":2")
        assertEquals(SettingsLoad.Ok(full), SettingsRules.parse(text))
    }

    @Test
    fun corruptTextGivesAllDefaultsAndBackup() {
        val inputs =
            listOf(
                "" to CorruptCause.InvalidJson,
                "not json" to CorruptCause.InvalidJson,
                "[]" to CorruptCause.WrongShape,
                "null" to CorruptCause.WrongShape,
                "42" to CorruptCause.WrongShape,
                "{\"maxN\":" to CorruptCause.InvalidJson,
                "\u0000\u0000\u0000" to CorruptCause.InvalidJson,
                "{\u0001\"maxN\":5}" to CorruptCause.InvalidJson,
                "\u001b[31m{}" to CorruptCause.InvalidJson,
                "[".repeat(60_000) to CorruptCause.InvalidJson,
            )
        for ((text, cause) in inputs) {
            val load = SettingsRules.parse(text)
            assertEquals(text.take(20), SettingsLoad.Corrupt(cause), load)
            assertEquals(Settings(), load.settings)
        }
    }

    @Test
    fun hugeValidJsonIsCorrupt() {
        val text = "{\"maxN\":5,\"pad\":\"" + "a".repeat(10 * 1024 * 1024) + "\"}"
        assertEquals(SettingsLoad.Corrupt(CorruptCause.TooLarge), SettingsRules.parse(text))
    }
}
