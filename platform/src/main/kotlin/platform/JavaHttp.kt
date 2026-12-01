package io.github.gloriouslegacy.ytdownloader.platform

import io.github.gloriouslegacy.ytdownloader.port.Http
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.UncheckedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection

private const val NANOS_PER_MS = 1_000_000L
private const val BUFFER_BYTES = 64 * 1024
private const val HTTPS_PORT = 443
private val REDIRECTS = setOf(301, 302, 303, 307, 308)
private val SUCCESS = HttpURLConnection.HTTP_OK until HttpURLConnection.HTTP_MULT_CHOICE

/** 정책 거부·상한 초과처럼 분류가 정해진 실패. */
internal class HttpFailure(
    val error: IoError,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Http(F2·F12·D2): HttpsURLConnection, 연결 10초·메타 읽기 15초·받기 30초 무수신(전체 상한 없음), 재시도 없음.
 * https + GitHub 릴리스 호스트만 허용하고 리다이렉트는 직접 따라가며 매 홉을 다시 검사한다.
 *
 * @param userAgent `ytDownloaderAndroid/<ver>`.
 * @param writeRoot download dest 를 허용하는 루트(filesDir).
 */
internal class JavaHttp(
    private val userAgent: String,
    private val writeRoot: String,
    private val logger: Logger,
) : Http {
    private val seq = AtomicInteger()

    override suspend fun getJson(url: String): IoResult<String> = text("getJson", url, JSON_MAX_BYTES)

    override suspend fun getText(
        url: String,
        maxBytes: Int,
    ): IoResult<String> = text("getText", url, maxBytes)

    /** dest(writeRoot 아래만, 연결 전 검사)에 받는다. 실패해도 기존 dest 는 그대로다. */
    override suspend fun download(
        url: String,
        dest: String,
    ): IoResult<Long> =
        request("download", url, DOWNLOAD_IDLE_TIMEOUT_MS, { it }) {
            checkDest(writeRoot, dest).let { target -> { conn -> receive(target, DOWNLOAD_MAX_BYTES) { conn.inputStream } } }
        }

    private suspend fun text(
        action: String,
        url: String,
        maxBytes: Int,
    ): IoResult<String> =
        request(action, url, META_READ_TIMEOUT_MS, { it.length.toLong() }) {
            { conn -> String(conn.inputStream.use { readCapped(it, maxBytes) }, Charsets.UTF_8) }
        }

    /** prepare(연결 전, read 를 돌려줌)·열기·리다이렉트·상태 확인 뒤 read. 실패는 IoResult.Err 로 번역하고 요청마다 한 줄 로그. */
    private suspend fun <T> request(
        action: String,
        url: String,
        readTimeoutMs: Int,
        bytes: (T) -> Long,
        prepare: () -> (HttpsURLConnection) -> T,
    ): IoResult<T> =
        withContext(Dispatchers.IO) {
            val fields = mutableMapOf<String, Any?>("op" to "http-${seq.incrementAndGet()}", "action" to action)
            val start = System.nanoTime()
            val result: IoResult<T> =
                try {
                    val read = prepare()
                    val conn = openFollowing(url, readTimeoutMs)
                    try {
                        val status = conn.responseCode
                        fields["host"] = conn.url.host
                        fields["status"] = status
                        fields["ratelimit_remaining"] = conn.getHeaderField("X-RateLimit-Remaining")
                        if (status !in SUCCESS) throw HttpFailure(IoError.HttpStatus, "status=$status")
                        IoResult.Ok(read(conn)).also { fields["bytes"] = bytes(it.value) }
                    } finally {
                        conn.disconnect()
                    }
                } catch (e: IOException) {
                    e.toHttpErr()
                } catch (e: UncheckedIOException) {
                    (e.cause ?: IOException(e)).toHttpErr()
                } catch (e: InvalidPathException) {
                    e.toIoErr()
                } catch (e: SecurityException) {
                    e.toIoErr()
                }
            fields["ms"] = (System.nanoTime() - start) / NANOS_PER_MS
            when (result) {
                is IoResult.Ok -> logger.log(LogLevel.Debug, "http", fields + ("ok" to true))
                is IoResult.Err ->
                    logger.log(LogLevel.Warn, "http", fields + mapOf("ok" to false, "error" to result.error, "detail" to result.detail))
            }
            result
        }

    /** 리다이렉트(3xx + Location)를 MAX_REDIRECTS 번까지 따라간다. 홉마다 checkUrl. */
    private fun openFollowing(
        url: String,
        readTimeoutMs: Int,
    ): HttpsURLConnection {
        var current = checkUrl(url)
        repeat(MAX_REDIRECTS + 1) {
            val conn = open(current, readTimeoutMs)
            val code =
                try {
                    conn.responseCode
                } catch (e: IOException) {
                    conn.disconnect()
                    throw e
                }
            if (code !in REDIRECTS) return conn
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            current = redirectTarget(current, location)
        }
        throw HttpFailure(IoError.Network, "too many redirects")
    }

    /** 연결 전 설정까지만(네트워크 접속 없음). url 은 checkUrl 을 통과한 https 라 HttpsURLConnection 이다. */
    internal fun open(
        url: String,
        readTimeoutMs: Int,
    ): HttpsURLConnection =
        (URL(url).openConnection() as HttpsURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = readTimeoutMs
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("User-Agent", userAgent)
        }

    internal companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val META_READ_TIMEOUT_MS = 15_000
        const val DOWNLOAD_IDLE_TIMEOUT_MS = 30_000
        const val MAX_REDIRECTS = 5

        /** 릴리스 JSON 크기 상한(실제 latest 응답은 수십 KiB). */
        const val JSON_MAX_BYTES = 1024 * 1024

        /** download 크기 상한(yt-dlp 단일 파일은 수십 MiB 이하). */
        const val DOWNLOAD_MAX_BYTES = 64L * 1024 * 1024

        /** GitHub API·릴리스 페이지와 릴리스 파일 리다이렉트 대상. */
        val ALLOWED_HOSTS =
            setOf(
                "api.github.com",
                "github.com",
                "objects.githubusercontent.com",
                "release-assets.githubusercontent.com",
            )

        /** https·기본 포트·userinfo 없음·허용 호스트만 통과(그대로 돌려줌). 아니면 HttpFailure(Io). */
        fun checkUrl(url: String): String {
            val uri =
                try {
                    URI(url)
                } catch (e: URISyntaxException) {
                    throw HttpFailure(IoError.Io, "bad url: ${e.reason}", e)
                }
            val host = uri.host?.lowercase(Locale.ROOT)
            val reason =
                when {
                    !"https".equals(uri.scheme, ignoreCase = true) -> "scheme=${uri.scheme}"
                    uri.rawUserInfo != null -> "userinfo"
                    uri.port != -1 && uri.port != HTTPS_PORT -> "port=${uri.port}"
                    host !in ALLOWED_HOSTS -> "host=${uri.host}"
                    URL(url).host.lowercase(Locale.ROOT) != host -> "host mismatch"
                    else -> return url
                }
            throw HttpFailure(IoError.Io, "rejected url $reason")
        }

        /** dest 가 root 안(정규화·canonical 일치)이고 NUL·링크가 없으면 그 Path. 아니면 HttpFailure(Io). */
        fun checkDest(
            root: String,
            dest: String,
        ): Path {
            val base = File(root).absoluteFile.normalize()
            val file = File(dest).absoluteFile.normalize()
            val rel = if ('\u0000' in dest) null else file.relativeToOrNull(base)
            val reason =
                when {
                    rel == null || rel.path.isEmpty() || rel.startsWith("..") -> "outside root"
                    Files.isSymbolicLink(file.toPath()) || File(base.canonicalFile, rel.path) != file.canonicalFile -> "link"
                    else -> return file.toPath()
                }
            throw HttpFailure(IoError.Io, "rejected dest $reason")
        }

        /** `<target>.part` 에 maxBytes 까지 받고 성공하면 target 으로 원자 이동. 실패하면 .part 만 지운다(기존 target 보존). */
        fun receive(
            target: Path,
            maxBytes: Long,
            open: () -> InputStream,
        ): Long {
            val part = target.resolveSibling("${target.fileName}.part")
            var ok = false
            try {
                Files.deleteIfExists(part)
                val n = open().use { input -> Files.newOutputStream(part, CREATE_NEW, WRITE).use { copyCapped(input, it, maxBytes) } }
                Files.move(part, target, ATOMIC_MOVE, REPLACE_EXISTING)
                ok = true
                return n
            } finally {
                if (!ok) part.toFile().delete()
            }
        }

        /** Location 을 current 기준으로 풀고 checkUrl. Location 이 없으면 HttpFailure(Network). */
        fun redirectTarget(
            current: String,
            location: String?,
        ): String {
            if (location == null) throw HttpFailure(IoError.Network, "redirect without location")
            return checkUrl(URL(URL(current), location).toString())
        }

        /** maxBytes 를 넘는 순간 더 읽지 않고 HttpFailure(Io). */
        fun readCapped(
            input: InputStream,
            maxBytes: Int,
        ): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(BUFFER_BYTES)
            while (true) {
                val n = input.read(buf)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > maxBytes) throw HttpFailure(IoError.Io, "body over $maxBytes bytes")
                out.write(buf, 0, n)
            }
        }
    }
}

private fun IOException.toHttpErr(): IoResult.Err {
    val error =
        when {
            this is HttpFailure -> error
            this is SocketTimeoutException -> IoError.Timeout
            message.orEmpty().contains("No space left", ignoreCase = true) -> IoError.NoSpace
            this is FileNotFoundException || this is FileSystemException -> IoError.Io
            else -> IoError.Network
        }
    return IoResult.Err(error, "${javaClass.simpleName}: ${message.orEmpty()}")
}

private fun RuntimeException.toIoErr(): IoResult.Err = IoResult.Err(IoError.Io, "${javaClass.simpleName}: ${message.orEmpty()}")

/** maxBytes 를 넘는 순간 더 쓰지 않고 HttpFailure(Io). */
private fun copyCapped(
    input: InputStream,
    out: OutputStream,
    maxBytes: Long,
): Long {
    val buf = ByteArray(BUFFER_BYTES)
    var total = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) return total
        if (total + n > maxBytes) throw HttpFailure(IoError.Io, "body over $maxBytes bytes")
        out.write(buf, 0, n)
        total += n
    }
}
