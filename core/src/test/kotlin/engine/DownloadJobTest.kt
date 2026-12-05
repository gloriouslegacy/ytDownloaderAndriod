package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.fakes.FakeHttp
import io.github.gloriouslegacy.ytdownloader.fakes.FakeMediaSaver
import io.github.gloriouslegacy.ytdownloader.fakes.FakeRunner
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTextStore
import io.github.gloriouslegacy.ytdownloader.fakes.FakeTools
import io.github.gloriouslegacy.ytdownloader.fakes.FakeWorkDir
import io.github.gloriouslegacy.ytdownloader.fakes.FixedClock
import io.github.gloriouslegacy.ytdownloader.fakes.RecordingLogger
import io.github.gloriouslegacy.ytdownloader.fakes.Script
import io.github.gloriouslegacy.ytdownloader.fakes.VirtualClock
import io.github.gloriouslegacy.ytdownloader.fakes.entryLine
import io.github.gloriouslegacy.ytdownloader.fakes.fileLine
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.model.Stage
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.Exit
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import io.github.gloriouslegacy.ytdownloader.port.WorkDir
import io.github.gloriouslegacy.ytdownloader.port.YtDlpRunner
import io.github.gloriouslegacy.ytdownloader.rules.FailStage
import io.github.gloriouslegacy.ytdownloader.rules.RunResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFailsWith

class DownloadJobTest {
    private val runner = FakeRunner()
    private val workDir = FakeWorkDir()
    private val media = FakeMediaSaver()
    private val progress = mutableListOf<Pair<ItemState.Running, String?>>()
    private val logs = mutableListOf<String>()
    private val logger = RecordingLogger()

    private fun job(
        dir: WorkDir = workDir,
        clock: Clock = FixedClock(),
    ) = DownloadJob(
        Ports(runner, FakeTools(), FakeHttp(), FakeTextStore(), dir, media, clock, logger),
        ToolPaths("/t/ffmpeg", "/t/qjs"),
        { running, title -> progress += running to title },
        { logs += it },
    )

    private fun item(
        format: Format = Format.BEST,
        structured: Boolean = false,
    ) = QueueItem(
        ItemId(7),
        "https://youtu.be/abc",
        ItemOptions(format, Subs(false, "ko"), thumbnail = false, structured = structured, maxN = 5, singleOnly = false),
        title = null,
        state = ItemState.Waiting,
        attempt = 1,
    )

    // P0 실측: 단일 ENTRY 는 _type 없음(null), url 은 페이지가 아니라 재생 URL(googlevideo)일 수 있다
    private fun single(
        title: String = "Lo-fi Mix",
        extra: String = "",
    ) = entryLine(
        """{"_type":null,"id":"abc","url":"https://rr1---sn-x.googlevideo.com/videoplayback?id=abc","title":"$title",""" +
            """"ext":"mp4","uploader":"Chill"$extra}""",
    )

    private fun file(
        title: String = "Lo-fi Mix",
        path: String = "/work/7/abc.mp4",
        ext: String? = "mp4",
    ) = fileLine("""{"id":"abc","title":"$title","ext":${ext?.let { "\"$it\"" }},"filepath":"$path"}""")

    private fun flat(
        id: String,
        title: String,
    ) = entryLine(
        """{"_type":"url","id":"$id","url":"https://y/$id","title":"$title","playlist_title":"My List","playlist_uploader":"Owner"}""",
    )

    private fun failed(
        reason: FailureReason,
        stage: FailStage,
    ) = RunResult.Failed(reason, stage)

    private suspend fun run(
        vararg lines: String,
        exit: Exit = Exit.Code(0),
        item: QueueItem = item(),
    ): RunResult {
        runner.enqueue(Script(lines.toList(), exit = exit))
        return job().run(item)
    }

    @Test
    fun singleVideoIsSavedUnderFinalNameAndLogsSkipMarkers() =
        runTest {
            val text = listOf("[download]  42.0% of 50.00MiB at 3.10MiB/s ETA 00:37", "[Merger] Merging formats into \"/work/7/abc.mp4\"")
            val result = run(single(), text[0], text[1], file())
            assertEquals(RunResult.Done(false, Location("Movies/ytDownloader/Lo-fi Mix [best].mp4", "content://fake/1")), result)
            val saved = media.saved.single()
            assertEquals(listOf("/work/7/abc.mp4", "Movies/ytDownloader/", "video/mp4"), listOf(saved.file, saved.rel, saved.mime))
            val call = runner.calls.single()
            assertEquals("item-7-1-p1", call.runId)
            assertEquals(listOf("--", "https://youtu.be/abc"), call.args.takeLast(2))
            assertEquals(text, logs)
            assertEquals("Lo-fi Mix", progress.first().second)
            assertEquals(Stage.Saving, progress.last().first.stage)
            assertEquals(emptyList<ItemId>(), workDir.deleted) // 정리는 QueueMachine 효과 몫(D1)
        }

    // T5.5 사유 매핑 ①~⑤·우선순위(마지막 ERROR 줄), 오류 줄 없음 → 진행 줄 뺀 마지막 줄, 실행 불가 → ToolMissing
    @Test
    fun t5_5_failureReasonsFromLastErrorLine() =
        runTest {
            val cases =
                listOf(
                    Script(listOf("ERROR: [youtube] abc: Video unavailable"), exit = Exit.Code(1)) to
                        FailureReason.Unavailable("[youtube] abc: Video unavailable"),
                    Script(listOf("ERROR: Sign in to confirm", "ERROR: Private video. Sign in to confirm"), exit = Exit.Code(1)) to
                        FailureReason.Unavailable("Private video. Sign in to confirm"),
                    Script(listOf("ERROR: Sign in to confirm your age"), exit = Exit.Code(1)) to FailureReason.LoginRequired,
                    Script(listOf("ERROR: [Errno 28] No space left on device"), exit = Exit.Code(1)) to FailureReason.NoSpace,
                    Script(listOf("ERROR: HTTP Error 403"), exit = Exit.Code(1)) to FailureReason.Raw("HTTP Error 403"),
                    Script(listOf("WARNING: slow", "[download]  10.0% of 5.00MiB"), exit = Exit.Code(2)) to
                        FailureReason.Raw("WARNING: slow"),
                    Script(exit = Exit.NotStarted("no python")) to FailureReason.ToolMissing,
                )
            cases.forEach { runner.enqueue(it.first) }
            val results = cases.map { job().run(item()) }
            assertEquals(cases.map { failed(it.second, FailStage.Download) }, results)
        }

    // T5.5 사유 ⑤ 보충: 빈 ERROR 줄은 사유가 아니다 → 마지막 비어 있지 않은 줄 → `exit <코드>`(실측: 비행기 모드 Raw(""))
    @Test
    fun t5_5_blankErrorLineNeverGivesBlankReason() =
        runTest {
            val lastLine = run("[download] Destination: /work/7/abc.webm", "[download]  10.0% of 5.00MiB", "ERROR: ", exit = Exit.Code(1))
            assertEquals(failed(FailureReason.Raw("[download] Destination: /work/7/abc.webm"), FailStage.Download), lastLine)
            assertEquals(failed(FailureReason.Raw("exit 1"), FailStage.Download), run("ERROR:", " ", exit = Exit.Code(1)))
        }

    // T5.6 실패 단계: 변환 줄 뒤 실패 → Convert, 그 전 → Download(부분 파일 유지는 머신이 단계로 판단), 저장 → Save
    @Test
    fun t5_6_failStageFollowsWhereItBroke() =
        runTest {
            val convert = run("[Merger] Merging formats", "ERROR: Postprocessing: Conversion failed!", exit = Exit.Code(1))
            assertEquals(failed(FailureReason.Postprocess, FailStage.Convert), convert)
            val download = run("[download]  10.0% of 5.00MiB", "ERROR: unable to download video data", exit = Exit.Code(1))
            assertEquals(failed(FailureReason.Raw("unable to download video data"), FailStage.Download), download)
            assertEquals(emptyList<ItemId>(), workDir.deleted)
        }

    @Test
    fun t5_6_noSpaceForWorkDirFailsBeforeRunning() =
        runTest {
            val full =
                object : WorkDir by workDir {
                    override suspend fun itemDir(id: ItemId) = IoResult.Err(IoError.NoSpace, "ENOSPC")
                }
            assertEquals(failed(FailureReason.NoSpace, FailStage.Download), job(dir = full).run(item()))
            assertTrue(runner.calls.isEmpty())
        }

    // T5.6 저장 단계: FILE 없음·확장자 없음·작업 폴더 밖·MediaStore 실패 → SaveFailed · Save
    @Test
    fun t5_6_saveStageFailures() =
        runTest {
            val saveFailed = failed(FailureReason.SaveFailed, FailStage.Save)
            assertEquals(saveFailed, run(single()))
            assertEquals(saveFailed, run(single(), file(path = "/work/7/abc", ext = null)))
            assertEquals(saveFailed, run(single(), file(path = "/etc/abc.mp4")))
            assertEquals(saveFailed, run(single(), file(path = "/work/7/../8/abc.mp4")))
            media.saveFailure = IoError.Io
            assertEquals(saveFailed, run(single(), file()))
            assertTrue(media.saved.isEmpty())
        }

    // T6.7 단일: ENTRY 직후 이미 있음 → 자기 실행 취소, 저장 0회, 완료 "이미 있음"
    @Test
    fun t6_7_singleExistingCancelsRightAfterEntry() =
        runTest {
            media.existing += "Movies/ytDownloader/" to "Lo-fi Mix [best].mp4"
            runner.enqueue(Script(listOf(single()), hold = true))
            val result = job().run(item())
            val uri = "content://fake/existing/Lo-fi Mix [best].mp4"
            assertEquals(RunResult.Done(true, Location("Movies/ytDownloader/Lo-fi Mix [best].mp4", uri)), result)
            assertEquals(listOf("item-7-1-p1"), runner.cancels)
            assertTrue(media.saved.isEmpty())
        }

    // T6.7 AUDIO(원본) 단일: ENTRY.acodec 로 확장자를 정해 판정
    @Test
    fun t6_7_singleAudioUsesCodecExtension() =
        runTest {
            media.existing += "Music/ytDownloader/" to "Lo-fi Mix [audio].opus"
            runner.enqueue(Script(listOf(single(extra = ""","acodec":"opus"""")), hold = true))
            val uri = "content://fake/existing/Lo-fi Mix [audio].opus"
            assertEquals(RunResult.Done(true, Location("Music/ytDownloader/Lo-fi Mix [audio].opus", uri)), job().run(item(Format.AUDIO)))
        }

    // 저장 직전 재확인(안전망): ENTRY 로 판정 못 해도 FILE 의 이름이 이미 있으면 저장하지 않는다
    @Test
    fun t6_7_existsCheckedAgainRightBeforeSave() =
        runTest {
            media.existing += "Movies/ytDownloader/" to "Lo-fi Mix [best].mp4"
            val result = run(entryLine("""{"_type":null}"""), file())
            val uri = "content://fake/existing/Lo-fi Mix [best].mp4"
            assertEquals(RunResult.Done(true, Location("Movies/ytDownloader/Lo-fi Mix [best].mp4", uri)), result)
            assertTrue(media.saved.isEmpty())
            assertTrue(runner.cancels.isEmpty())
        }

    // T6.7 재생목록: 평면 3개 중 1개 있음 → 2차는 없는 2개 URL 만, 모두 소유자 1폴더(U2), 완료
    @Test
    fun t6_7_playlistFetchesOnlyMissingEntries() =
        runTest {
            val rel = "Movies/ytDownloader/Owner/My List/"
            media.existing += rel to "Two [best].mp4"
            runner.enqueue(
                Script(listOf(flat("v1", "One"), flat("v2", "Two"), flat("v3", "Three"))),
                Script(listOf(single("One"), file("One", "/work/7/v1.mp4"), single("Three"), file("Three", "/work/7/v3.mp4"))),
            )
            val result = job().run(item(structured = true))
            assertEquals(RunResult.Done(false, Location(rel, null)), result)
            val second = runner.calls[1]
            assertEquals("item-7-1-p2", second.runId)
            assertEquals(listOf("--", "https://y/v1", "https://y/v3"), second.args.takeLast(3))
            assertEquals(listOf(rel to "One [best].mp4", rel to "Three [best].mp4"), media.saved.map { it.rel to it.name })
            assertEquals("My List", progress.first().second)
            assertEquals(listOf(2 to 3, 3 to 3), progress.mapNotNull { (r, _) -> r.n?.let { it to r.m } }.distinct())
        }

    // T6.7 AUDIO 평면 항목은 코덱을 몰라 후보 확장자 중 하나라도 있으면 있음 → 모두 있으면 2차 실행 없음
    @Test
    fun t6_7_playlistAllExistingSkipsSecondRun() =
        runTest {
            media.existing += "Music/ytDownloader/" to "One [audio].m4a"
            val result = run(flat("v1", "One"), item = item(Format.AUDIO))
            assertEquals(RunResult.Done(true, Location("Music/ytDownloader/", null)), result)
            assertEquals(1, runner.calls.size)
        }

    @Test
    fun playlistPartialFailureIsCountedAgainstN() =
        runTest {
            runner.enqueue(
                Script(listOf(flat("v1", "One"), flat("v2", "Two"))),
                Script(listOf(single("One"), file("One", "/work/7/v1.mp4"), "ERROR: [youtube] v2: Video unavailable"), exit = Exit.Code(1)),
            )
            assertEquals(failed(FailureReason.Partial(1, 2), FailStage.Download), job().run(item()))
        }

    // D4: 단계·n·제목이 바뀌면 즉시, 그 밖의 진행 값은 250ms 에 1회 이하
    @Test
    fun progressIsThrottledExceptStageChanges() =
        runTest {
            // 마지막 줄은 종료 직후 처리돼 저장 중으로 보인다(F7).
            val downloads = listOf(10, 20, 30, 40).map { "[download]  $it.0% of 5.00MiB" }
            val lines = downloads + listOf("[Merger] Merging", "Deleting original file")
            runner.enqueue(Script(lines, delayMs = 100))
            job(clock = VirtualClock(testScheduler)).run(item())
            val seen = progress.map { (r, _) -> r.stage to r.progress?.percent }
            val expected = listOf(Stage.Downloading to 10.0, Stage.Downloading to 40.0, Stage.Converting to 40.0, Stage.Saving to 40.0)
            assertEquals(expected, seen)
        }

    @Test
    fun cancelRunStopsProcessAndEndsWithoutResult() =
        runTest {
            runner.enqueue(Script(listOf(single()), hold = true))
            val job = job()
            val running = async { job.run(item()) }
            yield() // run 이 yt-dlp 실행(hold)까지 들어가게
            job.cancelRun()
            assertFailsWith<CancellationException> { running.await() }
            assertEquals(listOf("item-7-1-p1"), runner.cancels)
        }

    // 1차 종료 뒤 2차 시작 직전(run.start)의 cancelRun → 2차 yt-dlp 를 시작하지 않고 취소로 끝난다(실패 기록 한 줄).
    // 실제 러너처럼 아직 시작하지 않은 runId 의 cancel 은 무시한다.
    @Test
    fun cancelRightBeforeSecondPassDoesNotStartIt() =
        runTest {
            runner.enqueue(Script(listOf(flat("v1", "One"))), Script(listOf(single("One"), file("One", "/work/7/v1.mp4"))))
            val started = mutableSetOf<String>()
            val realLike =
                object : YtDlpRunner by runner {
                    override suspend fun run(
                        args: List<String>,
                        runId: String,
                        onLine: (String) -> Unit,
                    ): Exit {
                        started += runId
                        return runner.run(args, runId, onLine)
                    }

                    override suspend fun cancel(runId: String) {
                        if (runId in started) runner.cancel(runId)
                    }
                }
            lateinit var job: DownloadJob
            val logged = mutableListOf<Pair<String, Map<String, Any?>>>()
            val logger =
                object : Logger {
                    override fun log(
                        level: LogLevel,
                        event: String,
                        fields: Map<String, Any?>,
                    ) {
                        logged += event to fields
                        if (event == "run.start" && fields["pass"] == 2) {
                            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { job.cancelRun() }
                        }
                    }
                }
            val ports = Ports(realLike, FakeTools(), FakeHttp(), FakeTextStore(), workDir, media, FixedClock(), logger)
            job = DownloadJob(ports, ToolPaths("/t/ffmpeg", "/t/qjs"), { _, _ -> }, {})
            assertFailsWith<CancellationException> { job.run(item()) }
            assertEquals(listOf("item-7-1-p1"), runner.calls.map { it.runId })
            val finished = logged.single { it.first == "item.finished" }.second
            assertEquals(listOf(false, "cancelled"), listOf(finished["ok"], finished["reason"]))
        }

    // 단계 전환 급송 전에 직전 단계의 마지막(묶여 안 보낸) 진행값을 먼저 보낸다(99→100% 누락 방지).
    @Test
    fun stageChangeFlushesLastThrottledProgress() =
        runTest {
            val lines = listOf("[download]  10.0% of 5.00MiB", "[download]  99.0% of 5.00MiB", "[Merger] Merging", "Deleting original file")
            runner.enqueue(Script(lines, delayMs = 100))
            job(clock = VirtualClock(testScheduler)).run(item())
            val seen = progress.map { (r, _) -> r.stage to r.progress?.percent }
            val expected = listOf(Stage.Downloading to 10.0, Stage.Downloading to 99.0, Stage.Converting to 99.0, Stage.Saving to 99.0)
            assertEquals(expected, seen)
        }

    // SaveStep: filepath 에 NUL 이 있거나 파일명이 빈 경로는 저장하지 않는다.
    @Test
    fun saveRejectsNulAndEmptyFileName() =
        runTest {
            val saveFailed = failed(FailureReason.SaveFailed, FailStage.Save)
            assertEquals(saveFailed, run(single(), file(path = "/work/7/abc\\u0000.mp4")))
            assertEquals(saveFailed, run(single(), file(path = "/work/7/")))
            assertTrue(media.saved.isEmpty())
        }

    private fun tail() = logger.entries.filter { it.event == "ytdlp_tail" }

    // T14.2 실패 시도 tail: 50줄 미만은 전부, 진행 줄 제외, item·attempt 상관 ID, i=1..k
    @Test
    fun t14_2_failedAttemptLogsTailWithoutProgressLines() =
        runTest {
            val text = (1..11).map { "line $it" } + "ERROR: HTTP Error 403"
            runner.enqueue(Script(listOf("[download]  10.0% of 5.00MiB") + text, exit = Exit.Code(1)))
            job().run(item())
            val tail = tail()
            assertTrue(tail.all { it.level == LogLevel.Warn && it.fields["item"] == 7L && it.fields["attempt"] == 1 })
            assertEquals((1..12).toList(), tail.map { it.fields["i"] })
            assertEquals(text, tail.map { it.fields["line"] })
        }

    // T14.2 300줄 → 마지막 50줄, 한 줄 2,000자 상한(F7 LogBuffer 규칙)
    @Test
    fun t14_2_failedAttemptKeepsLast50LinesCut() =
        runTest {
            val long = "x".repeat(2_500)
            val text = (1..299).map { "line $it" } + long
            runner.enqueue(Script(text, exit = Exit.Code(1)))
            job().run(item())
            val lines = tail().map { it.fields["line"] }
            assertEquals(text.takeLast(50).dropLast(1) + ("x".repeat(2_000) + "…"), lines)
            assertEquals(50, tail().last().fields["i"])
        }

    // T14.3 완료·건너뜀(이미 있음)·사용자 중지/삭제(cancelRun) 시도는 tail 없음. 성공 측정 이벤트는 Info, 파일 경로는 가림
    @Test
    fun t14_3_noTailUnlessFailed() =
        runTest {
            run(single(), "WARNING: slow", file())
            val info = logger.entries.filter { it.event == "run.exit" || (it.event == "media.save" && it.fields["ok"] == true) }
            assertEquals(listOf(LogLevel.Info, LogLevel.Info), info.map { it.level })
            run(single("Other"), file(path = "/etc/My Title.mp4"))
            assertEquals("/etc/***.mp4", logger.entries.last { it.event == "media.save" }.fields["file"])
            // 첫 실행이 저장한 "Lo-fi Mix [best].mp4" 가 이제 있음
            runner.enqueue(Script(listOf("WARNING: slow", single()), hold = true))
            assertTrue(job().run(item()) is RunResult.Done)
            runner.enqueue(Script(listOf("WARNING: slow"), hold = true))
            val job = job()
            // FakeRunner 의 취소 신호는 runId 별 — 위 "이미 있음" 취소와 겹치지 않게 다른 시도 번호
            val running = async { job.run(item().copy(attempt = 2)) }
            yield()
            job.cancelRun()
            assertFailsWith<CancellationException> { running.await() }
            assertTrue(tail().isEmpty())
        }
}
