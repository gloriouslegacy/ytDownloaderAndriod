package io.github.gloriouslegacy.ytdownloader.platform

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections

/**
 * #P6 스모크(docs/design/download-pipeline.md 분할안 P6, F1·F5·F6·F7·F8): 실제 PlatformPorts + Engine 으로 단일 영상 1개를
 * 도구 준비 → 다운로드 → MediaStore 저장 → 작업 폴더 비움까지, 이어서 같은 URL 재추가(이미 있음)·AUDIO 저장.
 * 단계마다 Logcat 태그 `ytd-smoke` 의 `smoke step=<이름> ok= ms= …` 한 줄. 만든 MediaStore 행·설정·기록은 앞뒤로 지운다.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class EndToEndSmokeTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver: ContentResolver = ctx.contentResolver
    private val paths = PlatformPorts.paths(ctx)
    private val created = mutableListOf<String>()

    @Test
    fun singleVideoAndAudioEndToEnd(): Unit =
        runBlocking {
            cleanUp()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val ports = PlatformPorts.create(ctx)
            val engine = Engine(ports, paths, "smoke", scope)
            val running: MutableList<ItemState.Running> = Collections.synchronizedList(mutableListOf())
            scope.launch { engine.queue.collect { v -> v.items.mapNotNullTo(running) { it.state as? ItemState.Running } } }
            try {
                engine.start()
                step("tools", TOOLS_TIMEOUT_MS) {
                    val s = engine.tools.first { it == ToolsState.Ready || it is ToolsState.Failed }
                    assertEquals(ToolsState.Ready, s)
                    "state=$s versions=${engine.toolVersions.value?.versions}"
                }
                val video = download(engine, "best", running)
                val loc = (video.state as ItemState.Done).location
                step("best-mediastore", 0) {
                    assertTrue(!(video.state as ItemState.Done).alreadyExists)
                    assertTrue(loc.path, loc.path.startsWith("Movies/ytDownloader/") && loc.path.endsWith(".mp4"))
                    checkRow(ports.media.isAlive(loc.uri!!), loc.uri!!)
                }
                step("history", WAIT_MS) {
                    val h = engine.history.first { it.isNotEmpty() }
                    assertEquals(1, h.size)
                    assertTrue(h[0].failure == null && h[0].location != null)
                    "size=${h.size} title=\"${h[0].title}\" location=${h[0].location}"
                }
                step("workdir-empty", WAIT_MS) {
                    while (workFiles().isNotEmpty()) delay(POLL_MS)
                    "left=${workFiles()}"
                }
                val again = download(engine, "again", running)
                step("again-exists", 0) {
                    val done = again.state as ItemState.Done
                    assertTrue(done.alreadyExists)
                    "location=${done.location}"
                }
                engine.updateSettings { it.copy(format = Format.AUDIO) }
                val audio = download(engine, "audio", running)
                step("audio-mediastore", 0) {
                    val a = (audio.state as ItemState.Done).location
                    assertTrue(a.path, a.path.startsWith("Music/ytDownloader/") && (a.path.endsWith(".opus") || a.path.endsWith(".mka")))
                    checkRow(ports.media.isAlive(a.uri!!), a.uri!!)
                }
                step("running-seen", 0) {
                    val seen = synchronized(running) { running.toList() }
                    assertTrue(seen.isNotEmpty())
                    "count=${seen.size} stages=${seen.map { it.stage }.distinct()} " +
                        "max_percent=${seen.mapNotNull { it.progress?.percent }.maxOrNull()} first=${seen.first()}"
                }
            } finally {
                scope.cancel()
                cleanUp()
            }
        }

    /** 도구 교체 중(거부)이면 기다렸다 다시 넣고, 새 항목이 Done·Failed 가 될 때까지 기다린다. Done 이 아니면 실패. */
    private suspend fun download(
        engine: Engine,
        name: String,
        running: MutableList<ItemState.Running>,
    ): QueueItem {
        running.clear()
        var id: Long? = null
        step("$name-enqueue", WAIT_MS) {
            while (id == null) {
                engine.queue.first { !it.toolGate }
                val before = engine.queue.value.items.size
                if (engine.enqueue(VIDEO_URL, Origin.App).rejected) continue
                id =
                    engine.queue
                        .first { it.items.size > before }
                        .items
                        .last()
                        .id.value
            }
            "id=$id format=${engine.settings.value.format}"
        }
        var item: QueueItem? = null
        step("$name-done", DOWNLOAD_TIMEOUT_MS) {
            val done =
                engine.queue
                    .first { v -> v.items.any { it.id.value == id && (it.state is ItemState.Done || it.state is ItemState.Failed) } }
                    .items
                    .first { it.id.value == id }
            item = done
            assertTrue("state=${done.state}", done.state is ItemState.Done)
            "title=\"${done.title}\" state=${done.state} running_seen=${running.size}"
        }
        return item!!
    }

    /** location.uri 의 MediaStore 행이 살아 있고 크기 > 0. 정리 목록에 넣는다. */
    private fun checkRow(
        alive: IoResult<Boolean>,
        uri: String,
    ): String {
        created += uri
        assertEquals(IoResult.Ok(true), alive)
        val columns = arrayOf(MediaColumns.DISPLAY_NAME, MediaColumns.RELATIVE_PATH, MediaColumns.SIZE)
        val row =
            resolver.query(Uri.parse(uri), columns, null, null)?.use { c ->
                if (c.moveToFirst()) Triple(c.getString(0), c.getString(1), c.getLong(2)) else null
            }
        assertNotNull("row $uri", row)
        val (name, rel, size) = row!!
        assertTrue("size=$size", size > 0)
        return "uri=$uri rel=$rel name=\"$name\" size=$size"
    }

    private fun workFiles(): List<String> =
        File(paths.workDir)
            .walkTopDown()
            .drop(1)
            .map { it.path }
            .toList()

    /** 이전 실행이 남긴 같은 제목 행·설정·기록·작업 폴더를 지운다(자기 행만 지워진다). */
    private fun cleanUp() {
        created.forEach { resolver.delete(Uri.parse(it), null, null) }
        created.clear()
        for ((collection, rel) in listOf(VIDEO to "Movies/ytDownloader/", AUDIO to "Music/ytDownloader/")) {
            val args =
                Bundle().apply {
                    val where = "${MediaColumns.RELATIVE_PATH}=? AND ${MediaColumns.DISPLAY_NAME} LIKE ?"
                    putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where)
                    putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(rel, "$TITLE%"))
                    putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
                }
            val n = resolver.delete(collection, args)
            Log.i(TAG, "smoke step=cleanup rel=$rel deleted=$n")
        }
        listOf("settings.json", "settings.json.bak", "history.json", "history.json.bak").forEach { File(paths.filesDir, it).delete() }
        File(paths.workDir).deleteRecursively()
    }

    private suspend fun step(
        name: String,
        timeoutMs: Long,
        body: suspend () -> String,
    ) {
        val start = SystemClock.elapsedRealtime()
        val evidence =
            try {
                if (timeoutMs > 0) withTimeout(timeoutMs) { body() } else body()
            } catch (e: Throwable) {
                // 측정 경계: 실패 단계·사유를 한 줄 남기고 테스트 실패로 다시 던진다
                Log.e(TAG, "smoke step=$name ok=false ms=${SystemClock.elapsedRealtime() - start} error=\"$e\"", e)
                throw e
            }
        Log.i(TAG, "smoke step=$name ok=true ms=${SystemClock.elapsedRealtime() - start} $evidence")
    }

    private companion object {
        const val TAG = "ytd-smoke"
        const val VIDEO_URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"
        const val TITLE = "Me at the zoo"
        const val TOOLS_TIMEOUT_MS = 60_000L
        const val DOWNLOAD_TIMEOUT_MS = 180_000L
        const val WAIT_MS = 60_000L
        const val POLL_MS = 200L
        val VIDEO: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val AUDIO: Uri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
}
