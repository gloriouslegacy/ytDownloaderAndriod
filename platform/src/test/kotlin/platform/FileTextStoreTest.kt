package io.github.gloriouslegacy.ytdownloader.platform

import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileTextStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val levels = mutableListOf<LogLevel>()
    private val logger =
        object : Logger {
            override fun log(
                level: LogLevel,
                event: String,
                fields: Map<String, Any?>,
            ) {
                levels += level
            }
        }

    private fun store() = FileTextStore(tmp.root.path, logger)

    private fun <T> IoResult<T>.ok(): T = (this as IoResult.Ok).value

    private fun IoResult<*>.error(): IoError = (this as IoResult.Err).error

    @Test
    fun readMissingIsNotFound() =
        runBlocking {
            assertEquals(IoError.NotFound, store().read("settings.json").error())
        }

    @Test
    fun writeThenReadRoundTripsAndOverwrites() =
        runBlocking {
            val s = store()
            s.write("settings.json", """{"schema":1,"a":"한글"}""").ok()
            assertEquals("""{"schema":1,"a":"한글"}""", s.read("settings.json").ok())
            s.write("settings.json", """{"schema":1}""").ok()
            assertEquals("""{"schema":1}""", s.read("settings.json").ok())
            assertEquals(listOf("settings.json"), tmp.root.list()!!.toList())
        }

    @Test
    fun backupMovesToBakAndReplacesOldBak() =
        runBlocking {
            val s = store()
            File(tmp.root, "history.json.bak").writeText("old")
            File(tmp.root, "history.json").writeText("broken{")
            s.backup("history.json").ok()
            assertEquals(IoError.NotFound, s.read("history.json").error())
            assertEquals("broken{", File(tmp.root, "history.json.bak").readText())
        }

    @Test
    fun backupMissingIsNotFound() =
        runBlocking {
            assertEquals(IoError.NotFound, store().backup("history.json").error())
        }

    /** 이름 자리에 비어 있지 않은 폴더를 두면 rename 이 root 에서도 실패한다(권한에 기대지 않음). */
    @Test
    fun writeFailureIsErrAndKeepsOldTarget() =
        runBlocking {
            val target = File(tmp.root, "settings.json")
            target.mkdirs()
            File(target, "old").writeText("old")
            val r = store().write("settings.json", "new")
            assertEquals(IoError.Io, r.error())
            assertTrue(LogLevel.Warn in levels)
            assertEquals("old", File(target, "old").readText())
            assertFalse(tmp.root.list()!!.any { it.endsWith(".tmp") })
        }

    @Test
    fun invalidNamesAreIoErrOnEveryEntry() =
        runBlocking {
            val s = store()
            for (name in listOf("../x", "/abs", "a/b", "a\\b", "..", ".", "", "a\u0000b")) {
                assertEquals(name, IoError.Io, s.read(name).error())
                assertEquals(name, IoError.Io, s.write(name, "x").error())
                assertEquals(name, IoError.Io, s.backup(name).error())
            }
            assertTrue(tmp.root.list()!!.isEmpty())
            assertFalse(File(tmp.root.parentFile, "x").exists())
        }
}
