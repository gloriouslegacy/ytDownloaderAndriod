package io.github.gloriouslegacy.ytdownloader.platform

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import io.github.gloriouslegacy.ytdownloader.port.Exit
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * F5 완료 기준·spike S5 스모크: 다운로드 중·ffmpeg 병합 중 취소 뒤 3초+여유(4초)에 앱 uid 의 python·ffmpeg·qjs 잔존 0,
 * 그리고 run 전 cancel 은 그 runId(차수)만 취소한다. 결과 요약은 Logcat 태그 `ytd` 의 `smoke_result` 줄.
 */
@RunWith(AndroidJUnit4::class)
class RunnerSmokeTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val logger = LogcatLogger()
    private val reaper = ProcessReaper(logger)
    private val runner = LibraryYtDlpRunner(reaper, logger)

    @Before
    fun initTools() {
        YoutubeDL.getInstance().init(ctx)
        FFmpeg.getInstance().init(ctx)
    }

    @Test
    fun cancelDuringDownload_leavesNoChildren() = cancelAt("item-901-1", listOf("-f", "w", "-r", "30K"), PROGRESS, "python")

    @Test
    fun cancelDuringMerge_leavesNoChildren() =
        cancelAt("item-902-1", listOf("-f", "wv*+wa/w", "--ppa", "Merger+ffmpeg_o:-c:v mpeg4 -vf scale=3840:2160"), MERGER, "ffmpeg")

    @Test
    fun cancelBeforeRun_cancelsOnlyThatAttempt() =
        runBlocking {
            runner.cancel("item-903-1")
            assertEquals(Exit.Cancelled, runner.run(VERSION_ARGS, "item-903-1") {})
            val lines = mutableListOf<String>()
            assertEquals(Exit.Code(0), runner.run(VERSION_ARGS, "item-903-2") { synchronized(lines) { lines += it } })
            assertTrue(lines.isNotEmpty())
        }

    /** 끝난 run 에 늦게 온 cancel 은 도는 중인 다음 run(같은 uid 자식)을 죽이지 않는다. */
    @Test
    fun lateCancelOfFinishedRun_doesNotKillNextRun() =
        runBlocking {
            assertEquals(Exit.Code(0), runner.run(VERSION_ARGS, "item-904-1") {})
            val work = File(ctx.noBackupFilesDir, "work/smoke-item-904-2").apply { deleteRecursively() }
            val cmd = BASE + listOf("-f", "w", "-r", "30K", "-o", "$work/%(id)s.%(ext)s", "--", VIDEO_URL)
            val next = async(Dispatchers.IO) { runner.run(cmd, "item-904-2-p1") {} }
            val pythonSeen = waitUntil { children().any { it.contains("python") } }
            runner.cancel("item-904-1")
            delay(CHECK_AFTER_MS)
            val alive = children()
            runner.cancel("item-904-2-p1")
            val exit = withTimeout(JOIN_MS) { next.await() }
            val leftover = children()
            work.deleteRecursively()
            val fields = mapOf("run" to "item-904-2-p1", "alive" to alive, "leftover" to leftover, "exit" to exit)
            logger.log(LogLevel.Info, "smoke_result", fields)
            assertTrue("python not seen", pythonSeen)
            assertTrue("next run killed by late cancel, alive=$alive", alive.any { it.contains("python") })
            assertEquals(Exit.Cancelled, exit)
            assertEquals("leftover", emptyList<String>(), leftover)
        }

    /** cancel 없이 호출자 코루틴만 취소해도 프로세스가 정리된다. */
    @Test
    fun scopeCancel_leavesNoChildren() =
        runBlocking {
            val work = File(ctx.noBackupFilesDir, "work/smoke-item-905-1").apply { deleteRecursively() }
            val cmd = BASE + listOf("-f", "w", "-r", "30K", "-o", "$work/%(id)s.%(ext)s", "--", VIDEO_URL)
            val job = launch(Dispatchers.IO) { runner.run(cmd, "item-905-1") {} }
            val pythonSeen = waitUntil { children().any { it.contains("python") } }
            val before = children()
            withTimeout(JOIN_MS) { job.cancelAndJoin() }
            val leftover = children()
            work.deleteRecursively()
            logger.log(LogLevel.Info, "smoke_result", mapOf("run" to "item-905-1", "before" to before, "leftover" to leftover))
            assertTrue("python not seen", pythonSeen)
            assertEquals("leftover", emptyList<String>(), leftover)
        }

    /** trigger 줄과 target 자식이 보이면 cancel → 취소 시작 4초 뒤 잔존 확인. */
    private fun cancelAt(
        runId: String,
        args: List<String>,
        trigger: Regex,
        target: String,
    ) = runBlocking {
        val work = File(ctx.noBackupFilesDir, "work/smoke-$runId").apply { deleteRecursively() }
        val hit = CompletableDeferred<Unit>()
        val cmd = BASE + args + listOf("-o", "$work/%(id)s.%(ext)s", "--", VIDEO_URL)
        val result = async(Dispatchers.IO) { runner.run(cmd, runId) { if (trigger.containsMatchIn(it)) hit.complete(Unit) } }
        val triggered = withTimeoutOrNull(TRIGGER_TIMEOUT_MS) { hit.await() } != null
        val targetSeen = waitUntil { children().any { it.contains(target) } }
        val before = children()
        val start = SystemClock.elapsedRealtime()
        runner.cancel(runId)
        delay((start + CHECK_AFTER_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        val leftover = children()
        val exit = withTimeout(JOIN_MS) { result.await() }
        work.deleteRecursively()
        logger.log(
            LogLevel.Info,
            "smoke_result",
            mapOf("run" to runId, "triggered" to triggered, "target_seen" to targetSeen) +
                mapOf("before" to before, "leftover" to leftover, "exit" to exit),
        )
        assertTrue("trigger $trigger not seen", triggered)
        assertTrue("target $target not seen, before=$before", targetSeen)
        assertEquals("leftover", emptyList<String>(), leftover)
        assertEquals(Exit.Cancelled, exit)
    }

    /** 리퍼 대상 프로세스를 `pid:comm` 으로(스캔 사이에 끝나면 comm 은 `?`). */
    private fun children(): List<String> =
        reaper.scan().map { pid -> "$pid:" + (runCatching { File("/proc/$pid/comm").readText().trim() }.getOrNull() ?: "?") }

    private suspend fun waitUntil(cond: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + TARGET_WAIT_MS
        while (SystemClock.elapsedRealtime() < end) {
            if (cond()) return true
            delay(POLL_MS)
        }
        return cond()
    }

    private companion object {
        const val VIDEO_URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"
        const val TRIGGER_TIMEOUT_MS = 120_000L
        const val TARGET_WAIT_MS = 5_000L
        const val CHECK_AFTER_MS = 4_000L // 3초 + 여유 1초
        const val POLL_MS = 200L
        const val JOIN_MS = 15_000L
        val BASE = listOf("--ignore-config", "-v", "--no-playlist", "--newline", "--socket-timeout", "15")
        val VERSION_ARGS = listOf("--ignore-config", "--version")
        val PROGRESS = Regex("^\\[download\\]\\s+(\\d+(?:\\.\\d+)?)%")
        val MERGER = Regex("^\\[Merger\\]")
    }
}
