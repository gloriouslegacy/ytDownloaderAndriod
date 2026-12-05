package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.FakeHttp
import io.github.gloriouslegacy.ytdownloader.fakes.FakeMediaSaver
import io.github.gloriouslegacy.ytdownloader.fakes.FakeRunner
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTextStore
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTools
import io.github.gloriouslegacy.ytdownloader.fakes.FakeWorkDir
import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.fakes.Script
import io.github.gloriouslegacy.ytdownloader.fakes.VirtualClock
import io.github.gloriouslegacy.ytdownloader.fakes.entryLine
import io.github.gloriouslegacy.ytdownloader.fakes.fileLine
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.Http
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.Paths
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.TextStore
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.rules.SettingsRules
import io.github.gloriouslegacy.ytdownloader.rules.ToolSources
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import kotlin.test.assertFailsWith

class EngineTest {
    private val journal = mutableListOf<String>()
    private val runner = FakeRunner(journal)
    private val workDir = FakeWorkDir(journal = journal)
    private val store = FakeTextStore()
    private val logger = RecordingLogger()

    /** 기본은 오프라인(모든 요청 404). */
    private val http = FakeHttp()

    // staged 는 한 번이라도 받은 뒤에만 있다.
    private val fakeTools =
        FakeTools(
            prepareResult = IoResult.Ok(ALL_TOOLS),
            installResult = IoResult.Ok(LATEST),
            sha256Result = IoResult.Ok(HASH),
            exists = { path -> http.downloads.any { it.second == path } },
        )
    private var engineScope: CoroutineScope? = null

    @After
    fun cancelEngine() {
        engineScope?.cancel()
    }

    private fun TestScope.engine(
        textStore: TextStore = store,
        log: Logger = logger,
        sameIo: Boolean = false,
        httpPort: Http = http,
    ): Engine {
        val ports = Ports(runner, fakeTools, httpPort, textStore, workDir, FakeMediaSaver(), VirtualClock(testScheduler, NOW), log)
        // 엔진 코루틴은 테스트 스케줄러 위 별도 스코프(끝에 취소). io 는 항목 실행 문맥을 가리려고 같은 스케줄러의 다른 디스패처.
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + Job()).also { engineScope = it }
        return Engine(ports, PATHS, "1.0.0", scope, if (sameIo) dispatcher else StandardTestDispatcher(testScheduler))
    }

    private fun online() {
        http.json[ToolSources.YTDLP_LATEST_RELEASE] = IoResult.Ok("""{"tag_name":"$LATEST"}""")
        http.text[ToolSources.ytDlpSums(LATEST)] = IoResult.Ok("$HASH  yt-dlp\n")
        http.files[ToolSources.ytDlpDownload(LATEST)] = IoResult.Ok(3_000_000L)
    }

    private fun ok(id: Long) =
        Script(
            listOf(
                entryLine("""{"_type":"video","id":"v$id","title":"T$id","ext":"mp4"}"""),
                fileLine("""{"id":"v$id","title":"T$id","ext":"mp4","filepath":"/work/$id/v$id.mp4"}"""),
            ),
        )

    private fun Engine.item(id: Long) = queue.value.items.first { it.id == ItemId(id) }

    private fun lastCheck(engine: Engine) = engine.settings.value.ytdlpLastCheck

    @Test
    fun t10_5_startLoadsThenClearsWorkDirThenPreparesThenAutoChecks() =
        runTest {
            workDir.addPartial(ItemId(7), "v7.mp4.part")
            val engine = engine()
            engine.start()
            advanceUntilIdle()
            assertEquals(1, workDir.deleteAllCount)
            assertTrue(workDir.partials(ItemId(7)).isEmpty())
            val steps = setOf("settings.load", "history.load", "workdir.deleteAll", "tools.prepare", "engine.start", "ytdlp.update")
            assertEquals(
                listOf("settings.load", "history.load", "workdir.deleteAll", "tools.prepare", "engine.start", "ytdlp.update"),
                logger.events().filter { it in steps },
            )
            assertEquals(ToolsState.Ready, engine.tools.value)
        }

    @Test
    fun t10_3_serviceNeededFollowsActiveItemsAndStop() =
        runTest {
            runner.enqueue(Script(hold = true), ok(2))
            val engine = engine()
            val needed = mutableListOf<Boolean>()
            val notes = mutableListOf<NotificationSpec>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { engine.serviceNeeded.toList(needed) }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { engine.notifications.toList(notes) }
            engine.start()
            advanceUntilIdle()
            engine.enqueue("https://youtu.be/u1\nhttps://youtu.be/u2", Origin.App)
            advanceUntilIdle()
            engine.command(QueueInput.StopAll)
            advanceUntilIdle()
            assertEquals(ItemState.Waiting, engine.item(2).state)
            engine.command(QueueInput.Resume)
            advanceUntilIdle()
            assertTrue(engine.item(2).state is ItemState.Done)
            assertEquals(listOf(false, true, false, true, false), needed)
            // 알림 구독이 큐 시작보다 먼저라 큐 종료 이벤트를 놓치지 않는다.
            assertEquals(NotificationSpec.Drained(1, 0), notes.last())
        }

    @Test
    fun f2_firstRunChecksRightAfterToolsReadyAndSavesCheckTime() =
        runTest {
            online()
            val engine = engine()
            engine.start()
            advanceUntilIdle()
            assertEquals(ToolSources.YTDLP_LATEST_RELEASE, http.requests.first { it != ToolSources.APP_LATEST_RELEASE })
            assertEquals(listOf("/files/yt-dlp.staged"), fakeTools.installed)
            assertEquals(
                LATEST,
                engine.toolVersions.value
                    ?.versions
                    ?.get(ToolId.YtDlp),
            )
            assertEquals(NOW.toEpochMilli(), lastCheck(engine))
            assertEquals(ToolsState.Ready, engine.tools.value)
        }

    @Test
    fun f2_deniedUpdateInstallsWhenQueueDrains() =
        runTest {
            // D4: 받는 동안 항목이 진행 중이면 교체 거부, 큐가 비면(Drained) 남긴 staged 로 교체·시각 저장.
            online()
            val downloaded = CompletableDeferred<Unit>()
            val slow =
                object : Http by http {
                    override suspend fun download(
                        url: String,
                        dest: String,
                    ): IoResult<Long> = http.download(url, dest).also { downloaded.await() }
                }
            runner.enqueue(Script(hold = true))
            val engine = engine(httpPort = slow)
            engine.start()
            advanceUntilIdle()
            engine.enqueue("https://youtu.be/u1", Origin.App)
            advanceUntilIdle()
            assertTrue(engine.item(1).state is ItemState.Running)
            downloaded.complete(Unit)
            advanceUntilIdle()
            assertTrue(fakeTools.installed.isEmpty())
            assertNull(lastCheck(engine))
            engine.command(QueueInput.Skip(ItemId(1)))
            advanceUntilIdle()
            assertEquals(listOf("/files/yt-dlp.staged"), fakeTools.installed)
            // 항목 머리줄(F7)의 로그 묶음 대기만큼 가상 시간이 흘렀으므로 교체 시점의 시계 값과 비교한다.
            assertEquals(NOW.toEpochMilli() + testScheduler.currentTime, lastCheck(engine))
        }

    @Test
    fun f2_offlineFirstRunLogsOnlyAndKeepsCheckTimeUnset() =
        runTest {
            val engine = engine()
            engine.start()
            advanceUntilIdle()
            val update = logger.entries.single { it.event == "ytdlp.update" }
            assertEquals(UpdateFailure.Network, update.fields["reason"])
            assertNull(lastCheck(engine))
            assertTrue(store.writes.none { it.first == SettingsService.NAME })
            assertEquals(ToolsState.Ready, engine.tools.value)
        }

    @Test
    fun f2_recentCheckInSavedSettingsSkipsRequest() =
        runTest {
            online()
            val recent = NOW.minus(Duration.ofHours(1)).toEpochMilli()
            store.files[SettingsService.NAME] = SettingsRules.encode(Settings(ytdlpLastCheck = recent))
            val engine = engine()
            engine.start()
            advanceUntilIdle()
            // 앱 확인(F12)만 나가고 yt-dlp 요청은 없다.
            assertEquals(listOf(ToolSources.APP_LATEST_RELEASE), http.requests)
            assertEquals(recent, lastCheck(engine))
        }

    @Test
    fun startChecksAppOnceWithoutBlockingTools() =
        runTest {
            // 앱 확인 응답이 오기 전에도 도구 준비·yt-dlp 자동 확인이 끝나고, 응답이 실패면 결과는 비어 있다.
            val appResponse = CompletableDeferred<IoResult<String>>()
            val slow =
                object : Http by http {
                    override suspend fun getJson(url: String): IoResult<String> {
                        if (url != ToolSources.APP_LATEST_RELEASE) return http.getJson(url)
                        http.requests += url
                        return appResponse.await()
                    }
                }
            val offline = engine(httpPort = slow)
            offline.start()
            offline.start()
            advanceUntilIdle()
            assertEquals(ToolsState.Ready, offline.tools.value)
            assertTrue("ytdlp.update" in logger.events())
            appResponse.complete(IoResult.Err(IoError.Network, "offline"))
            advanceUntilIdle()
            assertNull(offline.appUpdate.latest.value)
            assertEquals(1, http.requests.count { it == ToolSources.APP_LATEST_RELEASE })
            // 성공하면 결과가 engine.appUpdate.latest 에 반영된다(start 1회당 확인 1회).
            engineScope?.cancel()
            http.json[ToolSources.APP_LATEST_RELEASE] = IoResult.Ok("""{"tag_name":"v1.1.0"}""")
            val online = engine()
            online.start()
            advanceUntilIdle()
            assertEquals(AppUpdateResult.NewVersion("v1.1.0", ToolSources.APP_RELEASES_PAGE), online.appUpdate.latest.value)
            assertEquals(2, http.requests.count { it == ToolSources.APP_LATEST_RELEASE })
        }

    @Test
    fun unexpectedRunCrashFailsItemInsteadOfStayingRunning() =
        runTest {
            // 대본이 없으면 FakeRunner.run 이 예외를 던진다(DownloadJob 의 예상 밖 예외 흉내).
            val engine = engine()
            engine.start()
            advanceUntilIdle()
            engine.enqueue("https://youtu.be/u1", Origin.App)
            advanceUntilIdle()
            assertEquals(ItemState.Failed(FailureReason.Raw("internal error"), keepPartial = true), engine.item(1).state)
            val crash = logger.entries.single { it.event == "engine.crash" }
            assertEquals(LogLevel.Error, crash.level)
            assertEquals(1L, crash.fields["item"])
        }

    @Test
    fun startTwiceRunsOnceAndReturnsSameJob() =
        runTest {
            val engine = engine()
            val first = engine.start()
            assertSame(first, engine.start())
            advanceUntilIdle()
            assertEquals(1, workDir.deleteAllCount)
            assertEquals(1, logger.events().count { it == "settings.load" })
        }

    @Test
    fun loadCrashStillLetsEnqueueProceed() =
        runTest {
            val broken =
                object : TextStore by store {
                    override suspend fun read(name: String): IoResult<String> = error("read bug")
                }
            runner.enqueue(ok(1))
            val engine = engine(textStore = broken)
            engine.start()
            advanceUntilIdle()
            assertEquals(1, withTimeout(10_000) { engine.enqueue("https://youtu.be/u1", Origin.App) }.added)
            assertEquals(LogLevel.Error, logger.entries.first { it.event == "engine.crash" }.level)
        }

    @Test
    fun workerCrashWithSameDispatcherDoesNotFailRunningItem() =
        runTest {
            // 효과 작업자에서 예외(DeletePartials 로그)가 나도, scope·io 가 같은 디스패처여도 진행 항목(2)을 실패로 돌리지 않는다.
            val throwing =
                object : Logger {
                    override fun log(
                        level: LogLevel,
                        event: String,
                        fields: Map<String, Any?>,
                    ) = if (event == "workdir.delete") error("log bug") else logger.log(level, event, fields)
                }
            runner.enqueue(Script(hold = true), Script(hold = true))
            val engine = engine(log = throwing, sameIo = true)
            engine.start()
            advanceUntilIdle()
            engine.enqueue("https://youtu.be/u1\nhttps://youtu.be/u2", Origin.App)
            advanceUntilIdle()
            engine.command(QueueInput.Skip(ItemId(1)))
            advanceUntilIdle()
            assertTrue(engine.item(2).state is ItemState.Running)
            assertTrue(logger.entries.none { it.event == "engine.crash" })
            assertEquals(LogLevel.Error, logger.entries.single { it.event == "queue.crash" }.level)
        }

    @Test
    fun enqueueFormatOverridesSnapshotWithoutSaving() =
        runTest {
            // T4.2·F8 [다시 큐에]: 지정 포맷은 그 항목에만 고정되고(음원이면 자막 끔) 설정은 바뀌지도 저장되지도 않는다.
            val saved = Settings(format = Format.BEST, subsOn = true)
            store.files[SettingsService.NAME] = SettingsRules.encode(saved)
            runner.enqueue(Script(hold = true))
            val engine = engine()
            engine.start()
            advanceUntilIdle()
            engine.enqueue("https://youtu.be/u1", Origin.Share, Format.MP3)
            engine.enqueue("https://youtu.be/u2", Origin.App)
            advanceUntilIdle()
            val shared = engine.item(1).options
            val plain = engine.item(2).options
            assertEquals(Format.MP3, shared.format)
            assertFalse(shared.subs.on)
            assertEquals(Format.BEST, plain.format)
            assertTrue(plain.subs.on)
            assertEquals(saved, engine.settings.value)
            assertTrue(store.writes.none { it.first == SettingsService.NAME })
        }

    @Test
    fun commandRejectsInternalInputs() =
        runTest {
            val engine = engine()
            assertFailsWith<IllegalArgumentException> { engine.command(QueueInput.ToolGateStart) }
        }

    private companion object {
        const val LATEST = "2026.11.20"
        val HASH = "0123456789abcdef".repeat(4)
        val NOW: Instant = Instant.parse("2026-12-01T00:00:00Z")
        val PATHS = Paths("/files", "/work", ToolPaths("/t/ffmpeg", "/t/qjs"))
    }
}
