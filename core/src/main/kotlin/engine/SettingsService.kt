package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.TextStore
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import io.github.gloriouslegacy.ytdownloader.rules.SettingsLoad
import io.github.gloriouslegacy.ytdownloader.rules.SettingsRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant

/** 설정 변경 결과(F9). Rejected 는 입력칸 문구, Failed 는 토스트 "설정을 저장하지 못했어요"(:app). */
sealed interface SettingsUpdate {
    data object Saved : SettingsUpdate

    data class Rejected(
        val errors: Set<SettingsError>,
    ) : SettingsUpdate

    data class Failed(
        val error: IoError,
    ) : SettingsUpdate
}

/** settings.json 의 유일한 쓰기 주체(D4). 디스패처는 호출자 코루틴 문맥을 따른다. */
class SettingsService(
    private val store: TextStore,
    private val clock: Clock,
    private val logger: Logger,
) {
    private val mutex = Mutex()
    private val state = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = state.asStateFlow()

    /** 시작 때 1회. 없음 → 기본값, 읽기 실패·손상 → 기본값 + `settings.json.bak`, 일부 키 → 그 키만 기본값. */
    suspend fun load() =
        mutex.withLock {
            val started = clock.now()
            val read = store.read(NAME)
            if (read is IoResult.Err) {
                if (read.error == IoError.NotFound) {
                    log(LogLevel.Info, "settings.load", started, false, "error" to read.error, "detail" to read.detail)
                } else {
                    val backup = store.backup(NAME) is IoResult.Ok
                    log(LogLevel.Warn, "settings.load", started, false, "error" to read.error, "detail" to read.detail, "backup" to backup)
                }
                return@withLock
            }
            val parsed = SettingsRules.parse((read as IoResult.Ok).value)
            when (parsed) {
                is SettingsLoad.Corrupt -> {
                    val backup = store.backup(NAME) is IoResult.Ok
                    log(LogLevel.Warn, "settings.load", started, false, "cause" to parsed.cause, "backup" to backup)
                }
                is SettingsLoad.Partial -> log(LogLevel.Warn, "settings.load", started, true, "defaulted" to parsed.defaulted)
                is SettingsLoad.Ok -> log(LogLevel.Debug, "settings.load", started, true)
            }
            state.value = parsed.settings
        }

    /** 검증 → 저장 → 성공일 때만 반영. 범위 밖이면 저장하지 않고, 저장 실패면 이전 값을 유지한다. */
    suspend fun update(transform: (Settings) -> Settings): SettingsUpdate =
        mutex.withLock {
            val next = transform(state.value).copy(schema = Settings.SCHEMA)
            val errors = SettingsRules.validate(next)
            if (errors.isNotEmpty()) return@withLock SettingsUpdate.Rejected(errors)
            val started = clock.now()
            when (val write = store.write(NAME, SettingsRules.encode(next))) {
                is IoResult.Err -> {
                    log(LogLevel.Warn, "settings.save", started, false, "error" to write.error, "detail" to write.detail)
                    SettingsUpdate.Failed(write.error)
                }
                is IoResult.Ok -> {
                    log(LogLevel.Debug, "settings.save", started, true)
                    state.value = next
                    SettingsUpdate.Saved
                }
            }
        }

    private fun log(
        level: LogLevel,
        event: String,
        started: Instant,
        ok: Boolean,
        vararg extra: Pair<String, Any?>,
    ) = logger.log(
        level,
        event,
        mapOf("op" to "store", "name" to NAME, "ok" to ok, "ms" to Duration.between(started, clock.now()).toMillis()) + extra,
    )

    companion object {
        const val NAME = "settings.json"
    }
}
