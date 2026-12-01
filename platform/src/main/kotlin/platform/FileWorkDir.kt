package io.github.gloriouslegacy.ytdownloader.platform

import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.WorkDir
import io.github.gloriouslegacy.ytdownloader.rules.YtDlpArgs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.Paths

private const val NANOS_PER_MS = 1_000_000L

/**
 * WorkDir(F5·D4): `<root>/<item-id>/` 에 완성 파일, `<root>/<item-id>/tmp` 에 yt-dlp 임시 파일(`.part` 등).
 * root 는 PlatformPorts 가 넘기는 `noBackupFilesDir/work` 절대 경로.
 */
internal class FileWorkDir(
    root: String,
    private val logger: Logger,
) : WorkDir {
    private val root: Path = Paths.get(root)

    private fun dirOf(id: ItemId): Path = root.resolve(id.value.toString())

    override suspend fun itemDir(id: ItemId): IoResult<String> =
        runIo(logger, fields(id, "itemDir")) { Files.createDirectories(dirOf(id)).toAbsolutePath().toString() }

    override suspend fun clearPartials(id: ItemId): IoResult<Unit> =
        runIo(logger, fields(id, "clearPartials"), ::bytesField) { deleteTree(dirOf(id).resolve(YtDlpArgs.TEMP_SUBDIR)) }.toUnit()

    override suspend fun delete(id: ItemId): IoResult<Unit> =
        runIo(logger, fields(id, "delete"), ::bytesField) { deleteTree(dirOf(id)) }.toUnit()

    override suspend fun deleteAll(): IoResult<Unit> =
        runIo(logger, mapOf("op" to "workdir", "action" to "deleteAll"), ::bytesField) { deleteTree(root) }.toUnit()

    /** 항목 폴더 바로 아래의 일반 파일(이름순). tmp 폴더 안은 포함하지 않는다. 폴더가 없으면 Err(NotFound). */
    override suspend fun outputs(id: ItemId): IoResult<List<String>> =
        runIo(logger, fields(id, "outputs")) {
            Files.newDirectoryStream(dirOf(id)).use { ds ->
                ds.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }.map { it.toAbsolutePath().toString() }.sorted()
            }
        }

    private fun fields(
        id: ItemId,
        action: String,
    ): Map<String, Any?> = mapOf("item" to id.value, "op" to "workdir", "action" to action)

    private fun bytesField(bytes: Long): Map<String, Any?> = mapOf("bytes" to bytes)

    /** dir 를 하위까지 지우고 지운 파일 바이트 합을 돌려준다. 없으면 0. 심볼릭 링크는 따라가지 않고 링크만 지운다. */
    private fun deleteTree(dir: Path): Long {
        if (Files.notExists(dir, NOFOLLOW_LINKS)) return 0
        var bytes = 0L
        Files.walk(dir).use { s ->
            s.sorted(Comparator.reverseOrder()).forEach {
                if (Files.isRegularFile(it, NOFOLLOW_LINKS)) bytes += Files.size(it)
                Files.deleteIfExists(it)
            }
        }
        return bytes
    }
}

private fun IoResult<Long>.toUnit(): IoResult<Unit> =
    when (this) {
        is IoResult.Ok -> IoResult.Ok(Unit)
        is IoResult.Err -> this
    }

/**
 * 블로킹 파일 작업을 IO 디스패처에서 돌리고 IOException·InvalidPathException·SecurityException 을 IoResult.Err 로 번역한다(포트 계약: 예외를 밖으로 던지지 않음).
 * 성공은 DEBUG, 실패는 WARN 로 한 줄 `io <fields> ok= dur_ms=` 를 남긴다.
 */
internal suspend fun <T> runIo(
    logger: Logger,
    fields: Map<String, Any?>,
    okFields: (T) -> Map<String, Any?> = { emptyMap() },
    block: () -> T,
): IoResult<T> =
    withContext(Dispatchers.IO) {
        val start = System.nanoTime()
        val result: IoResult<T> =
            try {
                IoResult.Ok(block())
            } catch (e: IOException) {
                e.toErr()
            } catch (e: UncheckedIOException) {
                (e.cause ?: IOException(e)).toErr()
            } catch (e: InvalidPathException) {
                e.toErr()
            } catch (e: SecurityException) {
                e.toErr()
            }
        val ms = (System.nanoTime() - start) / NANOS_PER_MS
        when (result) {
            is IoResult.Ok -> logger.log(LogLevel.Debug, "io", fields + okFields(result.value) + mapOf("ok" to true, "dur_ms" to ms))
            is IoResult.Err ->
                logger.log(
                    LogLevel.Warn,
                    "io",
                    fields + mapOf("ok" to false, "error" to result.error, "detail" to result.detail, "dur_ms" to ms),
                )
        }
        result
    }

private fun Exception.toErr(): IoResult.Err {
    val error =
        when {
            this is NoSuchFileException -> IoError.NotFound
            message.orEmpty().contains("No space left", ignoreCase = true) -> IoError.NoSpace
            else -> IoError.Io
        }
    return IoResult.Err(error, "${javaClass.simpleName}: ${message.orEmpty()}")
}
