package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.model.Stage
import io.github.gloriouslegacy.ytdownloader.port.Exit
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import io.github.gloriouslegacy.ytdownloader.rules.FailStage
import io.github.gloriouslegacy.ytdownloader.rules.FailureMapper
import io.github.gloriouslegacy.ytdownloader.rules.LineInfo
import io.github.gloriouslegacy.ytdownloader.rules.LogBuffer
import io.github.gloriouslegacy.ytdownloader.rules.ProgressParser
import io.github.gloriouslegacy.ytdownloader.rules.RunMarker
import io.github.gloriouslegacy.ytdownloader.rules.RunMarkers
import io.github.gloriouslegacy.ytdownloader.rules.RunMode
import io.github.gloriouslegacy.ytdownloader.rules.RunResult
import io.github.gloriouslegacy.ytdownloader.rules.SaveFolder
import io.github.gloriouslegacy.ytdownloader.rules.SaveTarget
import io.github.gloriouslegacy.ytdownloader.rules.YtDlpArgs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/**
 * 항목 1개 실행(ADR 0003 D1~D4). 항목마다 새로 만든다. 단일 영상 = yt-dlp 1회, 재생목록 = 평면 목록 1회 + 없는 것만 1회.
 * onProgress(진행, 제목)는 단계·n·제목이 바뀌면 즉시, 그 밖엔 250ms 에 1회 이하(QueueEngine 이 Progressed 로 넣는다).
 * onLog 는 마커를 뺀 yt-dlp 원문 줄. 기록·작업 폴더 정리는 하지 않는다(QueueMachine 효과 몫).
 * 디스패처는 호출자 문맥을 따른다. [cancelRun] 뒤 [run] 은 CancellationException 으로 끝난다(결과 없음).
 */
class DownloadJob(
    private val ports: Ports,
    private val tools: ToolPaths,
    private val onProgress: (ItemState.Running, String?) -> Unit,
    private val onLog: (String) -> Unit,
) {
    @Volatile private var runId: String? = null

    @Volatile private var cancelled = false

    suspend fun run(item: QueueItem): RunResult {
        val started = ports.clock.now()
        val corr = mapOf("item" to item.id.value, "attempt" to item.attempt)
        val dir =
            when (val r = ports.workDir.itemDir(item.id)) {
                is IoResult.Ok -> r.value
                is IoResult.Err -> {
                    ports.logger.log(LogLevel.Warn, "workdir.item", corr + mapOf("ok" to false, "error" to r.error, "detail" to r.detail))
                    val reason = if (r.error == IoError.NoSpace) FailureReason.NoSpace else FailureReason.Raw(r.detail)
                    return RunResult.Failed(reason, FailStage.Download)
                }
            }
        val attempt = Attempt(item, dir, corr)
        val result =
            try {
                attempt.execute()
            } catch (e: CancellationException) {
                logFinished(corr, started, attempt, mapOf("ok" to false, "reason" to "cancelled"))
                throw e
            }
        val failed = result as? RunResult.Failed
        // F14: 실패 시도만 진행 줄 뺀 원문의 마지막 TAIL_MAX 줄을 Warn 으로(한 줄 상한은 F7 LogBuffer 규칙 그대로).
        if (failed != null) {
            attempt.notes.takeLast(TAIL_MAX).forEachIndexed { i, line ->
                val cut = LogBuffer.append(emptyList(), line).single()
                ports.logger.log(LogLevel.Warn, "ytdlp_tail", corr + mapOf("i" to i + 1, "line" to cut))
            }
        }
        logFinished(
            corr,
            started,
            attempt,
            mapOf(
                "ok" to (failed == null),
                "exists" to (result as? RunResult.Done)?.alreadyExists,
                "reason" to failed?.reason,
                "stage" to failed?.stage,
            ),
        )
        return result
    }

    private fun logFinished(
        corr: Map<String, Any?>,
        started: Instant,
        attempt: Attempt,
        fields: Map<String, Any?>,
    ) = ports.logger.log(
        LogLevel.Info,
        "item.finished",
        corr + fields +
            mapOf(
                "files" to attempt.saved,
                "skipped" to attempt.skipped,
                "ms" to Duration.between(started, ports.clock.now()).toMillis(),
            ),
    )

    /** 진행 중인 yt-dlp 실행을 끝낸다(리퍼 완료까지 대기). 다음 실행 차수도 시작하지 않는다. */
    suspend fun cancelRun() {
        cancelled = true
        runId?.let { ports.runner.cancel(it) }
    }

    /** 실행 1건의 상태. 줄 처리 필드는 차수마다 순차 작업 코루틴 하나만 바꾸고, 차수가 끝난(join) 뒤에 읽는다. */
    private inner class Attempt(
        private val item: QueueItem,
        private val dir: String,
        private val corr: Map<String, Any?>,
    ) {
        private val options = item.options
        private val saver = SaveStep(ports.media, ports.clock, ports.logger, dir, corr)
        private var running = ItemState.Running(progress = null, stage = Stage.Downloading, n = null, m = null)
        private var title: String? = null
        private var lastSent: Instant? = null

        /** running 이 묶여(250ms) 아직 onProgress 로 나가지 않았다. */
        private var unsent = false
        private var pass = 1
        private var folder: SaveFolder? = null
        private var converted = false

        /** 진행 줄을 뺀 원문의 마지막 [NOTES_MAX]줄(FailureMapper 입력 — 메모리 상한). */
        val notes = ArrayDeque<String>(NOTES_MAX)

        /** 1차 실행의 평면 재생목록 항목(앞 N 개). 비었으면 단일 영상. */
        private val entries = mutableListOf<RunMarker.Entry>()
        private val toFetch = mutableListOf<String>()
        private var pass2Entries = 0
        private var existed: Location? = null
        private var lastSaved: Location? = null
        private var saveFailed = 0
        var saved = 0
            private set
        var skipped = 0
            private set

        @Volatile private var exited = false

        suspend fun execute(): RunResult {
            val exit = pass(1, RunMode.Probe(item.url))
            return if (entries.isEmpty()) singleResult(exit) else playlistResult(exit)
        }

        private fun singleResult(exit: Exit): RunResult {
            existed?.let { return RunResult.Done(alreadyExists = true, location = it) }
            if (exit != Exit.Code(0)) return failed(exit)
            return lastSaved?.takeIf { saveFailed == 0 }?.let { RunResult.Done(alreadyExists = false, location = it) }
                ?: RunResult.Failed(FailureReason.SaveFailed, FailStage.Save)
        }

        /** 2차 실행의 일부 실패(`-i` 종료 코드≠0)는 받은·건너뛴 개수로 집계한다(D1 #6). */
        private suspend fun playlistResult(exit1: Exit): RunResult {
            if (exit1 != Exit.Code(0)) return failed(exit1)
            if (toFetch.isNotEmpty()) {
                val exit2 = pass(2, RunMode.Entries(toFetch.toList()))
                if (exit2 !is Exit.Code) return failed(exit2)
            }
            val rel = SaveTarget.relativePath(options, folder ?: SaveFolder(null, null))
            return SaveTarget.playlistResult(total = entries.size, saved = saved, skipped = skipped, rel = rel)
        }

        private fun failed(exit: Exit): RunResult =
            when (exit) {
                Exit.Cancelled -> throw CancellationException("run cancelled runId=$runId")
                is Exit.NotStarted -> RunResult.Failed(FailureReason.ToolMissing, FailStage.Download)
                is Exit.Code ->
                    RunResult.Failed(
                        FailureMapper.reason(notes, exit.code),
                        if (converted) FailStage.Convert else FailStage.Download,
                    )
            }

        /** yt-dlp 1회. 줄은 Channel 로 순차 작업 코루틴에 넘겨 저장(suspend)이 출력 읽기를 막지 않게 한다. 종료 뒤 남은 줄까지 처리하고 돌아온다. */
        private suspend fun pass(
            n: Int,
            mode: RunMode,
        ): Exit {
            pass = n
            exited = false
            val id = "item-${item.id.value}-${item.attempt}-p$n"
            runId = id
            val args = YtDlpArgs.build(mode, options, tools, dir)
            ports.logger.log(LogLevel.Debug, "run.start", corr + mapOf("pass" to n, "run" to id, "argc" to args.size))
            val started = ports.clock.now()
            // runId 를 먼저 기록하고 실행 직전에 검사한다: cancelRun 은 cancelled 를 먼저 쓰고 runId 를 읽으므로
            // 여기서 놓친 취소는 cancelRun 이 이 차수의 runId 로 runner.cancel 한다(차수 사이 경쟁 제거).
            if (cancelled) throw CancellationException("cancelled before pass=$n")
            val exit =
                coroutineScope {
                    val lines = Channel<String>(Channel.UNLIMITED)
                    launch { for (line in lines) handle(line, id) }
                    val exit = ports.runner.run(args, id) { lines.trySend(it) }
                    exited = true
                    lines.close()
                    exit
                }
            ports.logger.log(
                LogLevel.Info,
                "run.exit",
                corr +
                    mapOf(
                        "pass" to n,
                        "exit" to
                            when (exit) {
                                is Exit.Code -> exit.code
                                Exit.Cancelled -> "cancelled"
                                is Exit.NotStarted -> "not_started"
                            },
                        "detail" to (exit as? Exit.NotStarted)?.detail,
                        "ms" to Duration.between(started, ports.clock.now()).toMillis(),
                    ),
            )
            return exit
        }

        private suspend fun handle(
            line: String,
            id: String,
        ) {
            when (val marker = RunMarkers.parse(line)) {
                is RunMarker.Entry -> onEntry(marker, id)
                is RunMarker.File -> onFile(marker)
                null -> onText(line)
            }
        }

        /** 원문 줄: 로그·진행. yt-dlp 가 끝난 뒤 처리하는 줄은 남은 저장 동안이므로 단계를 저장 중으로 둔다(F7). */
        private fun onText(line: String) {
            onLog(line)
            val info = ProgressParser.parseLine(line)
            if (info !is LineInfo.Download) {
                if (notes.size == NOTES_MAX) notes.removeFirst()
                notes.addLast(line)
            }
            // 실패 단계는 처리 시점(종료 전·후)과 무관하게 변환 줄을 봤는지로 정한다.
            if (info == LineInfo.Convert) converted = true
            report(if (exited) ProgressParser.afterExit(running) else ProgressParser.apply(running, line), title)
        }

        /** D2: 단일 영상은 ENTRY 직후 이미 있으면 자기 실행을 취소, 재생목록 평면 항목은 없는 것만 2차 대상으로. */
        private suspend fun onEntry(
            entry: RunMarker.Entry,
            id: String,
        ) {
            if (pass == 2) {
                // 2차 실행은 "item i of m" 을 내지 않는다(D3) → n = 건너뛴 수 + 2차 ENTRY 순번, m = N.
                pass2Entries++
                report(running.copy(progress = null, n = skipped + pass2Entries, m = entries.size), title)
                return
            }
            val target = folder ?: SaveTarget.folder(entry).also { folder = it }
            // P0 실측: 평면 항목만 _type=url, 단일은 null. 단일 ENTRY.url 은 재생 URL(googlevideo)이라 쓰지 않는다.
            if (entry.type == "url") {
                entries += entry
                if (entries.size == 1) report(running, entry.playlistTitle ?: title)
                when {
                    saver.existing(SaveTarget.candidates(entry, options, target)) != null -> skipped++
                    // url 없는 항목은 받지도 건너뛰지도 못해 결과 집계에서 실패로 센다.
                    entry.url != null -> toFetch += entry.url
                }
                return
            }
            report(running, entry.title ?: title)
            val hit = saver.existing(SaveTarget.candidates(entry, options, target)) ?: return
            existed = saver.existedAt(hit)
            ports.logger.log(LogLevel.Info, "item.exists", corr + mapOf("run" to id, "rel" to hit.rel))
            ports.runner.cancel(id)
        }

        private suspend fun onFile(file: RunMarker.File) {
            // ENTRY 가 오지 않았으면 FILE 의 업로더로 폴더를 정한다.
            val target = folder ?: SaveTarget.folder(RunMarker.Entry(uploader = file.uploader, channel = file.channel))
            when (val outcome = saver.save(file, options, target)) {
                is SaveOutcome.Saved -> {
                    saved++
                    lastSaved = outcome.location
                }
                is SaveOutcome.Existed -> {
                    skipped++
                    existed = outcome.location
                }
                is SaveOutcome.Failed -> saveFailed++
            }
        }

        private fun report(
            next: ItemState.Running,
            nextTitle: String?,
        ) {
            if (next == running && nextTitle == title) return
            val stageChanged = next.stage != running.stage
            val urgent = stageChanged || next.n != running.n || nextTitle != title
            // 단계 전환 급송 전에 묶여 안 보낸 직전 단계의 마지막 값을 먼저 보낸다(99→100% 누락 방지).
            if (stageChanged && unsent) onProgress(running, title)
            running = next
            title = nextTitle
            val now = ports.clock.now()
            val last = lastSent
            unsent = !(urgent || last == null || Duration.between(last, now) >= REPORT_INTERVAL)
            if (!unsent) {
                lastSent = now
                onProgress(next, nextTitle)
            }
        }
    }

    private companion object {
        val REPORT_INTERVAL: Duration = Duration.ofMillis(250)
        const val NOTES_MAX = 200
        const val TAIL_MAX = 50
    }
}
