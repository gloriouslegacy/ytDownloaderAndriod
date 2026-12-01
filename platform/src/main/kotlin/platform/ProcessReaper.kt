package io.github.gloriouslegacy.ytdownloader.platform

import android.os.Process
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files

private const val SIGTERM = 15
private const val TERM_GRACE_MS = 3_000L
private const val POLL_MS = 100L
private const val KILL_SETTLE_MS = 500L
private const val NANOS_PER_MS = 1_000_000L
private val CHILD_NAME = Regex("^(lib)?(python|ffmpeg|ffprobe|qjs)")
private val WS = Regex("\\s+")

/** `/proc/<pid>/status` 에서 읽은 이름(comm)·상태 문자·실 uid. */
internal data class ProcStatus(
    val name: String,
    val state: Char,
    val uid: Int,
)

/**
 * status 줄에서 Name(첫 줄만)·State·Uid(첫 값 = 실 uid)를 읽는다. 셋 중 하나라도 없거나 깨졌으면 null.
 * comm 에 개행을 넣어 줄을 위조해도 Name 바로 뒤에 붙으므로 State·Uid 는 Name 줄 이후 마지막 일치 줄(커널이 쓴 줄)을 쓴다.
 */
internal fun parseStatus(lines: List<String>): ProcStatus? {
    fun field(
        line: String?,
        key: String,
    ) = if (line != null && line.startsWith("$key:")) line.substringAfter(':').trim() else null

    fun value(key: String) = field(lines.drop(1).lastOrNull { it.startsWith("$key:") }, key)
    val name = field(lines.firstOrNull(), "Name")
    val state = value("State")?.firstOrNull()
    val uid = value("Uid")?.split(WS)?.firstOrNull()?.toIntOrNull()
    return if (name != null && state != null && uid != null) ProcStatus(name, state, uid) else null
}

/** 리퍼 대상: 주 프로세스가 아니고 같은 uid, 좀비·죽음(Z·X) 아님, 이름이 (lib)python·ffmpeg·ffprobe·qjs 로 시작. */
internal fun isReapTarget(
    pid: Int,
    status: ProcStatus,
    myPid: Int,
    myUid: Int,
): Boolean = pid != myPid && status.uid == myUid && status.state != 'Z' && status.state != 'X' && CHILD_NAME.containsMatchIn(status.name)

/**
 * 취소 뒤 남은 자식 정리(F5 완료 기준·spike S5): 라이브러리 `destroyProcessById` 는 python 만 죽이고
 * 기기에 pstree 가 없어 ffmpeg·qjs 가 남는다. 앱 uid 의 `/proc` 를 스캔해 대상에 SIGTERM → 100ms 마다 재스캔(모두 끝나면 즉시 종료, 최대 3초) → 남은 것 SIGKILL.
 * 동시 실행은 1개(F5)라 uid 전체 스캔으로 충분하다(R4). 셸 없이 `/proc` 읽기와 [signal] 만 쓴다.
 */
internal class ProcessReaper(
    private val logger: Logger,
    private val procRoot: String = "/proc",
    private val myPid: Int = Process.myPid(),
    private val myUid: Int = Process.myUid(),
    private val signal: (pid: Int, sig: Int) -> Unit = Process::sendSignal,
    private val sleep: suspend (ms: Long) -> Unit = { delay(it) },
) {
    /**
     * 대상을 정리하고 끝난 뒤에도 남은 프로세스 수를 반환한다. `/proc` 를 못 읽으면 IOException.
     * 호출자 코루틴이 취소돼도 SIGKILL 단계까지 마친다(NonCancellable).
     */
    suspend fun reap(op: String): Int =
        withContext(Dispatchers.IO + NonCancellable) {
            val start = System.nanoTime()
            val targets = scan()
            var forced = emptyList<Int>()
            var leftover = emptyList<Int>()
            if (targets.isNotEmpty()) {
                targets.forEach { signalIfTarget(it, SIGTERM) }
                forced = scan()
                // 모두 끝났으면 곧바로, 아니면 POLL_MS 마다 재스캔하며 최대 TERM_GRACE_MS(폴링 횟수 기준) 기다린다
                var polls = 0L
                while (forced.isNotEmpty() && polls++ < TERM_GRACE_MS / POLL_MS) {
                    sleep(POLL_MS)
                    forced = scan()
                }
                forced.forEach { signalIfTarget(it, Process.SIGNAL_KILL) }
                if (forced.isNotEmpty()) sleep(KILL_SETTLE_MS)
                leftover = if (forced.isEmpty()) emptyList() else scan()
            }
            logger.log(
                LogLevel.Debug, // 판정 수준 로그는 호출자(run_cancel)가 leftover 로 남긴다
                "reap",
                mapOf(
                    "op" to op,
                    "targets" to targets.size,
                    "forced_kill" to forced.size,
                    "leftover" to leftover.size,
                    "dur_ms" to (System.nanoTime() - start) / NANOS_PER_MS,
                ),
            )
            leftover.size
        }

    /** 대상 pid 목록. 스캔 중 끝난 프로세스는 status 가 사라지거나 못 읽힌다 — 대상 아님으로 본다. */
    internal fun scan(): List<Int> {
        val dirs = File(procRoot).listFiles() ?: throw IOException("cannot list $procRoot")
        return dirs.mapNotNull { dir -> dir.name.toIntOrNull()?.takeIf { isTarget(it) } }
    }

    /** 신호 직전에 status 를 다시 읽어 아직 대상(같은 이름 접두·uid)일 때만 보낸다 — 스캔 뒤 pid 재사용 대비. 보냈으면 true. */
    internal fun signalIfTarget(
        pid: Int,
        sig: Int,
    ): Boolean = isTarget(pid).also { if (it) signal(pid, sig) }

    private fun isTarget(pid: Int): Boolean {
        val status =
            try {
                // 비UTF8 comm 도 실패 없이 읽도록 ISO_8859_1(바이트 그대로)
                parseStatus(Files.readAllLines(File(procRoot, "$pid/status").toPath(), StandardCharsets.ISO_8859_1))
            } catch (expectedGone: IOException) {
                null // 복구: 스캔 사이에 끝난 프로세스는 대상 아님
            }
        return status != null && isReapTarget(pid, status, myPid, myUid)
    }
}
