package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.FakeTools
import io.github.gloriouslegacy.ytdownloader.fakes.FixedClock
import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.model.ToolFailure
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.Tools
import io.github.gloriouslegacy.ytdownloader.rules.ToolSources
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 큐 게이트 가짜(QueueEngine 대역): allow 가 false 면 거부, 호출 순서를 기록한다. */
internal class FakeGate(
    var allow: Boolean = true,
) : ToolGate {
    val calls = mutableListOf<String>()

    override suspend fun start(): Boolean = allow.also { calls += "start:$it" }

    override suspend fun end() {
        calls += "end"
    }
}

internal val ALL_TOOLS =
    ToolVersions(
        mapOf(ToolId.YtDlp to "2026.10.01", ToolId.Ffmpeg to "7.1", ToolId.Ffprobe to "7.1", ToolId.QuickJs to "2025-04-26"),
    )

class ToolsServiceTest {
    private val tools = FakeTools(prepareResult = IoResult.Ok(ALL_TOOLS))
    private val service = ToolsService(tools, FixedClock(), RecordingLogger())

    @Test
    fun t1_1_notReadyThenPreparedWithFourVersions() =
        runTest {
            assertEquals(ToolsState.NotReady, service.state.value)
            service.prepare()
            assertEquals(ToolsState.Ready, service.state.value)
            assertEquals(ALL_TOOLS, service.versions.value)
            assertEquals(1, tools.prepareCount)
        }

    @Test
    fun t1_1_missingVersionIsVersionCheckFailure() =
        runTest {
            tools.prepareResult = IoResult.Ok(ToolVersions(ALL_TOOLS.versions - ToolId.Ffprobe))
            service.prepare()
            assertEquals(ToolsState.Failed(ToolFailure.VersionCheck), service.state.value)
            assertNull(service.versions.value)
        }

    @Test
    fun t1_2_failureRemovesPartialFilesAndShowsReason() =
        runTest {
            tools.prepareResult = IoResult.Err(IoError.NoSpace, "ENOSPC")
            service.prepare()
            assertEquals(ToolsState.Failed(ToolFailure.NoSpace), service.state.value)
            assertEquals(1, tools.resetCount)
            assertNull(service.versions.value)

            tools.prepareResult = IoResult.Err(IoError.Unpack)
            service.prepare()
            assertEquals(ToolsState.Failed(ToolFailure.Unpack), service.state.value)

            tools.prepareResult = IoResult.Ok(ALL_TOOLS)
            service.prepare()
            assertEquals(ToolsState.Ready, service.state.value)
        }

    @Test
    fun t1_3_alreadyReadyIsNotUnpackedAgain() =
        runTest {
            service.prepare()
            service.prepare()
            assertEquals(1, tools.prepareCount)
            assertEquals(0, tools.resetCount)
        }

    @Test
    fun t1_4_updatedYtDlpKeptOnlyWhenNewerThanApk() {
        assertTrue(ToolSources.keepUpdatedYtDlp(fromUpdate = true, installed = "2026.11.23", apkVersion = "2025.11.12"))
        assertFalse(ToolSources.keepUpdatedYtDlp(fromUpdate = true, installed = "2025.11.12", apkVersion = "2025.11.12"))
        assertFalse(ToolSources.keepUpdatedYtDlp(fromUpdate = true, installed = "2025.10.01", apkVersion = "2025.11.12"))
        assertFalse(ToolSources.keepUpdatedYtDlp(fromUpdate = false, installed = "2026.11.23", apkVersion = "2025.11.12"))
    }

    @Test
    fun resetDeniedWhileQueueBusy() =
        runTest {
            service.prepare()
            val gate = FakeGate(allow = false)
            assertFalse(service.reset(gate))
            assertEquals(listOf("start:false"), gate.calls)
            assertEquals(0, tools.resetCount)
            assertEquals(ToolsState.Ready, service.state.value)
        }

    @Test
    fun resetRemovesAndPreparesAgainUnderGate() =
        runTest {
            service.prepare()
            val gate = FakeGate()
            assertTrue(service.reset(gate))
            assertEquals(listOf("start:true", "end"), gate.calls)
            assertEquals(1, tools.resetCount)
            assertEquals(2, tools.prepareCount)
            assertEquals(ToolsState.Ready, service.state.value)
        }

    @Test
    fun prepareCancelledMidwayReturnsToNotReadyAndRetrySucceeds() =
        runTest {
            val hanging = HangingTools(tools)
            val svc = ToolsService(hanging, FixedClock(), RecordingLogger())
            val job = launch { svc.prepare() }
            yield()
            assertEquals(ToolsState.Preparing, svc.state.value)
            job.cancelAndJoin()
            assertEquals(ToolsState.NotReady, svc.state.value)

            hanging.hang = false
            svc.prepare()
            assertEquals(ToolsState.Ready, svc.state.value)
        }

    @Test
    fun resetCancelledMidwayStillEndsGateAndReturnsToNotReady() =
        runTest {
            val hanging = HangingTools(tools)
            val svc = ToolsService(hanging, FixedClock(), RecordingLogger())
            val gate = SuspendingEndGate()
            val job = launch { svc.reset(gate) }
            yield()
            job.cancelAndJoin()
            assertEquals(listOf("start", "end"), gate.calls)
            assertEquals(ToolsState.NotReady, svc.state.value)
            assertNull(svc.versions.value)
        }
}

/** prepare 가 hang 동안 취소될 때까지 멈추는 Tools(나머지는 FakeTools 위임). */
private class HangingTools(
    private val delegate: FakeTools,
) : Tools by delegate {
    var hang = true

    override suspend fun prepare(): IoResult<ToolVersions> = if (hang) awaitCancellation() else delegate.prepare()
}

/** end 가 중단 지점을 지나는 게이트: 취소된 문맥에서 NonCancellable 없이 부르면 end 가 기록되지 않는다. */
private class SuspendingEndGate : ToolGate {
    val calls = mutableListOf<String>()

    override suspend fun start(): Boolean = true.also { calls += "start" }

    override suspend fun end() {
        yield()
        calls += "end"
    }
}
