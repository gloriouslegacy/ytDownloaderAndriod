package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.MediaSaver
import io.github.gloriouslegacy.ytdownloader.rules.LogRedact
import io.github.gloriouslegacy.ytdownloader.rules.RunMarker
import io.github.gloriouslegacy.ytdownloader.rules.SaveFolder
import io.github.gloriouslegacy.ytdownloader.rules.SaveTarget
import io.github.gloriouslegacy.ytdownloader.rules.Target
import java.time.Duration
import java.time.Instant

/** 완성 파일 1개 저장 결과(D1 #5). location.path = 공용 폴더 상대 경로 + 파일명. */
internal sealed interface SaveOutcome {
    data class Saved(
        val location: Location,
    ) : SaveOutcome

    /** 저장 직전 재확인에서 같은 이름 파일이 이미 있음(F6) — 저장하지 않는다. */
    data class Existed(
        val location: Location,
    ) : SaveOutcome

    data class Failed(
        val cause: String,
    ) : SaveOutcome
}

/**
 * "이미 있음" 확인과 공용 폴더 저장 순서(ADR 0003 D1 #2a·#5, D2). DownloadJob 의 순차 저장 코루틴에서만 부른다.
 * workDir 은 그 항목의 작업 폴더 — 그 아래 파일만 저장한다. corr 은 로그 상관 ID(`item`·`attempt`).
 */
internal class SaveStep(
    private val media: MediaSaver,
    private val clock: Clock,
    private val logger: Logger,
    private val workDir: String,
    private val corr: Map<String, Any?>,
) {
    /** 후보 중 이미 있는 첫 대상, 없으면 null. 확인 실패는 없음으로 보고 받는다(저장 직전 재확인이 안전망). */
    suspend fun existing(candidates: List<Target>): Target? = candidates.firstOrNull { exists(it) }

    /** 이미 있는 대상의 위치(F8 [열기]). uri 조회 실패는 uri=null 로 받는다(폴더 열기로 대체). */
    suspend fun existedAt(target: Target): Location {
        val uri =
            when (val r = media.find(target.rel, target.name)) {
                is IoResult.Ok -> r.value
                is IoResult.Err -> null.also { log(LogLevel.Warn, "media.find", "ok" to false, "error" to r.error, "detail" to r.detail) }
            }
        return Location(target.rel + target.name, uri)
    }

    suspend fun save(
        file: RunMarker.File,
        options: ItemOptions,
        folder: SaveFolder,
    ): SaveOutcome {
        val path =
            file.filepath?.takeIf { it.startsWith("$workDir/") && ".." !in it.split('/') }
                ?: return fail("outside_workdir", file.filepath)
        if ('\u0000' in path || path.endsWith('/')) return fail("bad_name", path)
        val target = SaveTarget.target(file, options, folder) ?: return fail("no_ext", path)
        if (exists(target)) return SaveOutcome.Existed(existedAt(target))
        val location = Location(target.rel + target.name, null)
        val started = clock.now()
        // shortcut: 저장 성공 뒤 작업 파일을 바로 지우지 않는다(WorkDir 에 파일 1개 삭제 포트 없음) — 항목 끝의 DeletePartials 효과가 지운다.
        //   다시 볼 조건: 긴 재생목록에서 작업 폴더 공간 부족이 보이면 WorkDir.deleteFile 추가.
        return when (val r = media.save(path, target.rel, target.name, target.mime)) {
            is IoResult.Ok -> {
                log(LogLevel.Info, "media.save", "ok" to true, "rel" to target.rel, "ms" to msSince(started))
                SaveOutcome.Saved(location.copy(uri = r.value))
            }
            is IoResult.Err -> {
                log(LogLevel.Warn, "media.save", "ok" to false, "error" to r.error, "detail" to r.detail, "ms" to msSince(started))
                SaveOutcome.Failed(r.error.name)
            }
        }
    }

    private suspend fun exists(target: Target): Boolean =
        when (val r = media.exists(target.rel, target.name)) {
            is IoResult.Ok -> r.value
            is IoResult.Err -> {
                log(LogLevel.Warn, "media.exists", "ok" to false, "error" to r.error, "detail" to r.detail, "assume" to false)
                false
            }
        }

    private fun fail(
        cause: String,
        path: String?,
    ): SaveOutcome {
        log(LogLevel.Warn, "media.save", "ok" to false, "cause" to cause, "file" to path?.let(LogRedact::path))
        return SaveOutcome.Failed(cause)
    }

    private fun msSince(started: Instant) = Duration.between(started, clock.now()).toMillis()

    private fun log(
        level: LogLevel,
        event: String,
        vararg fields: Pair<String, Any?>,
    ) = logger.log(level, event, corr + fields)
}
