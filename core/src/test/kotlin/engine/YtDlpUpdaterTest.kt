package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.FakeHttp
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTextStore
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTools
import io.github.gloriouslegacy.ytdownloader.fakes.FixedClock
import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.rules.ToolSources
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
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
    private val fakeTools = FakeTools(prepareResult = IoResult.Ok(ALL_TOOLS), installResult = IoResult.Ok(LATEST))
    private val http =
        FakeHttp(
            json = mutableMapOf(ToolSources.YTDLP_LATEST_RELEASE to IoResult.Ok("""{"tag_name":"$LATEST","name":"yt-dlp $LATEST"}""")),
            files = mutableMapOf(ToolSources.ytDlpDownload(LATEST) to IoResult.Ok(3_000_000L)),
        )
    private val tools = ToolsService(fakeTools, clock, logger)
    private val settings = SettingsService(FakeTextStore(), clock, logger)
    private val updater = YtDlpUpdater(tools, http, settings, clock, logger, STAGED)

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
            assertEquals(listOf(ToolSources.YTDLP_LATEST_RELEASE), http.requests)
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

    private companion object {
        const val LATEST = "2026.11.20"
        const val STAGED = "/files/yt-dlp.staged"
    }
}
