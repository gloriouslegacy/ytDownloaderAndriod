package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Settings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** F9 저장 거부 코드. 문구는 :app(입력칸 아래). */
enum class SettingsError { MaxNOutOfRange, SubsLangInvalid }

/** settings.json 읽기 결과(F9). */
sealed interface SettingsLoad {
    val settings: Settings

    data class Ok(
        override val settings: Settings,
    ) : SettingsLoad

    /** defaulted: 없거나 형식·범위 밖이라 기본값으로 바꾼 키 이름. */
    data class Partial(
        override val settings: Settings,
        val defaulted: Set<String>,
    ) : SettingsLoad

    /** 파일 손상 → 전부 기본값, 호출자는 `settings.json.bak` 으로 백업해야 한다. */
    data object Corrupt : SettingsLoad {
        override val settings: Settings = Settings()
    }
}

object SettingsRules {
    /** 이보다 긴 텍스트는 읽지 않고 손상으로 본다(거대 입력 방어). */
    const val MAX_TEXT_CHARS = 64 * 1024
    private const val MAX_N_LIMIT = 999
    private val subsLang = Regex("[A-Za-z-]{2,10}")
    private val json =
        Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        }
    private val defaults: JsonObject = json.encodeToJsonElement(Settings.serializer(), Settings()).jsonObject

    /** 빈 집합이면 저장 가능. */
    fun validate(s: Settings): Set<SettingsError> =
        buildSet {
            if (s.maxN !in 1..MAX_N_LIMIT) add(SettingsError.MaxNOutOfRange)
            if (!subsLang.matches(s.subsLang)) add(SettingsError.SubsLangInvalid)
        }

    /** 키마다 따로 읽어 없거나 잘못된 키만 기본값으로 바꾼다. 모르는 키는 무시, schema 는 항상 현재 값. */
    fun parse(text: String): SettingsLoad {
        val root =
            (if (text.length > MAX_TEXT_CHARS) null else runCatchingDecode { json.parseToJsonElement(text) })
                as? JsonObject ?: return SettingsLoad.Corrupt
        val merged = defaults.toMutableMap()
        val defaulted = mutableSetOf<String>()
        for (key in defaults.keys - "schema") {
            val value = root[key]
            if (value != null && accepts(key, value)) merged[key] = value else defaulted += key
        }
        val settings = decode(JsonObject(merged)).copy(schema = Settings.SCHEMA)
        return if (defaulted.isEmpty()) SettingsLoad.Ok(settings) else SettingsLoad.Partial(settings, defaulted)
    }

    fun encode(s: Settings): String = json.encodeToString(Settings.serializer(), s.copy(schema = Settings.SCHEMA))

    /** 다른 키는 기본값인 채로 이 키만 넣어 읽히고 범위 안이면 받아들인다. */
    private fun accepts(
        key: String,
        value: JsonElement,
    ): Boolean = runCatchingDecode { decode(JsonObject(defaults + (key to value))) }?.let { validate(it).isEmpty() } ?: false

    private fun decode(obj: JsonObject): Settings = json.decodeFromJsonElement(Settings.serializer(), obj)

    /** JSON 해석 실패(SerializationException·NumberFormatException 모두 IllegalArgumentException)는 손상·기본값으로 번역한다. */
    private inline fun <T> runCatchingDecode(block: () -> T): T? =
        try {
            block()
        } catch (e: IllegalArgumentException) {
            null
        }
}
