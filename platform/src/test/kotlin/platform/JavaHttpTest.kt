package io.github.gloriouslegacy.ytdownloader.platform

import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files

// 네트워크 접속 없이 검사: 타임아웃·UA 설정, URL 정책, 본문 상한, 거부 경로의 IoResult.
class JavaHttpTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val levels = mutableListOf<LogLevel>()
    private val logger =
        object : Logger {
            override fun log(
                level: LogLevel,
                event: String,
                fields: Map<String, Any?>,
            ) {
                levels += level
            }
        }

    private val http by lazy { JavaHttp("ytDownloaderAndroid/1.2.3", tmp.root.path, logger) }

    private fun rejected(url: String): IoError = assertThrows(HttpFailure::class.java) { JavaHttp.checkUrl(url) }.error

    @Test
    fun connectionUsesD2TimeoutsAndUserAgent() {
        val meta = http.open("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest", JavaHttp.META_READ_TIMEOUT_MS)
        assertEquals(10_000, meta.connectTimeout)
        assertEquals(15_000, meta.readTimeout)
        assertEquals("ytDownloaderAndroid/1.2.3", meta.getRequestProperty("User-Agent"))
        assertFalse(meta.instanceFollowRedirects)
        assertEquals(30_000, http.open("https://github.com/x", JavaHttp.DOWNLOAD_IDLE_TIMEOUT_MS).readTimeout)
    }

    @Test
    fun allowsGithubReleaseHostsOverHttps() {
        listOf(
            "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest",
            "https://github.com/yt-dlp/yt-dlp/releases/download/2026.11.23/yt-dlp",
            "https://objects.githubusercontent.com/a?b=c",
            "https://release-assets.githubusercontent.com/a",
            "HTTPS://GITHUB.COM:443/a",
        ).forEach { assertEquals(it, JavaHttp.checkUrl(it)) }
    }

    @Test
    fun rejectsOtherSchemesHostsPortsAndUserinfo() {
        listOf(
            "http://github.com/a",
            "ftp://github.com/a",
            "file:///etc/passwd",
            "https://example.com/a",
            "https://api.github.com.evil.example/a",
            "https://evil.example/github.com",
            "https://github.com:8443/a",
            "https://user@github.com/a",
            "not a url",
        ).forEach { assertEquals(it, IoError.Io, rejected(it)) }
    }

    @Test
    fun redirectsAreCheckedAgain() {
        assertEquals(
            "https://github.com/yt-dlp/yt-dlp/releases/download/x/yt-dlp",
            JavaHttp.redirectTarget("https://github.com/yt-dlp/yt-dlp/releases/latest", "/yt-dlp/yt-dlp/releases/download/x/yt-dlp"),
        )
        val toHttp = assertThrows(HttpFailure::class.java) { JavaHttp.redirectTarget("https://github.com/a", "http://github.com/a") }
        assertEquals(IoError.Io, toHttp.error)
        val toOther = assertThrows(HttpFailure::class.java) { JavaHttp.redirectTarget("https://github.com/a", "https://evil.example/a") }
        assertEquals(IoError.Io, toOther.error)
        val none = assertThrows(HttpFailure::class.java) { JavaHttp.redirectTarget("https://github.com/a", null) }
        assertEquals(IoError.Network, none.error)
    }

    @Test
    fun readCappedStopsOverLimit() {
        val body = ByteArray(100) { it.toByte() }
        assertArrayEquals(body, JavaHttp.readCapped(body.inputStream(), 100))
        val over = assertThrows(HttpFailure::class.java) { JavaHttp.readCapped(body.inputStream(), 99) }
        assertEquals(IoError.Io, over.error)
    }

    @Test
    fun rejectedUrlIsErrWithoutConnecting() =
        runBlocking {
            assertEquals(IoError.Io, (http.getText("http://github.com/a", 10) as IoResult.Err).error)
            assertEquals(IoError.Io, (http.getJson("https://example.com/a") as IoResult.Err).error)
            val dest = File(tmp.root, "yt-dlp")
            assertEquals(IoError.Io, (http.download("https://evil.example/yt-dlp", dest.path) as IoResult.Err).error)
            assertFalse(dest.exists())
            assertEquals(listOf(LogLevel.Warn, LogLevel.Warn, LogLevel.Warn), levels)
        }

    @Test
    fun destOutsideRootOrLinkIsRejected() {
        val root = tmp.newFolder("files")
        val outside = tmp.newFile("outside")
        val link = File(root, "link").toPath()
        Files.createSymbolicLink(link, outside.toPath())
        val dirLink = File(root, "dir").toPath()
        Files.createSymbolicLink(dirLink, tmp.root.toPath())
        val dangling = File(root, "dangling").toPath()
        Files.createSymbolicLink(dangling, File(tmp.root, "missing").toPath())
        assertEquals(File(root, "yt-dlp").toPath(), JavaHttp.checkDest(root.path, "${root.path}/yt-dlp"))
        listOf(
            outside.path,
            "${root.path}/../outside",
            root.path,
            "${root.path}/a\u0000b",
            link.toString(),
            "$dirLink/outside",
            dangling.toString(),
        ).forEach {
            val e = assertThrows(it, HttpFailure::class.java) { JavaHttp.checkDest(root.path, it) }
            assertEquals(IoError.Io, e.error)
        }
    }

    @Test
    fun destIsCheckedBeforeUrlAndConnection() =
        runBlocking {
            val details = mutableListOf<Any?>()
            val capture =
                object : Logger {
                    override fun log(
                        level: LogLevel,
                        event: String,
                        fields: Map<String, Any?>,
                    ) {
                        details += fields["detail"]
                    }
                }
            val outside = File(tmp.newFolder("other"), "yt-dlp")
            val err = JavaHttp("ua", tmp.newFolder("files").path, capture).download("https://evil.example/a", outside.path)
            assertEquals(IoError.Io, (err as IoResult.Err).error)
            assertTrue(err.detail, err.detail.contains("rejected dest"))
            assertEquals(1, details.size)
            assertFalse(outside.exists())
        }

    @Test
    fun receiveMovesPartIntoPlaceOnSuccess() {
        val target = File(tmp.root, "yt-dlp")
        target.writeText("old")
        val body = ByteArray(10) { it.toByte() }
        assertEquals(10L, JavaHttp.receive(target.toPath(), 10) { body.inputStream() })
        assertArrayEquals(body, target.readBytes())
        assertFalse(File(tmp.root, "yt-dlp.part").exists())
    }

    @Test
    fun receiveOverLimitOrOpenFailureKeepsExistingDest() {
        val target = File(tmp.root, "yt-dlp")
        target.writeText("old")
        val over = assertThrows(HttpFailure::class.java) { JavaHttp.receive(target.toPath(), 9) { ByteArray(10).inputStream() } }
        assertEquals(IoError.Io, over.error)
        assertThrows(IOException::class.java) { JavaHttp.receive(target.toPath(), 10) { throw IOException("open") } }
        assertEquals("old", target.readText())
        assertFalse(File(tmp.root, "yt-dlp.part").exists())
    }
}
