package io.github.gloriouslegacy.ytdownloader.platform

import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.github.gloriouslegacy.ytdownloader.port.Exit
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.YtDlpRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

private const val NANOS_PER_MS = 1_000_000L
private const val DETAIL_CHARS = 200
private const val RECENT_MAX = 64
private val RUN_ID = Regex("item-(\\d+)-(\\d+)(?:-p(\\d+))?")

/** 라이브러리가 종료 코드를 주지 않고 던질 때(종료 코드≠0, P0 스모크) 쓰는 값. */
private const val UNKNOWN_FAILURE_CODE = 1

/**
 * YtDlpRunner(D2): `YoutubeDL.execute(request, runId, redirectErrorStream=true, callback)` 를 IO 디스패처에서 돌리고
 * 줄 콜백을 onLine 으로 넘긴다(stderr 의 `ERROR:` 줄도 받으려 redirect). 예외는 밖으로 내지 않고 Exit 값으로 바꾼다.
 * 취소 = `destroyProcessById`(python 만 죽음) + [ProcessReaper](남은 ffmpeg·qjs). cancel 은 지금 도는 runId 일 때만 죽이고,
 * 시작 전이면 기억했다가 그 run 을 시작 즉시 Exit.Cancelled 로 끝내며, 끝난 runId 면 로그만 남긴다.
 * 코루틴 취소(cancel 없이)도 스레드 인터럽트 → destroy + 리퍼로 프로세스에 전달한다.
 */
internal class LibraryYtDlpRunner(
    private val reaper: ProcessReaper,
    private val logger: Logger,
) : YtDlpRunner {
    // 리퍼는 uid 전체를 보므로 destroy·리퍼 동안 잡고, run 은 시작 때 한 번 통과해 진행 중인 리퍼가 다음 실행을 죽이지 않게 한다
    private val reapLock = Mutex()

    // 아래 상태는 lock 안에서만 읽고 쓴다(정지점 없음)
    private val lock = Any()
    private var active: String? = null
    private var activeCancelled = false
    private val pending = LinkedHashSet<String>() // 시작 전 취소, 상한 RECENT_MAX
    private val finished = LinkedHashSet<String>() // 끝난 runId, 상한 RECENT_MAX

    override suspend fun run(
        args: List<String>,
        runId: String,
        onLine: (String) -> Unit,
    ): Exit {
        if (!RUN_ID.matches(runId)) {
            logger.log(LogLevel.Error, "run_not_started", mapOf("run" to runId.take(DETAIL_CHARS), "detail" to "bad_run_id"))
            return Exit.NotStarted("bad_run_id")
        }
        reapLock.withLock {}
        val beforeStart = synchronized(lock) { pending.remove(runId).also { if (it) finished.addBounded(runId) else active = runId } }
        if (beforeStart) {
            logger.log(LogLevel.Info, "run_end", ids(runId) + mapOf("exit" to "cancelled", "before_start" to true))
            return Exit.Cancelled
        }
        logger.log(LogLevel.Info, "run_start", ids(runId) + ("args" to args.size))
        val start = System.nanoTime()
        val raw =
            try {
                runInterruptible(Dispatchers.IO) { execute(args, runId, onLine) }
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    reapLock.withLock {
                        synchronized(lock) { finish(runId) }
                        stop(runId, "run_scope_cancel")
                    }
                    logger.log(LogLevel.Info, "run_end", ids(runId) + mapOf("exit" to "scope_cancelled", "dur_ms" to elapsedMs(start)))
                }
                throw e
            }
        // 취소가 python 등록 전에 리퍼로 끝냈으면 라이브러리는 일반 실패로 던진다 — 취소 요청이 있었으면 취소로 본다.
        // cancel 은 reapLock 을 잡은 채 activeCancelled 를 쓰므로 한 번 통과하면 그 리퍼가 끝난 뒤다
        val exit = if (synchronized(lock) { finish(runId) }) Exit.Cancelled.also { reapLock.withLock {} } else raw
        logger.log(LogLevel.Info, "run_end", ids(runId) + mapOf("exit" to exit.label(), "dur_ms" to elapsedMs(start)))
        return exit
    }

    override suspend fun cancel(runId: String) {
        if (!RUN_ID.matches(runId)) {
            logger.log(LogLevel.Warn, "run_cancel", mapOf("run" to runId.take(DETAIL_CHARS), "ok" to false, "detail" to "bad_run_id"))
            return
        }
        // shortcut: run 이 시작 검사를 지난 뒤 라이브러리가 프로세스를 등록하기 전(수 ms)에 온 취소는 destroy·리퍼가 아무것도 못 찾아 그 실행이 끝까지 돈다(결과는 Cancelled), 실측에서 놓치면 재시도 둔다
        reapLock.withLock {
            val skipped =
                synchronized(lock) {
                    when {
                        active == runId -> null.also { activeCancelled = true }
                        runId in finished -> "finished"
                        else -> "remembered".also { pending.addBounded(runId) }
                    }
                }
            if (skipped == null) stop(runId, "run_cancel") else logger.log(LogLevel.Info, "run_cancel", ids(runId) + ("skipped" to skipped))
        }
    }

    /** lock 안에서: 지금 실행을 끝냄으로 옮기고 그 실행에 cancel 이 왔는지 반환한다. */
    private fun finish(runId: String): Boolean {
        val cancelRequested = activeCancelled
        active = null
        activeCancelled = false
        finished.addBounded(runId)
        return cancelRequested
    }

    private fun LinkedHashSet<String>.addBounded(id: String) {
        add(id)
        if (size > RECENT_MAX) remove(first())
    }

    /** reapLock 을 잡은 채 부른다: destroy(python) + 리퍼(남은 ffmpeg·qjs), 결과를 event 로 남긴다. */
    private suspend fun stop(
        runId: String,
        event: String,
    ) {
        val start = System.nanoTime()
        try {
            val destroyed = withContext(Dispatchers.IO) { YoutubeDL.getInstance().destroyProcessById(runId) }
            val leftover = reaper.reap(runId)
            logger.log(
                if (leftover == 0) LogLevel.Info else LogLevel.Error,
                event,
                ids(runId) + mapOf("destroyed" to destroyed, "leftover" to leftover, "dur_ms" to elapsedMs(start)),
            )
        } catch (e: IOException) {
            logger.log(LogLevel.Error, event, ids(runId) + mapOf("ok" to false, "detail" to detail(e)))
        }
    }

    /** 블로킹. 라이브러리 예외 → Exit: 취소 → Cancelled, 시작 실패·미초기화 → NotStarted, 종료 코드≠0 → Code(1). */
    private fun execute(
        args: List<String>,
        runId: String,
        onLine: (String) -> Unit,
    ): Exit =
        try {
            val request = YoutubeDLRequest(emptyList<String>()).addCommands(args)
            Exit.Code(YoutubeDL.getInstance().execute(request, runId, true) { _, _, line -> onLine(line) }.exitCode)
        } catch (e: YoutubeDL.CanceledException) {
            logger.log(LogLevel.Debug, "run_canceled", ids(runId) + ("detail" to detail(e)))
            Exit.Cancelled
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            logger.log(LogLevel.Warn, "run_interrupted", ids(runId) + ("detail" to detail(e)))
            Exit.Cancelled
        } catch (e: IllegalStateException) {
            // 라이브러리 assertInit: init 전 호출
            Exit.NotStarted(detail(e)).also { logger.log(LogLevel.Error, "run_not_started", ids(runId) + ("detail" to it.detail)) }
        } catch (e: YoutubeDLException) {
            // 라이브러리가 원인을 감싸는 경우는 ProcessBuilder.start 실패뿐(실행 파일 없음 등). 그 밖은 종료 코드≠0 이며 줄은 이미 onLine 으로 갔다
            if (e.cause != null) {
                Exit.NotStarted(detail(e)).also { logger.log(LogLevel.Error, "run_not_started", ids(runId) + ("detail" to it.detail)) }
            } else {
                logger.log(LogLevel.Debug, "run_failed", ids(runId) + ("detail" to detail(e)))
                Exit.Code(UNKNOWN_FAILURE_CODE)
            }
        }

    /** runId `item-<id>-<attempt>[-p<pass>]` 를 상관 ID 필드로. 형식이 다르면 run 필드 하나로 남긴다. */
    private fun ids(runId: String): Map<String, Any?> =
        RUN_ID.matchEntire(runId)?.destructured?.let { (item, attempt, pass) ->
            mapOf("item" to item, "attempt" to attempt) + if (pass.isEmpty()) emptyMap() else mapOf("pass" to pass)
        } ?: mapOf("run" to runId)

    private fun elapsedMs(start: Long) = (System.nanoTime() - start) / NANOS_PER_MS

    private fun detail(e: Throwable) = "${e.javaClass.simpleName}: ${(e.cause ?: e).message.orEmpty().take(DETAIL_CHARS)}"

    private fun Exit.label(): Any =
        when (this) {
            is Exit.Code -> code
            Exit.Cancelled -> "cancelled"
            is Exit.NotStarted -> "not_started"
        }
}
