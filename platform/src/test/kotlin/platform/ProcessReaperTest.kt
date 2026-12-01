package io.github.gloriouslegacy.ytdownloader.platform

import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProcessReaperTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val logger =
        object : Logger {
            override fun log(
                level: LogLevel,
                event: String,
                fields: Map<String, Any?>,
            ) = Unit
        }

    private fun status(
        name: String,
        state: String = "S (sleeping)",
        uid: Int = APP_UID,
    ) = listOf("Name:\t$name", "Umask:\t0077", "State:\t$state", "Tgid:\t1", "Pid:\t1", "Uid:\t$uid\t$uid\t$uid\t$uid")

    private fun proc(
        pid: String,
        lines: List<String>?,
    ) {
        val dir = File(tmp.root, pid).apply { mkdirs() }
        lines?.let { File(dir, "status").writeText(it.joinToString("\n")) }
    }

    private fun reaper() = ProcessReaper(logger, tmp.root.path, myPid = MAIN_PID, myUid = APP_UID, signal = { _, _ -> })

    @Test
    fun parseStatus_readsNameStateAndRealUid() {
        val lines = listOf("Name:\tlibffmpeg.so", "State:\tR (running)", "Uid:\t10123\t10124\t10125\t10126")
        assertEquals(ProcStatus("libffmpeg.so", 'R', 10123), parseStatus(lines))
    }

    @Test
    fun parseStatus_zombieState() {
        assertEquals('Z', parseStatus(status("libpython.so", state = "Z (zombie)"))?.state)
    }

    @Test
    fun parseStatus_missingOrBrokenFieldIsNull() {
        assertNull(parseStatus(listOf("Name:\tqjs", "State:\tS (sleeping)")))
        assertNull(parseStatus(listOf("Name:\tqjs", "Uid:\t10123")))
        assertNull(parseStatus(listOf("State:\tS (sleeping)", "Uid:\t10123")))
        assertNull(parseStatus(listOf("Name:\tqjs", "State:\tS (sleeping)", "Uid:\tabc")))
        assertNull(parseStatus(emptyList()))
    }

    @Test
    fun isReapTarget_childNamesOfSameUid() {
        listOf("libpython.so", "python3", "libffmpeg.so", "libffprobe.so", "libqjs.so").forEach {
            assertTrue(it, isReapTarget(OTHER_PID, ProcStatus(it, 'S', APP_UID), MAIN_PID, APP_UID))
        }
    }

    @Test
    fun isReapTarget_excludesMainProcessOtherUidZombieDeadAndOtherNames() {
        val python = ProcStatus("libpython.so", 'S', APP_UID)
        assertFalse(isReapTarget(MAIN_PID, python, MAIN_PID, APP_UID))
        assertFalse(isReapTarget(OTHER_PID, python.copy(uid = OTHER_UID), MAIN_PID, APP_UID))
        assertFalse(isReapTarget(OTHER_PID, python.copy(state = 'Z'), MAIN_PID, APP_UID))
        assertFalse(isReapTarget(OTHER_PID, python.copy(state = 'X'), MAIN_PID, APP_UID))
        assertFalse(isReapTarget(OTHER_PID, python.copy(name = "sh"), MAIN_PID, APP_UID))
        assertFalse(isReapTarget(OTHER_PID, python.copy(name = "o.ytdownloader"), MAIN_PID, APP_UID))
    }

    @Test
    fun scan_selectsOnlyTargetsAndSkipsVanishedOrNonPidEntries() {
        proc("$MAIN_PID", status("libpython.so"))
        proc("201", status("libpython.so"))
        proc("202", status("libffmpeg.so"))
        proc("203", status("libqjs.so", state = "Z (zombie)"))
        proc("204", status("libffmpeg.so", uid = OTHER_UID))
        proc("205", status("sh"))
        proc("206", null) // 스캔 사이에 끝난 프로세스: status 없음
        proc("self", status("libpython.so"))
        assertEquals(listOf(201, 202), reaper().scan().sorted())
    }

    @Test
    fun parseStatus_forgedLinesFromNewlineCommDoNotWin() {
        // comm 에 개행을 넣어 Uid·State 를 앞에 위조해도 커널이 뒤에 쓴 줄(마지막 일치)이 이긴다
        val kernel = status("x", state = "Z (zombie)", uid = OTHER_UID).drop(1)
        val forged = listOf("Name:\tlibpython.so", "Uid:\t$APP_UID", "State:\tS (sleeping)") + kernel
        assertEquals(ProcStatus("libpython.so", 'Z', OTHER_UID), parseStatus(forged))
        // Name 은 첫 줄에서만 — 뒤에 끼운 Name 줄은 무시
        assertNull(parseStatus(listOf("Umask:\t0077", "Name:\tlibpython.so", "State:\tS (sleeping)", "Uid:\t$APP_UID")))
    }

    @Test
    fun scan_readsNonUtf8StatusAndRejectsForgedOtherUid() {
        val dir = File(tmp.root, "201").apply { mkdirs() }
        val bytes = "Name:\tlibpythonÿ.so\nState:\tS (sleeping)\nUid:\t$APP_UID\t$APP_UID\n".toByteArray(Charsets.ISO_8859_1)
        File(dir, "status").writeBytes(bytes)
        proc("202", listOf("Name:\tlibffmpeg.so", "Uid:\t$APP_UID") + status("x", uid = OTHER_UID).drop(1))
        assertEquals(listOf(201), reaper().scan())
    }

    @Test
    fun isReapTarget_nameMustStartWithChildPrefix() {
        listOf("notpython", "xffmpeg", "sh-qjs", "liblibffprobe", " python").forEach {
            assertFalse(it, isReapTarget(OTHER_PID, ProcStatus(it, 'S', APP_UID), MAIN_PID, APP_UID))
        }
    }

    @Test
    fun signalIfTarget_rechecksStatusBeforeSignal() {
        val sent = mutableListOf<Pair<Int, Int>>()
        val reaper = ProcessReaper(logger, tmp.root.path, myPid = MAIN_PID, myUid = APP_UID, signal = { pid, sig -> sent += pid to sig })
        proc("201", status("libffmpeg.so"))
        proc("202", status("libqjs.so"))
        assertEquals(listOf(201, 202), reaper.scan().sorted())
        // 스캔 뒤 pid 재사용: 202 는 다른 uid 의 다른 프로세스, 201 은 끝남
        proc("202", status("sh", uid = OTHER_UID))
        File(tmp.root, "201/status").delete()
        assertFalse(reaper.signalIfTarget(201, SIG))
        assertFalse(reaper.signalIfTarget(202, SIG))
        proc("203", status("libpython.so"))
        assertTrue(reaper.signalIfTarget(203, SIG))
        assertEquals(listOf(203 to SIG), sent)
    }

    /** sleep 은 기다리지 않고 기록만 한다. onSignal 로 신호 효과(종료)를 흉내 낸다. */
    private fun timedReaper(
        sent: MutableList<Pair<Int, Int>>,
        sleeps: MutableList<Long>,
        onSignal: (Int, Int) -> Unit = { _, _ -> },
    ) = ProcessReaper(
        logger,
        tmp.root.path,
        myPid = MAIN_PID,
        myUid = APP_UID,
        signal = { pid, sig ->
            sent += pid to sig
            onSignal(pid, sig)
        },
        sleep = { sleeps += it },
    )

    @Test
    fun reap_endsWithoutWaitingWhenTargetsGoneAfterSigterm() {
        val sent = mutableListOf<Pair<Int, Int>>()
        val sleeps = mutableListOf<Long>()
        proc("201", status("libffmpeg.so"))
        val reaper = timedReaper(sent, sleeps) { pid, _ -> File(tmp.root, "$pid/status").delete() }
        assertEquals(0, runBlocking { reaper.reap("t") })
        assertEquals(listOf(201 to SIG), sent)
        assertEquals(emptyList<Long>(), sleeps)
    }

    @Test
    fun reap_sigkillsAfterGraceWhenTargetStays() {
        val sent = mutableListOf<Pair<Int, Int>>()
        val sleeps = mutableListOf<Long>()
        proc("201", status("libffmpeg.so"))
        val reaper = timedReaper(sent, sleeps)
        assertEquals(1, runBlocking { reaper.reap("t") })
        assertEquals(listOf(201 to SIG, 201 to SIGKILL), sent)
        assertEquals(List(30) { 100L } + 500L, sleeps)
    }

    private companion object {
        const val MAIN_PID = 100
        const val OTHER_PID = 300
        const val APP_UID = 10123
        const val OTHER_UID = 10999
        const val SIG = 15
        const val SIGKILL = 9
    }
}
