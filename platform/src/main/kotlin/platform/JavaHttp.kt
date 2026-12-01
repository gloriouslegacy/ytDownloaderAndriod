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
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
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
 */
internal class JavaHttp(
    private val userAgent: String,
    private val logger: Logger,
) : Http {
    private val seq = AtomicInteger()

    override suspend fun getJson(url: String): IoResult<String> = text("getJson", url, JSON_MAX_BYTES)

    override suspend fun getText(
        url: String,
        maxBytes: Int,
    ): IoResult<String> = text("getText", url, maxBytes)

    /** dest 에 받는다. 실패하면 받던 dest 를 지운다. */
    override suspend fun download(
        url: String,
        dest: String,
    ): IoResult<Long> =
        request("download", url, DOWNLOAD_IDLE_TIMEOUT_MS, { it }) { conn ->
            val file = File(dest)
            try {
                conn.inputStream.use { input -> FileOutputStream(file).use { input.copyTo(it, BUFFER_BYTES) } }
            } catch (e: IOException) {
                file.delete()
                throw e
            }
        }

    private suspend fun text(
        action: String,
        url: String,
        maxBytes: Int,
    ): IoResult<String> =
        request(action, url, META_READ_TIMEOUT_MS, { it.length.toLong() }) { conn ->
            String(conn.inputStream.use { readCapped(it, maxBytes) }, Charsets.UTF_8)
        }

    /** 열기·리다이렉트·상태 확인 뒤 read. IOException 은 IoResult.Err 로 번역하고 요청마다 한 줄 로그. */
    private suspend fun <T> request(
        action: String,
        url: String,
        readTimeoutMs: Int,
        bytes: (T) -> Long,
        read: (HttpsURLConnection) -> T,
    ): IoResult<T> =
        withContext(Dispatchers.IO) {
            val fields = mutableMapOf<String, Any?>("op" to "http-${seq.incrementAndGet()}", "action" to action)
            val start = System.nanoTime()
            val result: IoResult<T> =
                try {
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
            val reason =
                when {
                    !"https".equals(uri.scheme, ignoreCase = true) -> "scheme=${uri.scheme}"
                    uri.rawUserInfo != null -> "userinfo"
                    uri.port != -1 && uri.port != HTTPS_PORT -> "port=${uri.port}"
                    uri.host?.lowercase() !in ALLOWED_HOSTS -> "host=${uri.host}"
                    else -> return url
                }
            throw HttpFailure(IoError.Io, "rejected url $reason")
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
            this is FileNotFoundException -> IoError.Io
            else -> IoError.Network
        }
    return IoResult.Err(error, "${javaClass.simpleName}: ${message.orEmpty()}")
}
