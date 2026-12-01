package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.FakeHttp
import io.github.gloriouslegacy.ytdownloader.fakes.FakeMediaSaver
import io.github.gloriouslegacy.ytdownloader.fakes.FakeRunner
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTextStore
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTools
import io.github.gloriouslegacy.ytdownloader.fakes.FakeWorkDir
import io.github.gloriouslegacy.ytdownloader.fakes.FixedClock
import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.Tools
import io.github.gloriouslegacy.ytdownloader.rules.ToolSources
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class YtDlpUpdaterTest {
    private val clock = FixedClock(Instant.parse("2026-12-01T00:00:00Z"))
    private val logger = RecordingLogger()
    private val http =
        FakeHttp(
            json = mutableMapOf(ToolSources.YTDLP_LATEST_RELEASE to IoResult.Ok("""{"tag_name":"$LATEST","name":"yt-dlp $LATEST"}""")),
            files = mutableMapOf(ToolSources.ytDlpDownload(LATEST) to IoResult.Ok(3_000_000L)),
            text = mutableMapOf(ToolSources.ytDlpSums(LATEST) to IoResult.Ok(SUMS)),
        )

    // staged 는 한 번이라도 받은 뒤에만 있다.
    private val fakeTools =
        FakeTools(
            prepareResult = IoResult.Ok(ALL_TOOLS),
            installResult = IoResult.Ok(LATEST),
            sha256Result = IoResult.Ok(HASH),
            exists = { path -> http.downloads.any { it.second == path } },
        )
    private val tools = ToolsService(fakeTools, clock, logger)
    private val settings = SettingsService(FakeTextStore(), clock, logger)
    private val ports = Ports(FakeRunner(), fakeTools, http, FakeTextStore(), FakeWorkDir(), FakeMediaSaver(), clock, logger)
    private val updater = YtDlpUpdater(tools, ports, settings, STAGED)

    private fun ready(test: suspend TestScope.() -> Unit) =
        runTest {
            settings.load()
            tools.prepare()
            test()
        }

    private fun lastCheck() = settings.settings.value.ytdlpLastCheck

    private fun ytDlp() =
        tools.versions.value
            ?.versions
            ?.get(ToolId.YtDlp)

    @Test
    fun newerReleaseIsInstalledAndCheckTimeSaved() =
        ready {
            val gate = FakeGate()
            assertEquals(UpdateResult.Updated(LATEST), updater.updateNow(gate))
            assertEquals(listOf(ToolSources.ytDlpDownload(LATEST) to STAGED), http.downloads)
            assertEquals(listOf(STAGED), fakeTools.installed)
            assertEquals(listOf("start:true", "end"), gate.calls)
            assertEquals(LATEST, ytDlp())
            assertEquals(ToolsState.Ready, tools.state.value)
            assertEquals(clock.now.toEpochMilli(), lastCheck())
        }

    @Test
    fun upToDateSavesCheckTimeWithoutDownload() =
        ready {
            http.json[ToolSources.YTDLP_LATEST_RELEASE] = IoResult.Ok("""{"tag_name":"2026.10.01"}""")
            assertEquals(UpdateResult.UpToDate, updater.updateNow(FakeGate()))
            assertTrue(http.downloads.isEmpty())
            assertEquals(clock.now.toEpochMilli(), lastCheck())
        }

    @Test
    fun t2_1_verifyFailureKeepsExistingYtDlp() =
        ready {
            fakeTools.installResult = IoResult.Err(IoError.VersionCheck, "exit 1")
            assertEquals(UpdateResult.Failed(UpdateFailure.Install), updater.updateNow(FakeGate()))
            assertEquals("2026.10.01", ytDlp())
            assertEquals(ToolsState.Ready, tools.state.value)
            assertNull(lastCheck())
            assertFalse(updater.needsNewApp.value)
        }

    @Test
    fun t2_1_repeatedVerifyFailureNeedsNewApp() =
        ready {
            fakeTools.installResult = IoResult.Err(IoError.VersionCheck, "unsupported Python")
            updater.updateNow(FakeGate())
            assertEquals(UpdateResult.Failed(UpdateFailure.NeedsNewApp), updater.updateNow(FakeGate()))
            assertTrue(updater.needsNewApp.value)
            assertEquals("2026.10.01", ytDlp())
        }

    @Test
    fun networkFailureKeepsExistingAndDoesNotSaveTime() =
        ready {
            http.json[ToolSources.YTDLP_LATEST_RELEASE] = IoResult.Err(IoError.Network, "offline")
            assertEquals(UpdateResult.Failed(UpdateFailure.Network), updater.autoCheck(FakeGate()))
            assertTrue(fakeTools.installed.isEmpty())
            assertNull(lastCheck())
        }

    @Test
    fun t2_2_autoCheckOnlyAfter24Hours() =
        ready {
            settings.update { it.copy(ytdlpLastCheck = clock.now.toEpochMilli()) }
            clock.advance(Duration.ofHours(23))
            assertEquals(UpdateResult.NotDue, updater.autoCheck(FakeGate()))
            assertTrue(http.requests.isEmpty())

            clock.advance(Duration.ofHours(2))
            assertEquals(UpdateResult.Updated(LATEST), updater.autoCheck(FakeGate()))
            assertEquals(listOf(ToolSources.YTDLP_LATEST_RELEASE, ToolSources.ytDlpSums(LATEST)), http.requests)
        }

    @Test
    fun t2_3_busyQueueDeniesReplacement() =
        ready {
            val gate = FakeGate(allow = false)
            assertEquals(UpdateResult.Denied, updater.autoCheck(gate))
            assertEquals(listOf("start:false"), gate.calls)
            assertTrue(fakeTools.installed.isEmpty())
            assertEquals("2026.10.01", ytDlp())
            assertEquals(ToolsState.Ready, tools.state.value)
        }

    @Test
    fun t2_4_deniedReplacementDoesNotSaveCheckTime() =
        ready {
            updater.autoCheck(FakeGate(allow = false))
            assertNull(lastCheck())
            assertEquals(UpdateResult.Updated(LATEST), updater.autoCheck(FakeGate()))
        }

    @Test
    fun deniedKeepsStagedAndInstallsOnDrained() =
        ready {
            assertNull(updater.installPending(FakeGate()))
            assertEquals(UpdateResult.Denied, updater.autoCheck(FakeGate(allow = false)))
            assertEquals(UpdateResult.Denied, updater.installPending(FakeGate(allow = false)))
            assertTrue(fakeTools.installed.isEmpty())
            assertNull(lastCheck())

            // 재시작: 같은 해시의 staged 가 있으면 다시 받지 않는다.
            val restarted = YtDlpUpdater(tools, ports, settings, STAGED)
            assertEquals(UpdateResult.Denied, restarted.autoCheck(FakeGate(allow = false)))
            assertEquals(1, http.downloads.size)

            val gate = FakeGate()
            assertEquals(UpdateResult.Updated(LATEST), restarted.installPending(gate))
            assertEquals(listOf("start:true", "end"), gate.calls)
            assertEquals(listOf(STAGED), fakeTools.installed)
            assertEquals(clock.now.toEpochMilli(), lastCheck())
            assertNull(restarted.installPending(FakeGate()))
        }

    @Test
    fun pendingNotInstalledAfterFailedNewerDownload() =
        ready {
            http.text[ToolSources.ytDlpSums(NEWER)] = IoResult.Ok("${"c".repeat(64)}  yt-dlp\n")
            // 해시 불일치(받았지만 SUMS 와 다름) · 네트워크 실패(받기 실패) 둘 다 staged 를 믿을 수 없다.
            for ((download, reason) in listOf(IoResult.Ok(3_000_000L) to UpdateFailure.Checksum, NOT_FOUND to UpdateFailure.Network)) {
                http.json[ToolSources.YTDLP_LATEST_RELEASE] = IoResult.Ok("""{"tag_name":"$LATEST"}""")
                assertEquals(UpdateResult.Denied, updater.updateNow(FakeGate(allow = false)))
                http.json[ToolSources.YTDLP_LATEST_RELEASE] = IoResult.Ok("""{"tag_name":"$NEWER"}""")
                http.files[ToolSources.ytDlpDownload(NEWER)] = download
                assertEquals(UpdateResult.Failed(reason), updater.updateNow(FakeGate()))
                assertNull(updater.installPending(FakeGate()))
            }
            assertTrue(fakeTools.installed.isEmpty())
        }

    @Test
    fun pendingSkippedWhenCurrentIsNotOlder() =
        ready {
            assertEquals(UpdateResult.Denied, updater.autoCheck(FakeGate(allow = false)))
            fakeTools.prepareResult = IoResult.Ok(ToolVersions(ALL_TOOLS.versions + (ToolId.YtDlp to NEWER)))
            assertTrue(tools.reset(FakeGate()))
            val gate = FakeGate()
            assertNull(updater.installPending(gate))
            assertTrue(gate.calls.isEmpty())
            assertTrue(fakeTools.installed.isEmpty())
            assertEquals(NEWER, ytDlp())
        }

    private fun assertKeptWithoutInstall(
        expected: UpdateFailure,
        gate: FakeGate,
    ) {
        assertTrue(fakeTools.installed.isEmpty())
        assertTrue(gate.calls.isEmpty())
        assertEquals("2026.10.01", ytDlp())
        assertNull(lastCheck())
        assertEquals(expected, logger.entries.last().fields["reason"])
    }

    @Test
    fun t2_1_checksumMismatchKeepsExistingYtDlp() =
        ready {
            fakeTools.sha256Result = IoResult.Ok("f".repeat(64))
            val gate = FakeGate()
            assertEquals(UpdateResult.Failed(UpdateFailure.Checksum), updater.updateNow(gate))
            assertEquals(listOf(ToolSources.ytDlpDownload(LATEST) to STAGED), http.downloads)
            assertKeptWithoutInstall(UpdateFailure.Checksum, gate)
        }

    @Test
    fun t2_1_missingSumsSkipsDownloadAndKeepsExisting() =
        ready {
            http.text.clear()
            val gate = FakeGate()
            assertEquals(UpdateResult.Failed(UpdateFailure.Network), updater.updateNow(gate))
            assertTrue(http.downloads.isEmpty())
            assertKeptWithoutInstall(UpdateFailure.Network, gate)
        }

    @Test
    fun t2_1_sumsWithoutEntryOrMalformedKeepsExisting() =
        ready {
            for (bad in listOf("${"a".repeat(64)}  yt-dlp.exe", "$HASH  yt-dlp\nnot a sums line")) {
                http.text[ToolSources.ytDlpSums(LATEST)] = IoResult.Ok(bad)
                val gate = FakeGate()
                assertEquals(UpdateResult.Failed(UpdateFailure.Checksum), updater.updateNow(gate))
                assertKeptWithoutInstall(UpdateFailure.Checksum, gate)
            }
            assertTrue(http.downloads.isEmpty())
        }

    @Test
    fun t2_1_hashErrorKeepsExisting() =
        ready {
            fakeTools.sha256Result = IoResult.Err(IoError.NotFound, "staged missing")
            val gate = FakeGate()
            assertEquals(UpdateResult.Failed(UpdateFailure.Install), updater.updateNow(gate))
            assertKeptWithoutInstall(UpdateFailure.Install, gate)
        }

    @Test
    fun t2_1_malformedTagIsBadReleaseWithoutDownload() =
        ready {
            for (bad in listOf("2026.11.20/../../../evil", "2026.11.20?x", "v2026.11.20", "2026.11.20.", "9999.99.99/x", " ")) {
                http.json[ToolSources.YTDLP_LATEST_RELEASE] = IoResult.Ok("""{"tag_name":"$bad"}""")
                val gate = FakeGate()
                assertEquals(bad, UpdateResult.Failed(UpdateFailure.BadRelease), updater.updateNow(gate))
                assertKeptWithoutInstall(UpdateFailure.BadRelease, gate)
            }
            assertEquals(listOf(ToolSources.YTDLP_LATEST_RELEASE), http.requests.distinct())
            assertTrue(http.downloads.isEmpty())
        }

    @Test
    fun ytDlpTagFormat() {
        for (ok in listOf("2026.11.20", "2026.11.20.123456789")) assertTrue(ok, ToolSources.isYtDlpTag(ok))
        for (bad in listOf("", "2024.01.01/../../../evil", "2024.01.01?x", "v2024.01.01", "2024.1.01", "2024.01.01.1234567890")) {
            assertFalse(bad, ToolSources.isYtDlpTag(bad))
        }
    }

    @Test
    fun sha256ForParsesSumsStrictly() {
        assertEquals(HASH, ToolSources.sha256For(SUMS, "yt-dlp"))
        assertEquals(HASH, ToolSources.sha256For("${HASH.uppercase()} *yt-dlp\r\n", "yt-dlp"))
        assertNull(ToolSources.sha256For("$HASH yt-dlp", "yt-dlp")) // 구분자 한 칸만
        assertNull(ToolSources.sha256For("${HASH.dropLast(1)}  yt-dlp", "yt-dlp"))
        assertNull(ToolSources.sha256For("$HASH  yt-dlp\n${"b".repeat(64)}  yt-dlp", "yt-dlp"))
        assertNull(ToolSources.sha256For(SUMS + "\n".repeat(ToolSources.SUMS_MAX_BYTES), "yt-dlp"))
        assertNull(ToolSources.sha256For("", "yt-dlp"))
    }

    @Test
    fun cancelDuringInstallStillEndsGate() =
        runTest {
            val hanging =
                object : Tools by fakeTools {
                    override suspend fun installYtDlp(staged: String): IoResult<String> = awaitCancellation()
                }
            val hangingTools = ToolsService(hanging, clock, logger).also { it.prepare() }
            settings.load()
            val gate = SuspendingEndGate()
            val job = launch { YtDlpUpdater(hangingTools, ports, settings, STAGED).updateNow(gate) }
            runCurrent()
            assertEquals(listOf("start"), gate.calls)
            job.cancelAndJoin()
            assertEquals(listOf("start", "end"), gate.calls)
            assertEquals(ToolsState.Ready, hangingTools.state.value)
        }

    /** end() 가 중단 지점을 지나는 게이트: 취소된 코루틴에서 NonCancellable 없이 부르면 "end" 를 기록하지 못한다. */
    private class SuspendingEndGate : ToolGate {
        val calls = mutableListOf<String>()

        override suspend fun start(): Boolean = true.also { calls += "start" }

        override suspend fun end() {
            yield()
            calls += "end"
        }
    }

    private companion object {
        const val LATEST = "2026.11.20"
        const val NEWER = "2026.11.30"
        const val STAGED = "/files/yt-dlp.staged"
        val NOT_FOUND = IoResult.Err(IoError.HttpStatus, "404")
        val HASH = "0123456789abcdef".repeat(4)
        val SUMS = "${"a".repeat(64)}  yt-dlp.exe\n${HASH.uppercase()}  yt-dlp\n${"b".repeat(64)}  yt-dlp_linux\n"
    }
}
