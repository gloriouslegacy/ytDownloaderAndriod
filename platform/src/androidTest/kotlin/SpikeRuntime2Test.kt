package io.github.gloriouslegacy.ytdownloader.platform

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * spike S5·S7·S9·S10 (docs/design/spike-runtime.md). 결과는 Logcat 태그 `ytd-spike` 의 key=value 줄,
 * assert 는 "실행됨" 수준만 — 통과/실패 판정은 문서 결과 절에서 한다.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class SpikeRuntime2Test {
    private class Job(
        val id: String,
    ) {
        val lines: MutableList<String> = Collections.synchronizedList(mutableListOf())

        @Volatile var exit: Int? = null

        @Volatile var error: String? = null
        lateinit var thread: Thread

        fun first(regex: Regex) = synchronized(lines) { lines.firstOrNull { regex.containsMatchIn(it) } }
    }

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val libDir = File(ctx.applicationInfo.nativeLibraryDir)
    private val pkgDir = File(ctx.noBackupFilesDir, "youtubedl-android/packages")
    private val ytdlpFile = File(ctx.noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp")
    private val device = if (Build.SUPPORTED_ABIS[0].startsWith("x86")) "emu${Build.VERSION.SDK_INT}" else "arm64"
    private val base = listOf("--ignore-config", "-v", "--no-playlist", "--newline", "--socket-timeout", "15")

    @Test
    fun s05_killAndLeftover() {
        initTools()
        killAt("S5-download", listOf("-f", "w", "-r", "30K"), PROGRESS, "python")
        killAt("S5-merge", listOf("-f", "wv*+wa/w", "--ppa", "Merger+ffmpeg_o:-c:v mpeg4 -vf scale=3840:2160"), MERGER, "ffmpeg")
        val mp3 = listOf("-f", "wa", "-x", "--audio-format", "mp3", "--ppa", "ExtractAudio+ffmpeg_i:-stream_loop 200")
        killAt("S5-mp3", mp3, EXTRACT, "ffmpeg")
    }

    /** trigger 줄이 나오고 target 자식이 보이면 destroyProcessById → 3초+여유 → 잔존 수, 남으면 리퍼. */
    private fun killAt(
        step: String,
        args: List<String>,
        trigger: Regex,
        target: String,
    ) {
        val work = File(ctx.noBackupFilesDir, "work/$step").apply { deleteRecursively() }
        val hit = CountDownLatch(1)
        val cmd = base + args + listOf("-o", "$work/%(id)s.%(ext)s", "--", VIDEO_URL)
        val job = start(step, cmd) { if (trigger.containsMatchIn(it)) hit.countDown() }
        val triggered = hit.await(TRIGGER_TIMEOUT_S, TimeUnit.SECONDS)
        val targetSeen = waitUntil(TARGET_WAIT_MS) { children().any { it.second.contains(target) } }
        val before = children()
        val start = SystemClock.elapsedRealtime()
        val destroyed = YoutubeDL.getInstance().destroyProcessById(step)
        Thread.sleep(KILL_GRACE_MS)
        val leftover = children()
        val afterReaper = if (leftover.isEmpty()) emptyList() else reap()
        val ms = SystemClock.elapsedRealtime() - start
        job.thread.join(JOIN_MS)
        val workDeleted = work.deleteRecursively()
        record(step, job)
        report(
            "$step-summary",
            triggered && targetSeen && afterReaper.isEmpty() && workDeleted,
            ms,
            "triggered=$triggered target_seen=$targetSeen before=\"${names(before)}\" destroyed=$destroyed " +
                "leftover=${leftover.size} leftover_names=\"${names(leftover)}\" after_reaper=${afterReaper.size} " +
                "work_deleted=$workDeleted pstree=${File("/system/bin/pstree").exists()} job_alive=${job.thread.isAlive}",
        )
        assertTrue(job.lines.isNotEmpty() || job.error != null)
    }

    /** ProcessReaper 시험: 앱 uid 자식 SIGTERM → 3초 → 남은 것 SIGKILL, 남은 목록 반환. */
    private fun reap(): List<Pair<Int, String>> {
        children().forEach { Process.sendSignal(it.first, SIGTERM) }
        Thread.sleep(REAP_GRACE_MS)
        children().forEach { Process.sendSignal(it.first, Process.SIGNAL_KILL) }
        Thread.sleep(POLL_MS)
        return children()
    }

    /** `/proc` 스캔: 같은 uid·좀비 아님·이름이 python/ffmpeg/ffprobe/qjs 인 프로세스(이 프로세스 제외). */
    private fun children(): List<Pair<Int, String>> =
        File("/proc").listFiles().orEmpty().mapNotNull { dir ->
            val pid = dir.name.toIntOrNull()?.takeIf { it != Process.myPid() } ?: return@mapNotNull null
            // 스캔 중 끝난 프로세스는 파일이 사라진다 — 대상 아님으로 본다
            val status = runCatching { File(dir, "status").readLines() }.getOrNull() ?: return@mapNotNull null
            val comm = runCatching { File(dir, "comm").readText().trim() }.getOrNull() ?: return@mapNotNull null
            val uid =
                status
                    .firstOrNull { it.startsWith("Uid:") }
                    ?.split(WS)
                    ?.getOrNull(1)
                    ?.toIntOrNull()
            val zombie = status.any { it.startsWith("State:") && it.contains("Z") }
            (pid to comm).takeIf { uid == Process.myUid() && !zombie && CHILD.containsMatchIn(comm) }
        }

    @Test
    fun s07_mediaStore() {
        initTools()
        val video = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val audio = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val sine = listOf("-f", "lavfi", "-i", "sine=d=1")
        val cases =
            listOf(
                Triple(video, "mp4" to "video/mp4", listOf("-f", "lavfi", "-i", "testsrc=d=1:s=160x120", "-c:v", "mpeg4")),
                Triple(audio, "mp3" to "audio/mpeg", sine + listOf("-c:a", "libmp3lame")),
                Triple(audio, "flac" to "audio/flac", sine + listOf("-c:a", "flac")),
                Triple(audio, "m4a" to "audio/mp4", sine + listOf("-c:a", "aac")),
                Triple(audio, "webm" to "audio/webm", sine + listOf("-c:a", "libopus")),
                Triple(audio, "opus" to "audio/ogg", sine + listOf("-c:a", "libopus")),
                Triple(audio, "opus" to "audio/opus", sine + listOf("-c:a", "libopus")),
                // audio/webm 거부 시 대안 후보(A7): video/webm mime·mka remux·Download 컬렉션
                Triple(audio, "webm" to "video/webm", sine + listOf("-c:a", "libopus")),
                Triple(audio, "mka" to "audio/x-matroska", sine + listOf("-c:a", "libopus")),
                Triple(downloads, "webm" to "audio/webm", sine + listOf("-c:a", "libopus")),
            )
        val results =
            cases.map { (collection, type, ffArgs) ->
                val dir =
                    when (collection) {
                        video -> "Movies/ytDownloader/채널/재생목록/"
                        downloads -> "Download/ytDownloader/"
                        else -> "Music/ytDownloader/"
                    }
                insert(collection, dir, type.first, type.second, ffArgs)
            }
        report("S7", results.all { it }, 0, "ok=${results.count { it }}/${results.size}")
    }

    private fun insert(
        collection: Uri,
        dir: String,
        ext: String,
        mime: String,
        ffArgs: List<String>,
    ): Boolean {
        val step = "S7-${dir.substringBefore('/')}-$ext-${mime.substringAfter('/')}"
        val name = "spike-s7-${mime.substringAfter('/')}.$ext"
        val sample = File(ctx.cacheDir, "s7/$name").apply { parentFile?.mkdirs() }
        val encoded = ffmpegExit(ffArgs + listOf("-y", sample.path)) == 0
        if (!encoded) sample.writeBytes(ByteArray(DUMMY_BYTES) { it.toByte() })
        val resolver = ctx.contentResolver
        val preVisible = find(collection, dir, name) != null
        val start = SystemClock.elapsedRealtime()
        val values =
            ContentValues().apply {
                put(MediaColumns.DISPLAY_NAME, name)
                put(MediaColumns.MIME_TYPE, mime)
                put(MediaColumns.RELATIVE_PATH, dir)
                put(MediaColumns.IS_PENDING, 1)
            }
        var stage = "insert"
        val outcome =
            try {
                val uri = resolver.insert(collection, values) ?: error("insert returned null")
                stage = "write"
                resolver.openOutputStream(uri)?.use { out -> sample.inputStream().use { it.copyTo(out) } } ?: error("no stream")
                val pendingVisible = find(collection, dir, name) != null
                stage = "publish"
                val published = resolver.update(uri, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
                val row = describe(uri)
                val stored = row?.get(0).orEmpty()
                "uri=$uri pending_visible=$pendingVisible published=$published stored=\"${row?.joinToString("|")}\" " +
                    "exists_after=${find(collection, row?.get(1) ?: dir, stored) != null}"
            } catch (e: Exception) {
                // 측정 경계: 거부(IllegalArgumentException 등)도 기록 대상
                "err=\"${e.javaClass.simpleName}:${e.message?.take(ERR_CHARS)}\""
            }
        val ok = outcome.contains("exists_after=true")
        report(step, ok, SystemClock.elapsedRealtime() - start, "stage=$stage encoded=$encoded pre_visible=$preVisible $outcome")
        return ok
    }

    /** 권한 없이 RELATIVE_PATH·DISPLAY_NAME 으로 조회 — 자기 파일만 보여야 한다. */
    private fun find(
        collection: Uri,
        dir: String,
        name: String,
    ): Long? =
        ctx.contentResolver
            .query(
                collection,
                arrayOf(MediaColumns._ID),
                "${MediaColumns.RELATIVE_PATH}=? AND ${MediaColumns.DISPLAY_NAME}=?",
                arrayOf(dir, name),
                null,
            )?.use { if (it.moveToFirst()) it.getLong(0) else null }

    @Suppress("DEPRECATION") // DATA 는 실제 저장 경로 확인용(측정만)
    private fun describe(uri: Uri): List<String>? =
        ctx.contentResolver
            .query(
                uri,
                arrayOf(MediaColumns.DISPLAY_NAME, MediaColumns.RELATIVE_PATH, MediaColumns.MIME_TYPE, MediaColumns.DATA),
                null,
                null,
                null,
            )?.use { c -> if (c.moveToFirst()) (0 until c.columnCount).map { c.getString(it).orEmpty() } else null }

    private fun ffmpegExit(args: List<String>): Int? {
        val builder = ProcessBuilder(listOf(File(libDir, "libffmpeg.so").path, "-hide_banner", "-loglevel", "error") + args)
        builder.environment()["LD_LIBRARY_PATH"] = "$pkgDir/python/usr/lib:$pkgDir/ffmpeg/usr/lib"
        val process = builder.redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        val done = process.waitFor(PROC_TIMEOUT_S, TimeUnit.SECONDS)
        if (out.isNotBlank()) Log.i(TAG, "spike-line step=S7-ffmpeg text=${out.take(ERR_CHARS).replace('\n', ' ')}")
        return if (done) process.exitValue() else null
    }

    @Test
    fun s09_replaceYtDlp() {
        initTools()
        val orig = File(ytdlpFile.parentFile, "yt-dlp.orig")
        ytdlpFile.copyTo(orig, overwrite = true)
        try {
            val before = version("S9-before")
            val candidate = File(ytdlpFile.parentFile, "yt-dlp.new")
            val fetched = fetch(OFFICIAL_YTDLP, candidate)
            val bytes = candidate.length()
            val good = install("S9-good", candidate)
            // 받다 끊긴 파일 흉내: 공식 파일 앞 64KB 만
            candidate.writeBytes(ytdlpFile.readBytes().copyOf(BROKEN_BYTES))
            val broken = install("S9-broken", candidate)
            val ok = fetched && good.first && !broken.first && broken.second == good.second
            report(
                "S9",
                ok,
                0,
                "before=${before.second} fetched_bytes=$bytes good_ok=${good.first} good_ver=${good.second} " +
                    "broken_ok=${broken.first} after_restore_ver=${broken.second}",
            )
            assertTrue(before.second != null)
        } finally {
            // 다른 spike(S1~S4)가 동봉 yt-dlp 로 돌도록 원래 파일을 되돌린다
            Files.move(orig.toPath(), ytdlpFile.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        }
    }

    /** Tools.installYtDlp 시험: 백업 → 원자 교체 → `--version` 20초 검증 → 실패면 복원 후 다시 검증. */
    private fun install(
        step: String,
        candidate: File,
    ): Pair<Boolean, String?> {
        val backup = File(ytdlpFile.parentFile, "yt-dlp.bak")
        ytdlpFile.copyTo(backup, overwrite = true)
        Files.move(candidate.toPath(), ytdlpFile.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        val verify = version("$step-verify")
        if (verify.first) {
            backup.delete()
            return verify
        }
        Files.move(backup.toPath(), ytdlpFile.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        return false to version("$step-restored").second
    }

    private fun version(step: String): Pair<Boolean, String?> {
        val job = finish(start(step, listOf("--ignore-config", "--version")), VERSION_TIMEOUT_S)
        val ver = job.first(VERSION)
        return (job.exit == 0 && ver != null) to ver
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
        report("S9-fetch", error == null, SystemClock.elapsedRealtime() - start, "bytes=${file.length()} err=\"$error\"")
        return error == null
    }

    @Test
    fun s10_resume() {
        initTools()
        val work = File(ctx.noBackupFilesDir, "work/S10").apply { deleteRecursively() }
        // 청크 요청: -r 은 받는 쪽 제한이라 소켓 버퍼에 파일 전체가 먼저 들어오면 끊어도 완주한다(1차 실행에서 확인)
        val args = base + listOf("-f", "b", "--http-chunk-size", "100K", "-o", "$work/%(id)s.%(ext)s")
        val hit = CountDownLatch(1)
        try {
            val first = start("S10-first", args + listOf("-r", "50K", "--", VIDEO_URL)) { if (pct(it) >= CUT_AT_PCT) hit.countDown() }
            val triggered = hit.await(TRIGGER_TIMEOUT_S, TimeUnit.SECONDS)
            val cutPct = first.lines.lastOrNull { pct(it) >= 0 }?.let(::pct)
            network(false)
            val cut = waitUntil(NET_CHANGE_MS) { !reachable() }
            finish(first, CUT_WAIT_S)
            val parts = work.listFiles().orEmpty().joinToString(",") { "${it.name}:${it.length()}" }
            network(true)
            val back = waitUntil(NET_BACK_MS) { reachable() }
            Thread.sleep(NET_SETTLE_MS) // 기본 경로 전환 직후 플레이어 API 응답이 비는 경우(1차 실행) 회피
            val second = finish(start("S10-second", args + listOf("--", VIDEO_URL)), DL_TIMEOUT_S)
            val firstPct = second.first(PROGRESS)?.let(::pct)
            val resumed = second.first(RESUME)
            report(
                "S10",
                triggered && cut && second.exit == 0 && resumed != null && (firstPct ?: 0.0) > 0.0,
                0,
                "triggered=$triggered cut_pct=$cutPct cut_confirmed=$cut first_exit=${first.exit} first_err=\"${first.error}\" " +
                    "parts=\"$parts\" net_back=$back second_exit=${second.exit} second_first_pct=$firstPct resume=\"$resumed\" " +
                    "files=\"${work.listFiles().orEmpty().joinToString(",") { "${it.name}:${it.length()}" }}\"",
            )
            assertTrue(first.lines.isNotEmpty())
        } finally {
            network(true)
            work.deleteRecursively()
        }
    }

    private fun pct(line: String) =
        PROGRESS
            .find(line)
            ?.groupValues
            ?.get(1)
            ?.toDoubleOrNull() ?: -1.0

    /** 측정 하네스 전용: UiAutomation 셸(앱 권한 밖)로 에뮬레이터 Wi-Fi·데이터를 끄고 켠다. */
    private fun network(on: Boolean) {
        val verb = if (on) "enable" else "disable"
        listOf("svc wifi $verb", "svc data $verb").forEach { cmd ->
            val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
            val out = ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
            report("S10-net", true, 0, "cmd=\"$cmd\" out=\"${out.trim()}\"")
        }
    }

    private fun reachable(): Boolean =
        try {
            Socket().use { it.connect(InetSocketAddress("www.youtube.com", HTTPS_PORT), REACH_TIMEOUT_MS) }
            true
        } catch (e: IOException) {
            // 측정 경계: 연결 실패 = 네트워크 없음으로 기록
            Log.i(TAG, "spike-line step=S10-reach text=${e.javaClass.simpleName}")
            false
        }

    private fun start(
        id: String,
        args: List<String>,
        onLine: (String) -> Unit = {},
    ): Job {
        val job = Job(id)
        val request = YoutubeDLRequest(emptyList<String>()).addCommands(args)
        job.thread =
            thread {
                try {
                    job.exit =
                        YoutubeDL
                            .getInstance()
                            .execute(request, id, true) { _, _, line ->
                                job.lines += line
                                onLine(line)
                            }.exitCode
                } catch (e: Exception) {
                    // 측정 경계: 취소(CanceledException)·실패도 기록 대상
                    job.error = "${e.javaClass.simpleName}:${e.message?.take(ERR_CHARS)}"
                }
            }
        return job
    }

    /** 시간 안에 안 끝나면 destroyProcessById 로 끊고 그 사실을 error 에 남긴다. */
    private fun finish(
        job: Job,
        timeoutS: Long,
    ): Job {
        job.thread.join(TimeUnit.SECONDS.toMillis(timeoutS))
        if (job.thread.isAlive) {
            YoutubeDL.getInstance().destroyProcessById(job.id)
            job.thread.join(JOIN_MS)
            job.error = "timeout ${job.error}"
        }
        return record(job.id, job)
    }

    private fun record(
        step: String,
        job: Job,
    ): Job {
        synchronized(job.lines) { job.lines.forEach { Log.i(TAG, "spike-line step=$step text=$it") } }
        report(step, job.exit == 0, 0, "exit=${job.exit} lines=${job.lines.size} err=\"${job.error}\"")
        return job
    }

    private fun waitUntil(
        timeoutMs: Long,
        cond: () -> Boolean,
    ): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (cond()) return true
            Thread.sleep(POLL_MS)
        }
        return cond()
    }

    private fun names(list: List<Pair<Int, String>>) = list.joinToString(",") { "${it.first}:${it.second}" }

    private fun initTools() {
        YoutubeDL.getInstance().init(ctx)
        FFmpeg.getInstance().init(ctx)
    }

    private fun report(
        step: String,
        ok: Boolean,
        ms: Long,
        detail: String,
    ) = Log.i(TAG, "spike step=$step device=$device ok=$ok ms=$ms $detail")

    private companion object {
        const val TAG = "ytd-spike"
        const val VIDEO_URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"
        const val OFFICIAL_YTDLP = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp"
        const val SIGTERM = 15
        const val TRIGGER_TIMEOUT_S = 120L
        const val TARGET_WAIT_MS = 5_000L
        const val KILL_GRACE_MS = 4_000L // 3초 + 여유 1초
        const val REAP_GRACE_MS = 3_000L
        const val POLL_MS = 500L
        const val JOIN_MS = 10_000L
        const val PROC_TIMEOUT_S = 20L
        const val VERSION_TIMEOUT_S = 20L
        const val DL_TIMEOUT_S = 180L
        const val CUT_WAIT_S = 90L
        const val CUT_AT_PCT = 20.0
        const val NET_BACK_MS = 60_000L
        const val NET_CHANGE_MS = 15_000L
        const val NET_SETTLE_MS = 5_000L
        const val HTTP_TIMEOUT_MS = 15_000
        const val REACH_TIMEOUT_MS = 3_000
        const val HTTPS_PORT = 443
        const val DUMMY_BYTES = 4_096
        const val BROKEN_BYTES = 65_536
        const val ERR_CHARS = 300
        val WS = Regex("\\s+")
        val CHILD = Regex("python|ffmpeg|ffprobe|qjs")
        val PROGRESS = Regex("^\\[download\\]\\s+(\\d+(?:\\.\\d+)?)%")
        val MERGER = Regex("^\\[Merger\\]")
        val EXTRACT = Regex("^\\[ExtractAudio\\] Destination")
        val RESUME = Regex("Resuming download at byte")
        val VERSION = Regex("^\\d{4}\\.\\d{2}\\.\\d{2}")
    }
}
