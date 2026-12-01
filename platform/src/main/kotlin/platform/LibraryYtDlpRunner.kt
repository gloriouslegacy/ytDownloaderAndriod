package io.github.gloriouslegacy.ytdownloader.platform

import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.github.gloriouslegacy.ytdownloader.port.Exit
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.YtDlpRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

private const val NANOS_PER_MS = 1_000_000L
private const val DETAIL_CHARS = 200
private val RUN_ID = Regex("item-(\\d+)-(\\d+)")

/** 라이브러리가 종료 코드를 주지 않고 던질 때(종료 코드≠0, P0 스모크) 쓰는 값. */
private const val UNKNOWN_FAILURE_CODE = 1

/**
 * YtDlpRunner(D2): `YoutubeDL.execute(request, runId, redirectErrorStream=true, callback)` 를 IO 디스패처에서 돌리고
 * 줄 콜백을 onLine 으로 넘긴다(stderr 의 `ERROR:` 줄도 받으려 redirect). 예외는 밖으로 내지 않고 Exit 값으로 바꾼다.
 * 취소 = `destroyProcessById`(python 만 죽음) + [ProcessReaper](남은 ffmpeg·qjs). run 전에 온 cancel 은 기억했다가
 * 그 run 을 시작 즉시 Exit.Cancelled 로 끝낸다.
 */
internal class LibraryYtDlpRunner(
    private val reaper: ProcessReaper,
    private val logger: Logger,
) : YtDlpRunner {
    // shortcut: 끝난 run 에 온 cancel 의 runId 는 프로세스가 끝날 때까지 남는다(사용자 조작 수만큼, 수십 바이트씩), 장시간 대량 취소가 생기면 상한 둔다
    private val cancelled: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // cancel 이 destroy·리퍼 동안 잡는다. 리퍼는 uid 전체를 보므로 취소된 run 은 리퍼가 끝난 뒤 반환해 다음 실행이 죽지 않게 한다
    private val reapLock = Mutex()

    private suspend fun wasCancelled(runId: String): Boolean = cancelled.remove(runId).also { if (it) reapLock.withLock {} }

    override suspend fun run(
        args: List<String>,
        runId: String,
        onLine: (String) -> Unit,
    ): Exit {
        if (wasCancelled(runId)) {
            logger.log(LogLevel.Info, "run_end", ids(runId) + mapOf("exit" to "cancelled", "before_start" to true))
            return Exit.Cancelled
        }
        logger.log(LogLevel.Info, "run_start", ids(runId) + ("args" to args.size))
        val start = System.nanoTime()
        val raw = withContext(Dispatchers.IO) { execute(args, runId, onLine) }
        // 취소가 python 등록 전에 리퍼로 끝냈으면 라이브러리는 일반 실패로 던진다 — 취소 요청이 있었으면 취소로 본다
        val exit = if (wasCancelled(runId)) Exit.Cancelled else raw
        logger.log(LogLevel.Info, "run_end", ids(runId) + mapOf("exit" to exit.label(), "dur_ms" to elapsedMs(start)))
        return exit
    }

    override suspend fun cancel(runId: String) {
        val start = System.nanoTime()
        // shortcut: run 이 시작 검사를 지난 뒤 라이브러리가 프로세스를 등록하기 전(수 ms)에 온 취소는 destroy·리퍼가 아무것도 못 찾아 그 실행이 끝까지 돈다(결과는 Cancelled), 실측에서 놓치면 재시도 둔다
        val fields =
            reapLock.withLock {
                cancelled += runId
                try {
                    val destroyed = withContext(Dispatchers.IO) { YoutubeDL.getInstance().destroyProcessById(runId) }
                    mapOf("destroyed" to destroyed, "leftover" to reaper.reap(runId))
                } catch (e: IOException) {
                    logger.log(LogLevel.Error, "run_cancel", ids(runId) + mapOf("ok" to false, "detail" to detail(e)))
                    return
                }
            }
        logger.log(
            if (fields["leftover"] == 0) LogLevel.Info else LogLevel.Error,
            "run_cancel",
            ids(runId) + fields + ("dur_ms" to elapsedMs(start)),
        )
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

    /** runId `item-<id>-<attempt>` 를 상관 ID 필드로. 형식이 다르면 run 필드 하나로 남긴다. */
    private fun ids(runId: String): Map<String, Any?> =
        RUN_ID.matchEntire(runId)?.destructured?.let { (item, attempt) -> mapOf("item" to item, "attempt" to attempt) }
            ?: mapOf("run" to runId)

    private fun elapsedMs(start: Long) = (System.nanoTime() - start) / NANOS_PER_MS

    private fun detail(e: Throwable) = "${e.javaClass.simpleName}: ${(e.cause ?: e).message.orEmpty().take(DETAIL_CHARS)}"

    private fun Exit.label(): Any =
        when (this) {
            is Exit.Code -> code
            Exit.Cancelled -> "cancelled"
            is Exit.NotStarted -> "not_started"
        }
}
