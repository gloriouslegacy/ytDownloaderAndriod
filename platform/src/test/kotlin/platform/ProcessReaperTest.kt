package io.github.gloriouslegacy.ytdownloader.platform

import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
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

    private companion object {
        const val MAIN_PID = 100
        const val OTHER_PID = 300
        const val APP_UID = 10123
        const val OTHER_UID = 10999
    }
}
