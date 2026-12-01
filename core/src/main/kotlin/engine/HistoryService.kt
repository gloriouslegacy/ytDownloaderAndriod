package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.MediaSaver
import io.github.gloriouslegacy.ytdownloader.port.TextStore
import io.github.gloriouslegacy.ytdownloader.rules.HistoryLoad
import io.github.gloriouslegacy.ytdownloader.rules.HistoryRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant

/** history.json 의 유일한 쓰기 주체(D4). 삭제는 기록만 지우고 받은 파일은 건드리지 않는다(F8). 디스패처는 호출자 코루틴 문맥을 따른다. */
class HistoryService(
    private val store: TextStore,
    private val media: MediaSaver,
    private val clock: Clock,
    private val logger: Logger,
) {
    private val mutex = Mutex()
    private val state = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val entries: StateFlow<List<HistoryEntry>> = state.asStateFlow()

    /** 시작 때 1회. 없음 → 빈 기록, 읽기 실패·손상 → 빈 기록 + `history.json.bak`(다음 저장이 기존 기록을 덮어쓰지 않게). */
    suspend fun load() =
        mutex.withLock {
            val started = clock.now()
            val read = store.read(NAME)
            if (read is IoResult.Err) {
                if (read.error == IoError.NotFound) {
                    log(LogLevel.Info, "history.load", started, false, "error" to read.error, "detail" to read.detail)
                } else {
                    val backup = store.backup(NAME) is IoResult.Ok
                    log(LogLevel.Warn, "history.load", started, false, "error" to read.error, "detail" to read.detail, "backup" to backup)
                }
                return@withLock
            }
            val parsed = HistoryRules.parse((read as IoResult.Ok).value)
            if (parsed is HistoryLoad.Corrupt) {
                val backup = store.backup(NAME) is IoResult.Ok
                log(LogLevel.Warn, "history.load", started, false, "cause" to parsed.cause, "backup" to backup)
            } else {
                log(LogLevel.Debug, "history.load", started, true, "count" to parsed.entries.size)
            }
            state.value = parsed.entries
        }

    suspend fun add(entry: HistoryEntry): IoResult<Unit> = change { HistoryRules.push(it, entry) }

    suspend fun delete(id: Long): IoResult<Unit> = change { HistoryRules.delete(it, id) }

    suspend fun clear(): IoResult<Unit> = change { HistoryRules.clear() }

    /** 저장된 파일이 지워졌는지(F8 "파일을 찾을 수 없음"). 실패 행·uri 없는 행(재생목록 폴더)은 판정 대상이 아니라 false. */
    suspend fun isMissing(entry: HistoryEntry): IoResult<Boolean> {
        val uri = entry.location?.uri ?: return IoResult.Ok(false)
        return when (val alive = media.isAlive(uri)) {
            is IoResult.Ok -> IoResult.Ok(!alive.value)
            is IoResult.Err -> alive
        }
    }

    /** 메모리 기록은 저장 성공과 상관없이 바꾼다(F8: 저장 실패여도 프로세스 종료 전까지 화면 기록 유지). */
    private suspend fun change(transform: (List<HistoryEntry>) -> List<HistoryEntry>): IoResult<Unit> =
        mutex.withLock {
            val next = transform(state.value)
            state.value = next
            val started = clock.now()
            val write = store.write(NAME, HistoryRules.encode(next))
            if (write is IoResult.Err) {
                log(LogLevel.Warn, "history.save", started, false, "error" to write.error, "detail" to write.detail)
            } else {
                log(LogLevel.Debug, "history.save", started, true, "count" to next.size)
            }
            write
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
        const val NAME = "history.json"
    }
}
