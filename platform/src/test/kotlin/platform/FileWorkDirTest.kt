package io.github.gloriouslegacy.ytdownloader.platform

import io.github.gloriouslegacy.ytdownloader.model.ItemId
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
import java.nio.file.Files

class FileWorkDirTest {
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

    private val id = ItemId(7)

    private fun root() = File(tmp.root, "work")

    private fun workDir() = FileWorkDir(root().path, logger)

    private fun <T> IoResult<T>.ok(): T = (this as IoResult.Ok).value

    /** 항목 폴더에 완성 파일 1개, tmp 에 .part 1개를 만든다. */
    private fun seed(dir: File) {
        File(dir, "abc.mp4").writeText("done")
        File(dir, "tmp").mkdirs()
        File(dir, "tmp/abc.mp4.part").writeText("partial")
    }

    @Test
    fun itemDirCreatesSamePathUnderRoot() =
        runBlocking {
            val wd = workDir()
            val path = wd.itemDir(id).ok()
            assertEquals(File(root(), "7").absolutePath, path)
            assertTrue(File(path).isDirectory)
            assertEquals(path, wd.itemDir(id).ok())
        }

    @Test
    fun clearPartialsKeepsOutputs() =
        runBlocking {
            val wd = workDir()
            val dir = File(wd.itemDir(id).ok())
            seed(dir)
            wd.clearPartials(id).ok()
            assertFalse(File(dir, "tmp").exists())
            assertTrue(File(dir, "abc.mp4").exists())
        }

    @Test
    fun outputsListsFinishedFilesOnly() =
        runBlocking {
            val wd = workDir()
            val dir = File(wd.itemDir(id).ok())
            seed(dir)
            File(dir, "abc.jpg").writeText("thumb")
            val expected = listOf(File(dir, "abc.jpg").absolutePath, File(dir, "abc.mp4").absolutePath)
            assertEquals(expected, wd.outputs(id).ok())
        }

    @Test
    fun symlinkToOutsideFileIsNotOutputAndSurvivesDelete() =
        runBlocking {
            val wd = workDir()
            val dir = File(wd.itemDir(id).ok())
            val outside = File(tmp.root, "outside.txt").apply { writeText("keep") }
            Files.createSymbolicLink(File(dir, "link.mp4").toPath(), outside.toPath())
            File(dir, "abc.mp4").writeText("done")
            assertEquals(listOf(File(dir, "abc.mp4").absolutePath), wd.outputs(id).ok())
            wd.delete(id).ok()
            assertFalse(dir.exists())
            assertEquals("keep", outside.readText())
        }

    @Test
    fun outputsOfMissingItemIsNotFound() =
        runBlocking {
            val r = workDir().outputs(id)
            assertEquals(IoError.NotFound, (r as IoResult.Err).error)
            assertTrue(LogLevel.Warn in levels)
        }

    @Test
    fun deleteRemovesOnlyThatItem() =
        runBlocking {
            val wd = workDir()
            seed(File(wd.itemDir(id).ok()))
            val other = File(wd.itemDir(ItemId(8)).ok())
            wd.delete(id).ok()
            assertFalse(File(root(), "7").exists())
            assertTrue(other.isDirectory)
            assertEquals(Unit, wd.delete(id).ok())
        }

    @Test
    fun deleteAllClearsEverythingAndItemDirStillWorks() =
        runBlocking {
            val wd = workDir()
            seed(File(wd.itemDir(id).ok()))
            seed(File(wd.itemDir(ItemId(8)).ok()))
            wd.deleteAll().ok()
            assertFalse(root().exists())
            assertTrue(File(wd.itemDir(id).ok()).isDirectory)
        }

    @Test
    fun deleteAllOnMissingRootIsOk() =
        runBlocking {
            assertEquals(Unit, workDir().deleteAll().ok())
        }

    @Test
    fun itemDirFailureIsErrValue() =
        runBlocking {
            root().writeText("not a dir")
            val r = workDir().itemDir(id)
            assertEquals(IoError.Io, (r as IoResult.Err).error)
            assertTrue(LogLevel.Warn in levels)
        }
}
