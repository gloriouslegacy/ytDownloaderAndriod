package io.github.gloriouslegacy.ytdownloader.platform

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.MediaSaver
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.coroutines.CoroutineContext

private const val COPY_BUFFER_BYTES = 64 * 1024
private const val SELECT_BY_PATH = "${MediaColumns.RELATIVE_PATH}=? AND ${MediaColumns.DISPLAY_NAME}=?"

/**
 * MediaSaver(F6·F8·D2): rel 이 `Movies/` 로 시작하면 Video, `Music/` 이면 Audio 컬렉션(그 밖은 Err).
 * 저장은 IS_PENDING 1 → 복사 → 0, 복사 실패·취소면 만든 행을 지운다. mime 은 호출자(core Placement)가 정한다 —
 * Audio 컬렉션은 webm 을 거부한다(spike S7: mp4 video/mp4, mp3 audio/mpeg, flac audio/flac, m4a audio/mp4, opus audio/ogg, mka audio/x-matroska).
 * 권한 없이 조회하므로 exists·isAlive 는 이 설치가 만든 파일만 본다(F6 허용 한계).
 * 원본은 복사 전에 실제 경로가 workRoot(작업 폴더 루트) 아래이고 링크·NUL 이 아님을 여기서 확인한다(core SaveStep 의 문자열 검사는 링크를 못 봄).
 */
internal class MediaStoreSaver(
    private val resolver: ContentResolver,
    private val workRoot: String,
    private val logger: Logger,
) : MediaSaver {
    override suspend fun exists(
        rel: String,
        name: String,
    ): IoResult<Boolean> =
        runIo(logger, fields("exists")) {
            mediaCall {
                resolver.query(collectionOf(rel), arrayOf(MediaColumns._ID), SELECT_BY_PATH, arrayOf(rel, name), null)?.use {
                    it.moveToFirst()
                } ?: throw IOException("query returned null")
            }
        }

    override suspend fun find(
        rel: String,
        name: String,
    ): IoResult<String?> =
        runIo(logger, fields("find")) {
            mediaCall {
                val collection = collectionOf(rel)
                val cursor =
                    resolver.query(collection, arrayOf(MediaColumns._ID), SELECT_BY_PATH, arrayOf(rel, name), null)
                        ?: throw IOException("query returned null")
                cursor.use { if (it.moveToFirst()) ContentUris.withAppendedId(collection, it.getLong(0)).toString() else null }
            }
        }

    override suspend fun save(
        file: String,
        rel: String,
        name: String,
        mime: String,
    ): IoResult<String> {
        val caller = currentCoroutineContext()
        val result =
            runIo(logger, fields("save") + ("mime" to mime), { mapOf("bytes" to it.second) }) {
                mediaCall { insertAndCopy(file, rel, name, mime, caller) }
            }
        return when (result) {
            is IoResult.Ok -> IoResult.Ok(result.value.first)
            is IoResult.Err -> result
        }
    }

    override suspend fun isAlive(uri: String): IoResult<Boolean> =
        runIo(logger, fields("isAlive")) {
            mediaCall {
                resolver.query(Uri.parse(uri), arrayOf(MediaColumns._ID), null, null, null)?.use {
                    it.moveToFirst()
                } ?: throw IOException("query returned null")
            }
        }

    /** Ok 값은 (uri, 복사 바이트). 게시(IS_PENDING 0) 전에 실패하거나 취소되면 행을 지운다. */
    private fun insertAndCopy(
        file: String,
        rel: String,
        name: String,
        mime: String,
        caller: CoroutineContext,
    ): Pair<String, Long> {
        val values =
            ContentValues().apply {
                put(MediaColumns.RELATIVE_PATH, rel)
                put(MediaColumns.DISPLAY_NAME, name)
                put(MediaColumns.MIME_TYPE, mime)
                put(MediaColumns.IS_PENDING, 1)
            }
        val uri = resolver.insert(collectionOf(rel), values) ?: throw IOException("insert returned null")
        var published = false
        try {
            val bytes = copy(file, uri, caller)
            val rows = resolver.update(uri, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
            if (rows != 1) throw IOException("publish updated $rows rows")
            published = true
            return uri.toString() to bytes
        } finally {
            if (!published) deletePending(uri)
        }
    }

    private fun copy(
        file: String,
        uri: Uri,
        caller: CoroutineContext,
    ): Long =
        Files.newInputStream(checkedSource(file), NOFOLLOW_LINKS).use { input ->
            (resolver.openOutputStream(uri) ?: throw IOException("openOutputStream returned null")).use { pump(input, it, caller) }
        }

    /** 원본의 실제 경로. NUL·링크·workRoot 밖이면 IOException(없으면 NoSuchFileException → NotFound). 행 삽입 뒤라 거부돼도 행은 지워진다. */
    private fun checkedSource(file: String): Path {
        if ('\u0000' in file) throw IOException("source path contains NUL")
        val path = Paths.get(file)
        val real = path.toRealPath()
        if (Files.isSymbolicLink(path) || !real.startsWith(Paths.get(workRoot).toRealPath())) {
            throw IOException("source is a link or outside work root")
        }
        return real
    }

    /** finally 안 정리: 여기서 던지면 원래 실패·취소를 가리므로 결과를 로그로만 남긴다(남은 pending 행은 MediaStore 가 만료 처리). */
    private fun deletePending(uri: Uri) {
        val r = runCatching { resolver.delete(uri, null, null) }
        logger.log(
            if (r.isSuccess) LogLevel.Debug else LogLevel.Warn,
            "io",
            fields("deletePending") + mapOf("ok" to r.isSuccess, "rows" to r.getOrNull(), "detail" to r.exceptionOrNull()?.toString()),
        )
    }

    private fun fields(action: String): Map<String, Any?> = mapOf("op" to "media", "action" to action)
}

private fun collectionOf(rel: String): Uri =
    when {
        rel.startsWith("Movies/") -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        rel.startsWith("Music/") -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else -> throw IOException("unsupported relative path root: ${rel.substringBefore('/')}")
    }

/** 취소는 버퍼마다 호출자 코루틴 상태로 확인한다(CancellationException 은 그대로 올라간다). Ok 값은 복사 바이트. */
private fun pump(
    input: InputStream,
    out: OutputStream,
    caller: CoroutineContext,
): Long {
    val buf = ByteArray(COPY_BUFFER_BYTES)
    var total = 0L
    while (true) {
        caller.ensureActive()
        val n = input.read(buf)
        if (n < 0) return total
        out.write(buf, 0, n)
        total += n
    }
}

/** MediaStore 거부(IllegalArgumentException: 받지 않는 mime·경로 등, spike S7)를 IOException 으로 바꿔 runIo 가 Err 로 내게 한다. */
private inline fun <T> mediaCall(block: () -> T): T =
    try {
        block()
    } catch (e: IllegalArgumentException) {
        throw IOException("${e.javaClass.simpleName}: ${e.message}", e)
    }
