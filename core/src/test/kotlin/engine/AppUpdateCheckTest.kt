package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.FakeHttp
import io.github.gloriouslegacy.ytdownloader.fakes.FixedClock
import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.rules.ReleaseAsset
import io.github.gloriouslegacy.ytdownloader.rules.ToolSources
import io.github.gloriouslegacy.ytdownloader.rules.UpdateAsset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppUpdateCheckTest {
    private val logger = RecordingLogger()
    private val http = FakeHttp()
    private val check = AppUpdateCheck(http, FixedClock(), logger, "1.0.0")

    private fun release(
        tag: String,
        url: String = TAG_PAGE,
    ) {
        http.json[ToolSources.APP_LATEST_RELEASE] = IoResult.Ok("""{"tag_name":"$tag","html_url":"$url"}""")
    }

    @Test
    fun startupNewerReleaseIsPublishedForBanner() =
        runTest {
            release("v1.2.0")
            val expected = AppUpdateResult.NewVersion("v1.2.0", TAG_PAGE)
            assertEquals(expected, check.check(manual = false))
            assertEquals(expected, check.latest.value)
            assertEquals(listOf(ToolSources.APP_LATEST_RELEASE), http.requests)
        }

    @Test
    fun newVersionCarriesParsedAssets() =
        runTest {
            val apk = "${UpdateAsset.DOWNLOAD_PREFIX}v1.2.0/ytDownloader_1.2.0_arm64-v8a.apk"
            http.json[ToolSources.APP_LATEST_RELEASE] =
                IoResult.Ok(
                    """{"tag_name":"v1.2.0","html_url":"$TAG_PAGE","assets":[""" +
                        """{"name":"ytDownloader_1.2.0_arm64-v8a.apk","browser_download_url":"$apk"},{"name":"broken"}]}""",
                )
            val expected = AppUpdateResult.NewVersion("v1.2.0", TAG_PAGE, listOf(ReleaseAsset("ytDownloader_1.2.0_arm64-v8a.apk", apk)))
            assertEquals(expected, check.check(manual = false))
            assertEquals(expected, check.latest.value)
        }

    @Test
    fun manualSameVersionIsUpToDate() =
        runTest {
            release("v1.0.0")
            assertEquals(AppUpdateResult.UpToDate, check.check(manual = true))
            assertEquals(AppUpdateResult.UpToDate, check.latest.value)
        }

    @Test
    fun prereleaseAndNonSemverTagsAreIgnored() =
        runTest {
            for (tag in listOf("v1.3.0-rc.1", "1.3.0+build", "nightly", "v1.3")) {
                release(tag)
                assertEquals(tag, AppUpdateResult.UpToDate, check.check(manual = true))
            }
        }

    // T12.3 실패 시 오류 반환만: 시작 흐름을 막지 않고(예외 없음) 배너 상태를 바꾸지 않는다.
    @Test
    fun startupFailureOnlyReturnsErrorAndLogs() =
        runTest {
            http.json[ToolSources.APP_LATEST_RELEASE] = IoResult.Err(IoError.Network, "offline")
            assertEquals(AppUpdateResult.Failed(AppUpdateFailure.Network), check.check(manual = false))
            assertNull(check.latest.value)
            val entry = logger.entries.single()
            assertEquals(LogLevel.Warn, entry.level)
            assertEquals("app.update", entry.event)
            assertEquals(false, entry.fields["manual"])
        }

    @Test
    fun manualFailureReturnsFailedAndKeepsPreviousBanner() =
        runTest {
            release("v1.2.0")
            val found = check.check(manual = false)
            http.json[ToolSources.APP_LATEST_RELEASE] = IoResult.Err(IoError.Timeout)
            assertEquals(AppUpdateResult.Failed(AppUpdateFailure.Network), check.check(manual = true))
            assertEquals(found, check.latest.value)
        }

    @Test
    fun malformedResponseIsBadRelease() =
        runTest {
            for (body in listOf("not json", """{"name":"x"}""", "[]")) {
                http.json[ToolSources.APP_LATEST_RELEASE] = IoResult.Ok(body)
                assertEquals(body, AppUpdateResult.Failed(AppUpdateFailure.BadRelease), check.check(manual = true))
            }
        }

    @Test
    fun foreignReleaseUrlFallsBackToFixedPage() =
        runTest {
            val foreign =
                listOf(
                    "https://evil.example/releases/tag/v1.2.0",
                    "https://github.com/other/repo/releases/tag/v1.2.0",
                    "${ToolSources.APP_RELEASES_PAGE}/tag/../../x",
                    "${ToolSources.APP_RELEASES_PAGE}evil",
                    "javascript:alert(1)",
                )
            for (url in foreign) {
                release("v1.2.0", url)
                assertEquals(url, AppUpdateResult.NewVersion("v1.2.0", ToolSources.APP_RELEASES_PAGE), check.check(manual = true))
            }
            http.json[ToolSources.APP_LATEST_RELEASE] = IoResult.Ok("""{"tag_name":"v1.2.0"}""")
            assertEquals(AppUpdateResult.NewVersion("v1.2.0", ToolSources.APP_RELEASES_PAGE), check.check(manual = true))
        }

    private companion object {
        const val TAG_PAGE = "${ToolSources.APP_RELEASES_PAGE}/tag/v1.2.0"
    }
}
