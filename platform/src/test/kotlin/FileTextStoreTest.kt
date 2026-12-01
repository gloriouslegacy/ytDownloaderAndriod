package io.github.gloriouslegacy.ytdownloader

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

    @Test
    fun writeFailureIsErrAndKeepsOldFile() =
        runBlocking {
            File(tmp.root, "settings.json").writeText("old")
            tmp.root.setWritable(false)
            try {
                val r = store().write("settings.json", "new")
                assertEquals(IoError.Io, r.error())
                assertTrue(LogLevel.Warn in levels)
            } finally {
                tmp.root.setWritable(true)
            }
            assertEquals("old", File(tmp.root, "settings.json").readText())
            assertFalse(tmp.root.list()!!.any { it.endsWith(".tmp") })
        }
}
