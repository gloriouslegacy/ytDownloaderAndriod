package io.github.gloriouslegacy.ytdownloader.platform

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import io.github.gloriouslegacy.ytdownloader.rules.RunMarker
import io.github.gloriouslegacy.ytdownloader.rules.RunMarkers
import io.github.gloriouslegacy.ytdownloader.rules.RunMode
import io.github.gloriouslegacy.ytdownloader.rules.YtDlpArgs
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * #P0 스모크(docs/design/download-pipeline.md '확인 대기' 8가지). 인자는 core `YtDlpArgs.build` 그대로, 마커는 `RunMarkers.parse`.
 * 결과는 Logcat 태그 `ytd-smoke` 의 `smoke check=<n> variant= pass= evidence=` 줄. assert 는 "실행됨" 수준 — 판정은 문서 결과 절.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PipelineSmokeTest {
    private class Run(
        val lines: List<String>,
        val exit: Int?,
        val workDir: File,
    ) {
        val markerLines = lines.filter { it.startsWith(RunMarkers.PREFIX) }
        val markers = markerLines.mapNotNull(RunMarkers::parse)
        val entries = markers.filterIsInstance<RunMarker.Entry>()
        val files = markers.filterIsInstance<RunMarker.File>()

        fun has(regex: Regex) = lines.any { regex.containsMatchIn(it) }
    }

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val libDir = File(ctx.applicationInfo.nativeLibraryDir)
    private val ytdlpFile = File(ctx.noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp")
    private val device = if (Build.SUPPORTED_ABIS[0].startsWith("x86")) "emu${Build.VERSION.SDK_INT}" else "arm64"
    private val tools = ToolPaths(ffmpeg = File(libDir, "libffmpeg.so").path, quickJs = File(libDir, "libqjs.so").path)

    @Test
    fun p0_bundled() {
        initTools()
        checkAll("bundled")
    }

    /** spike S9 처럼 공식 2026.11.23 으로 교체해 같은 8가지를 본 뒤 동봉 원본을 되돌린다. */
    @Test
    fun p1_official() {
        initTools()
        val orig = File(ytdlpFile.parentFile, "yt-dlp.orig")
        ytdlpFile.copyTo(orig, overwrite = true)
        try {
            val candidate = File(ytdlpFile.parentFile, "yt-dlp.new")
            if (fetch(OFFICIAL_YTDLP, candidate)) {
                Files.move(candidate.toPath(), ytdlpFile.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
                checkAll("official")
            }
        } finally {
            Files.move(orig.toPath(), ytdlpFile.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        }
    }

    private fun checkAll(variant: String) {
        val versionLines = exec("$variant-version", listOf("--ignore-config", "--version"), VERSION_TIMEOUT_S).first
        val version = versionLines.firstOrNull(VERSION::matches)
        val single = probe(variant, "single", VIDEO_URL, Format.BEST)
        val mp3 = probe(variant, "mp3", VIDEO_URL, Format.MP3)
        val playlist = probe(variant, "playlist", PLAYLIST_URL, Format.BEST)
        val channel = probe(variant, "channel", CHANNEL_URL, Format.BEST)
        val entries = run(variant, "entries", RunMode.Entries(listOf(BAD_URL, VIDEO_URL, ENTRY_URL)), Format.AUDIO)
        val all = listOf(single, mp3, playlist, channel, entries)
        val s = single.entries.singleOrNull()
        val p = playlist.entries.firstOrNull()
        check(variant, 1, single.has(PROGRESS) && single.has(MERGER) && mp3.has(EXTRACT) && entries.has(PROGRESS)) {
            "progress=${single.has(PROGRESS)} merger=${single.has(MERGER)} extract=${mp3.has(EXTRACT)} " +
                "entries_progress=${entries.has(PROGRESS)}"
        }
        check(variant, 2, s?.type == "video" && playlist.entries.size == MAX_N && playlist.entries.all { it.type == "url" }) {
            "single=${single.entries.map { it.type }} playlist=${playlist.entries.map { it.type }} " +
                "pl_title=\"${p?.playlistTitle}\" pl_uploader=\"${p?.playlistUploader}\" n_entries=${p?.nEntries} " +
                "idx=${playlist.entries.map { it.playlistIndex }}"
        }
        check(variant, 3, s?.ext == "mp4") { "entry_ext=${s?.ext} acodec=${s?.acodec} mp3_entry_ext=${mp3.entries.map { it.ext }}" }
        check(variant, 4, finalFile(single, "mp4") && finalFile(mp3, "mp3")) {
            "single=${describe(single)} mp3=${describe(mp3)}"
        }
        check(variant, 5, all.all { it.markerLines.size == it.markers.size } && all.sumOf { it.markers.size } > 0) {
            "marker_lines=${all.map { it.markerLines.size }} parsed=${all.map { it.markers.size }}"
        }
        check(variant, 6, single.exit == 0 && single.files.size == 1) { "exit=${single.exit} files=${single.files.size}" }
        check(variant, 7, channel.entries.isNotEmpty() && channel.entries.all { it.url.orEmpty().contains("watch?v=") }) {
            "exit=${channel.exit} types=${channel.entries.map { it.type }} urls=${channel.entries.map { it.url }} " +
                "titles=${channel.entries.map { it.title }} pl_title=\"${channel.entries.firstOrNull()?.playlistTitle}\""
        }
        // 계속 진행 = 첫 ERROR 줄 뒤에 FILE 마커가 있다
        val firstError = entries.lines.indexOfFirst(ERROR::containsMatchIn)
        val lastFile = entries.lines.indexOfLast { it.startsWith(RunMarkers.FILE_HEAD) }
        check(variant, 8, firstError >= 0 && lastFile > firstError) {
            "exit=${entries.exit} errors=${entries.lines.filter(ERROR::containsMatchIn)} " +
                "files=${entries.files.map { "${it.id}.${it.ext}" }} acodec=${entries.entries.map { it.acodec }}"
        }
        report("$variant-summary", version != null, 0, "version=$version")
        all.forEach { it.workDir.deleteRecursively() }
        assertTrue(version != null && all.all { it.lines.isNotEmpty() })
    }

    /** after_move 의 filepath 가 실제로 있고(작업 폴더 바로 아래, temp 아님) 확장자가 최종값인가. */
    private fun finalFile(
        run: Run,
        ext: String,
    ): Boolean {
        val f = run.files.singleOrNull() ?: return false
        val path = File(f.filepath ?: return false)
        return f.ext == ext && path.extension == ext && path.exists() && path.parentFile == run.workDir
    }

    private fun describe(run: Run) =
        run.files.joinToString(";") { "ext=${it.ext} path=${it.filepath} exists=${it.filepath?.let { p -> File(p).exists() }}" } +
            " dir=\"${run.workDir.listFiles().orEmpty().joinToString(",") { "${it.name}:${it.length()}" }}\""

    private fun probe(
        variant: String,
        name: String,
        url: String,
        format: Format,
    ) = run(variant, name, RunMode.Probe(url), format)

    private fun run(
        variant: String,
        name: String,
        mode: RunMode,
        format: Format,
    ): Run {
        val step = "$variant-$name"
        val work = File(ctx.noBackupFilesDir, "work/p0-$step").apply { deleteRecursively() }
        val options = ItemOptions(format, Subs(false, "en"), thumbnail = false, structured = false, maxN = MAX_N, singleOnly = false)
        val args = YtDlpArgs.build(mode, options, tools, work.path)
        Log.i(TAG, "smoke-args step=$step args=\"${YtDlpArgs.maskForLog(args).joinToString(" ")}\"")
        val (lines, exit) = exec(step, args, DL_TIMEOUT_S)
        return Run(lines, exit, work)
    }

    /** 라이브러리 execute 를 스레드에서, 시간 안에 안 끝나면 destroyProcessById. 줄은 모두 Logcat 에. */
    private fun exec(
        step: String,
        args: List<String>,
        timeoutS: Long,
    ): Pair<List<String>, Int?> {
        val lines: MutableList<String> = Collections.synchronizedList(mutableListOf())
        var exit: Int? = null
        var error: String? = null
        val start = SystemClock.elapsedRealtime()
        val t =
            thread {
                try {
                    val request = YoutubeDLRequest(emptyList<String>()).addCommands(args)
                    exit = YoutubeDL.getInstance().execute(request, step, true) { _, _, line -> lines += line }.exitCode
                } catch (e: Exception) {
                    // 측정 경계: 종료 코드≠0(YoutubeDLException)·취소도 기록 대상
                    error = "${e.javaClass.simpleName}:${e.message?.take(ERR_CHARS)}"
                }
            }
        t.join(TimeUnit.SECONDS.toMillis(timeoutS))
        if (t.isAlive) {
            YoutubeDL.getInstance().destroyProcessById(step)
            t.join(JOIN_MS)
            error = "timeout $error"
        }
        val snapshot = synchronized(lines) { lines.toList() }
        snapshot.forEach { Log.i(TAG, "smoke-line step=$step text=$it") }
        val ms = SystemClock.elapsedRealtime() - start
        report(step, exit == 0, ms, "exit=$exit lines=${snapshot.size} err=\"${error?.replace('\n', ' ')}\"")
        // 종료 코드≠0 이면 라이브러리가 YoutubeDLException 을 던져 exit 는 null(err 에 기록)
        return snapshot to exit
    }

    private fun fetch(
        url: String,
        file: File,
    ): Boolean {
        val start = SystemClock.elapsedRealtime()
        val error =
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = HTTP_TIMEOUT_MS
                conn.readTimeout = HTTP_TIMEOUT_MS
                try {
                    conn.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                } finally {
                    conn.disconnect()
                }
                null
            } catch (e: IOException) {
                // 측정 경계: 받기 실패도 기록 대상
                "${e.javaClass.simpleName}:${e.message}"
            }
        report("fetch", error == null, SystemClock.elapsedRealtime() - start, "bytes=${file.length()} err=\"$error\"")
        return error == null
    }

    private fun check(
        variant: String,
        n: Int,
        pass: Boolean,
        evidence: () -> String,
    ) = Log.i(TAG, "smoke check=$n variant=$variant device=$device pass=$pass evidence=\"${evidence()}\"")

    private fun initTools() {
        YoutubeDL.getInstance().init(ctx)
        FFmpeg.getInstance().init(ctx)
    }

    private fun report(
        step: String,
        ok: Boolean,
        ms: Long,
        detail: String,
    ) = Log.i(TAG, "smoke step=$step device=$device ok=$ok ms=$ms $detail")

    private companion object {
        const val TAG = "ytd-smoke"
        const val VIDEO_URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"
        const val ENTRY_URL = "https://www.youtube.com/watch?v=RlJy2Kt8Be0"
        const val BAD_URL = "https://www.youtube.com/watch?v=xxxxxxxxxxx"
        const val PLAYLIST_URL = "https://www.youtube.com/playlist?list=PLBB231211A4F62143"
        const val CHANNEL_URL = "https://www.youtube.com/@jawed"
        const val OFFICIAL_YTDLP = "https://github.com/yt-dlp/yt-dlp/releases/download/2026.11.23/yt-dlp"
        const val MAX_N = 3
        const val VERSION_TIMEOUT_S = 20L
        const val DL_TIMEOUT_S = 240L
        const val JOIN_MS = 10_000L
        const val HTTP_TIMEOUT_MS = 15_000
        const val ERR_CHARS = 300
        val VERSION = Regex("^\\d{4}\\.\\d{2}\\.\\d{2}.*")
        val PROGRESS = Regex("^\\[download\\]\\s+\\d+(?:\\.\\d+)?%")
        val MERGER = Regex("^\\[Merger\\]")
        val EXTRACT = Regex("^\\[ExtractAudio\\]")
        val ERROR = Regex("^ERROR:")
    }
}
