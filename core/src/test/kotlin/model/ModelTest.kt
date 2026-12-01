package io.github.gloriouslegacy.ytdownloader.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelTest {
    @Test
    fun settingsDefaultsMatchF9() {
        val s = Settings()
        assertEquals(1, s.schema)
        assertEquals(Format.BEST, s.format)
        assertEquals(false, s.subsOn)
        assertEquals("ko", s.subsLang)
        assertEquals(false, s.thumbnail)
        assertEquals(false, s.structured)
        assertEquals(5, s.maxN)
        assertEquals(false, s.singleOnly)
        assertEquals(true, s.notify)
        assertEquals(null, s.ytdlpLastCheck)
    }

    @Test
    fun onlyMp3AudioFlacAreAudio() {
        val audio = Format.entries.filter { it.isAudio }.toSet()
        assertEquals(setOf(Format.MP3, Format.AUDIO, Format.FLAC), audio)
    }

    @Test
    fun settingsJsonRoundTripKeepsSchema() {
        val json = Json { encodeDefaults = true }
        val s = Settings(format = Format.FLAC, maxN = 20, subsLang = "en-US", ytdlpLastCheck = 1_700_000_000_000)
        val text = json.encodeToString(Settings.serializer(), s)
        assertEquals(1, json.parseToJsonElement(text).jsonObject.getValue("schema").jsonPrimitive.int)
        assertEquals(s, json.decodeFromString(Settings.serializer(), text))
    }
}
