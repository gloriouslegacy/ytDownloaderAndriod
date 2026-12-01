package io.github.gloriouslegacy.ytdownloader.platform

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * MediaStoreSaver 스모크(F6·F8 T8.4, spike S7): 권한 없이 저장·자기 파일 exists·isAlive, 실패·취소 시 pending 행 삭제.
 * 실행마다 새 이름(tag)을 써서 이전 실행 파일과 겹치지 않게 하고, 만든 행은 끝에 지운다.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R) // QUERY_ARG_MATCH_PENDING
class MediaStoreSmokeTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver: ContentResolver = ctx.contentResolver
    private val tag = "smoke-${System.currentTimeMillis()}"
    private val work = File(ctx.cacheDir, "work-$tag").apply { mkdirs() }
    private val saver = MediaStoreSaver(resolver, work.path, LogcatLogger())
    private val audio = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    @Test
    fun savesS7TableAndSeesOwnFiles(): Unit =
        runBlocking {
            val cases =
                listOf(
                    Triple("Movies/ytDownloader/스모크/재생목록/", "mp4", "video/mp4"),
                    Triple(MUSIC, "mp3", "audio/mpeg"),
                    Triple(MUSIC, "flac", "audio/flac"),
                    Triple(MUSIC, "m4a", "audio/mp4"),
                    Triple(MUSIC, "opus", "audio/ogg"),
                    Triple(MUSIC, "mka", "audio/x-matroska"),
                )
            for ((rel, ext, mime) in cases) {
                val name = "$tag.$ext"
                assertEquals(IoResult.Ok(false), saver.exists(rel, name))
                val uri = (saver.save(sample(name).path, rel, name, mime) as IoResult.Ok).value
                assertEquals("$ext exists", IoResult.Ok(true), saver.exists(rel, name))
                assertEquals("$ext alive", IoResult.Ok(true), saver.isAlive(uri))
                assertEquals(1, resolver.delete(Uri.parse(uri), null, null))
                assertEquals("$ext deleted", IoResult.Ok(false), saver.isAlive(uri))
            }
        }

    @Test
    fun rejectedSaveLeavesNoRow(): Unit =
        runBlocking {
            val webm = "$tag.webm"
            assertTrue(saver.save(sample(webm).path, MUSIC, webm, "audio/webm") is IoResult.Err)
            assertEquals(0, rowsWithPending(audio, MUSIC, webm))
            assertTrue(saver.save(sample(webm).path, "Download/ytDownloader/", webm, "video/webm") is IoResult.Err)
            assertTrue(saver.exists("Download/ytDownloader/", webm) is IoResult.Err)
        }

    @Test
    fun copyFailureDeletesPendingRow(): Unit =
        runBlocking {
            val name = "$tag-missing.mp3"
            val result = saver.save(File(work, name).path, MUSIC, name, "audio/mpeg")
            assertEquals(IoError.NotFound, (result as IoResult.Err).error)
            assertEquals(0, rowsWithPending(audio, MUSIC, name))
        }

    /** FIFO 원본: 쓰기 쪽이 열리면 saver 가 행을 만들고 원본을 연 뒤다 → pending 행 확인 → 취소 → 한 덩어리 써서 복사 루프를 깨운다. */
    @Test(timeout = CANCEL_TIMEOUT_MS)
    fun cancelDeletesPendingRow(): Unit =
        runBlocking {
            val name = "$tag-cancel.mp3"
            val fifo = File(work, "$tag.fifo")
            Os.mkfifo(fifo.path, FIFO_MODE)
            val job = launch(Dispatchers.IO) { saver.save(fifo.path, MUSIC, name, "audio/mpeg") }
            FileOutputStream(fifo).use { out ->
                assertEquals("pending row while copying", 1, rowsWithPending(audio, MUSIC, name))
                job.cancel()
                out.write(ByteArray(CHUNK_BYTES))
            }
            job.join()
            assertEquals(0, rowsWithPending(audio, MUSIC, name))
        }

    @After
    fun cleanUp() {
        work.deleteRecursively()
    }

    /** 작업 폴더 밖 파일, 작업 폴더 안에서 그 파일을 가리키는 링크 — 둘 다 거부되고 행이 남지 않아야 한다. */
    @Test
    fun rejectsLinkAndOutsideSource(): Unit =
        runBlocking {
            val outside = File(ctx.cacheDir, "$tag-outside.mp3").apply { writeBytes(ByteArray(CHUNK_BYTES)) }
            val link = File(work, "$tag-link.mp3")
            Os.symlink(outside.path, link.path)
            for (src in listOf(outside, link)) {
                assertTrue(src.name, saver.save(src.path, MUSIC, src.name, "audio/mpeg") is IoResult.Err)
                assertEquals(src.name, 0, rowsWithPending(audio, MUSIC, src.name))
            }
            assertTrue(saver.save("${work.path}/a\u0000b.mp3", MUSIC, "$tag-nul.mp3", "audio/mpeg") is IoResult.Err)
            outside.delete()
        }

    private fun sample(name: String): File = File(work, name).apply { writeBytes(ByteArray(CHUNK_BYTES) { it.toByte() }) }

    private fun rowsWithPending(
        collection: Uri,
        rel: String,
        name: String,
    ): Int {
        val args =
            Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaColumns.RELATIVE_PATH}=? AND ${MediaColumns.DISPLAY_NAME}=?")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(rel, name))
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }
        return resolver.query(collection, arrayOf(MediaColumns._ID), args, null)?.use { it.count } ?: -1
    }

    private companion object {
        const val MUSIC = "Music/ytDownloader/"
        const val CHUNK_BYTES = 4096
        const val FIFO_MODE = 384 // 0600
        const val CANCEL_TIMEOUT_MS = 30_000L
    }
}
