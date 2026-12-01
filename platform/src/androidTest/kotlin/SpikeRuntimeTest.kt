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
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * spike S1~S4 (docs/design/spike-runtime.md). 결과는 Logcat 태그 `ytd-spike` 의 key=value 줄,
 * assert 는 "실행됨(출력이 있음)" 수준만 — 통과/실패 판정은 문서 결과 절에서 한다.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class SpikeRuntimeTest {
    private class Run(
        val exit: Int?,
        val ms: Long,
        val lines: List<Pair<Long, String>>,
        val error: String?,
    ) {
        fun first(pattern: String) = lines.firstOrNull { it.second.contains(pattern) }?.second

        fun count(regex: Regex) = lines.count { regex.containsMatchIn(it.second) }
    }

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val libDir = File(ctx.applicationInfo.nativeLibraryDir)
    private val pkgDir = File(ctx.noBackupFilesDir, "youtubedl-android/packages")
    private val libPath = "$pkgDir/python/usr/lib:$pkgDir/ffmpeg/usr/lib"
    private val qjs = File(libDir, "libqjs.so").path
    private val ffmpeg = File(libDir, "libffmpeg.so").path
    private val device = if (Build.SUPPORTED_ABIS[0].startsWith("x86")) "emu${Build.VERSION.SDK_INT}" else "arm64"
    private val base = listOf("--ignore-config", "-v", "--no-playlist", "--socket-timeout", "15")

    @Test
    fun s1_tools() {
        val ytMs = timed { YoutubeDL.getInstance().init(ctx) }
        val ffMs = timed { FFmpeg.getInstance().init(ctx) }
        report(
            "S1-init",
            true,
            ytMs + ffMs,
            "ytdl_init_ms=$ytMs ffmpeg_init_ms=$ffMs pkg_kb=${sizeKb(pkgDir)} lib_kb=${sizeKb(libDir)} " +
                "libs=${libDir.list()?.sorted()?.joinToString(",")}",
        )
        val ver = ytdlp("S1-version", listOf("--version"))
        val header = ytdlp("S1-header", listOf("--ignore-config", "-v"))
        val ff = proc("S1-ffmpeg", listOf(ffmpeg, "-version"))
        val probe = proc("S1-ffprobe", listOf(File(libDir, "libffprobe.so").path, "-version"))
        report(
            "S1",
            ver.exit == 0 && ff.exit == 0 && probe.exit == 0,
            ver.ms + ff.ms + probe.ms,
            "ytdlp=\"${ver.lines.lastOrNull()?.second}\" python=\"${header.first("[debug] Python")}\" " +
                "optional=\"${header.first("Optional libraries")}\" js=\"${header.first("JS runtimes")}\" " +
                "exe=\"${header.first("exe versions")}\" ffmpeg=\"${ff.lines.firstOrNull()?.second}\" " +
                "ffprobe=\"${probe.lines.firstOrNull()?.second}\"",
        )
        listOf(ver, header, ff, probe).forEach { assertTrue(it.lines.isNotEmpty()) }
    }

    @Test
    fun s2_quickjs() {
        initTools()
        val help = proc("S2-help", listOf(qjs, "--help"))
        val eval = proc("S2-eval", listOf(qjs, "-e", "console.log('qjs', 6 * 7)"))
        val banner =
            help.lines
                .firstOrNull()
                ?.second
                .orEmpty()
        val kind =
            when {
                banner.contains("QuickJS-ng", ignoreCase = true) -> "quickjs-ng"
                banner.contains("QuickJS") -> "quickjs"
                else -> "unknown"
            }
        val evalOut = eval.lines.firstOrNull()?.second
        report("S2", eval.exit == 0, help.ms + eval.ms, "kind=$kind banner=\"$banner\" eval=\"$evalOut\"")
        assertTrue(help.lines.isNotEmpty() || eval.lines.isNotEmpty())
    }

    @Test
    fun s3_ejs() {
        initTools()
        val sim = ytdlp("S3-simulate", base + listOf("--simulate", "-F"), VIDEO_URL)
        val dl = download("S3-download", emptyList())
        summarize("S3", sim, dl)
        // 기본 클라이언트가 JS 없이 포맷을 얻으면 챌린지가 안 돈다 → JS 가 필요한 클라이언트로 강제해 처리 시간을 잰다
        listOf("web_safari", "tv").forEach { client ->
            val args = listOf("--extractor-args", "youtube:player_client=$client", "--simulate", "-F")
            val run = ytdlp("S3-jsc-$client", base + args, VIDEO_URL)
            report(
                "S3-jsc-$client-summary",
                run.exit == 0 && run.count(CHALLENGE_WARN) == 0,
                run.ms,
                "js_ms=${jsMs(run)} js_lines=${run.count(JS_LINE)} formats=${run.count(FORMAT_ROW)} " +
                    "challenge_warn=${run.count(CHALLENGE_WARN)}",
            )
        }
        // D14 비교: 공식 zipimport yt-dlp 를 같은 Python·환경·자동 인자로 직접 실행
        val official = fetchOfficialYtDlp() ?: return
        val run = { step: String, args: List<String>, url: String? -> pyYtDlp(official, step, args, url) }
        summarize(
            "S3-official",
            run("S3-official-simulate", base + listOf("--simulate", "-F"), VIDEO_URL),
            download("S3-official-download", emptyList(), run),
        )
    }

    private fun fetchOfficialYtDlp(): File? {
        val file = File(ctx.cacheDir, "yt-dlp-official")
        val start = SystemClock.elapsedRealtime()
        val error =
            try {
                val conn = URL(OFFICIAL_YTDLP).openConnection() as HttpURLConnection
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
        val ms = SystemClock.elapsedRealtime() - start
        report("S3-official-fetch", error == null, ms, "bytes=${file.length()} err=\"$error\"")
        return file.takeIf { error == null }
    }

    /** 라이브러리 executeImpl 과 같은 환경변수·자동 인자(--no-cache-dir·--js-runtimes·--ffmpeg-location)로 실행. */
    private fun pyYtDlp(
        script: File,
        step: String,
        args: List<String>,
        url: String?,
    ): Run {
        val py = File(pkgDir, "python/usr").path
        val env =
            mapOf(
                "LD_LIBRARY_PATH" to libPath,
                "SSL_CERT_FILE" to "$py/etc/tls/cert.pem",
                "PYTHONHOME" to py,
                "HOME" to py,
                "PATH" to "${System.getenv("PATH")}:$libDir",
                "TMPDIR" to ctx.cacheDir.path,
            )
        val auto = listOf("--no-cache-dir", "--js-runtimes", "quickjs:$qjs", "--ffmpeg-location", ffmpeg)
        val cmd = listOf(File(libDir, "libpython.so").path, script.path) + auto + args + listOfNotNull(url?.let { "--" }, url)
        return proc(step, cmd, env, DL_TIMEOUT_S)
    }

    @Test
    fun s4_duplicateArgs() {
        initTools()
        val dup = listOf("--js-runtimes", "quickjs:$qjs", "--ffmpeg-location", ffmpeg)
        val sim = ytdlp("S4-simulate", base + dup + listOf("--simulate", "-F"), VIDEO_URL)
        val dl = download("S4-download", dup)
        summarize("S4", sim, dl)
        // 기본 yt-dlp 는 JS 를 안 돌리므로, JS 를 푸는 공식 yt-dlp(S3 에서 받음)로 중복 인자의 JS 경로를 확인
        val official = File(ctx.cacheDir, "yt-dlp-official").takeIf { it.exists() } ?: return
        val run = pyYtDlp(official, "S4-official-simulate", base + dup + listOf("--simulate", "-F"), VIDEO_URL)
        report(
            "S4-official",
            run.exit == 0 && run.count(CHALLENGE_WARN) == 0,
            run.ms,
            "js_ms=${jsMs(run)} formats=${run.count(FORMAT_ROW)} warn=${run.count(WARN)} " +
                "challenge_warn=${run.count(CHALLENGE_WARN)}",
        )
    }

    private fun download(
        step: String,
        extra: List<String>,
        runner: (String, List<String>, String?) -> Run = this::ytdlp,
    ): Run {
        val dir = File(ctx.cacheDir, step).apply { deleteRecursively() }
        val run = runner(step, base + extra + listOf("-f", "wv*+wa/w", "-o", "$dir/%(id)s.%(ext)s"), VIDEO_URL)
        report("$step-files", dir.exists(), 0, "files=\"${dir.listFiles()?.joinToString(",") { "${it.name}:${it.length()}" }}\"")
        return run
    }

    private fun summarize(
        step: String,
        sim: Run,
        dl: Run,
    ) {
        report(
            step,
            sim.exit == 0 && dl.exit == 0 && sim.count(CHALLENGE_WARN) + dl.count(CHALLENGE_WARN) == 0,
            sim.ms + dl.ms,
            "sim_exit=${sim.exit} sim_ms=${sim.ms} sim_js_ms=${jsMs(sim)} formats=${sim.count(FORMAT_ROW)} " +
                "dl_exit=${dl.exit} dl_ms=${dl.ms} dl_js_ms=${jsMs(dl)} warn=${sim.count(WARN) + dl.count(WARN)} " +
                "challenge_warn=${sim.count(CHALLENGE_WARN) + dl.count(CHALLENGE_WARN)} " +
                "js=\"${sim.first("JS runtimes")}\" sim_err=\"${sim.error}\" dl_err=\"${dl.error}\"",
        )
        assertTrue(sim.lines.isNotEmpty() || sim.error != null)
    }

    /** 첫 JS 챌린지 줄부터 마지막 JS 챌린지 줄 다음 줄까지(줄 도착 시각 기준). */
    private fun jsMs(run: Run): Long? {
        val idx = run.lines.indices.filter { JS_LINE.containsMatchIn(run.lines[it].second) }
        if (idx.isEmpty()) return null
        return (run.lines.getOrNull(idx.last() + 1)?.first ?: run.ms) - run.lines[idx.first()].first
    }

    private fun initTools() {
        YoutubeDL.getInstance().init(ctx)
        FFmpeg.getInstance().init(ctx)
    }

    private fun ytdlp(
        step: String,
        args: List<String>,
        url: String? = null,
    ): Run {
        val request = YoutubeDLRequest(emptyList<String>()).addCommands(args + listOfNotNull(url?.let { "--" }, url))
        val lines = Collections.synchronizedList(mutableListOf<Pair<Long, String>>())
        val start = SystemClock.elapsedRealtime()
        val (exit, error) =
            try {
                YoutubeDL
                    .getInstance()
                    .execute(request, step, true) { _, _, line ->
                        lines += (SystemClock.elapsedRealtime() - start) to line
                    }.exitCode to null
            } catch (e: Exception) {
                // 측정 경계: 실패도 기록 대상
                null to "${e.javaClass.simpleName}:${e.message?.take(300)}"
            }
        return record(step, Run(exit, SystemClock.elapsedRealtime() - start, lines.toList(), error))
    }

    private fun proc(
        step: String,
        cmd: List<String>,
        env: Map<String, String> = mapOf("LD_LIBRARY_PATH" to libPath),
        timeoutS: Long = PROC_TIMEOUT_S,
    ): Run {
        val lines = Collections.synchronizedList(mutableListOf<Pair<Long, String>>())
        val start = SystemClock.elapsedRealtime()
        val (exit, error) =
            try {
                val builder = ProcessBuilder(cmd).redirectErrorStream(true)
                builder.environment().putAll(env)
                val process = builder.start()
                val reader =
                    thread {
                        try {
                            process.inputStream.bufferedReader().forEachLine { lines += (SystemClock.elapsedRealtime() - start) to it }
                        } catch (e: IOException) {
                            // 시간 초과로 강제 종료하면 스트림이 닫힌다 — 그 사실을 줄로 남김
                            lines += (SystemClock.elapsedRealtime() - start) to "reader-closed ${e.message}"
                        }
                    }
                if (process.waitFor(timeoutS, TimeUnit.SECONDS)) {
                    reader.join()
                    process.exitValue() to null
                } else {
                    process.destroyForcibly()
                    null to "timeout"
                }
            } catch (e: IOException) {
                // 측정 경계: 실행 불가(권한·W^X)도 기록 대상
                null to "${e.javaClass.simpleName}:${e.message}"
            }
        return record(step, Run(exit, SystemClock.elapsedRealtime() - start, lines.toList(), error))
    }

    private fun record(
        step: String,
        run: Run,
    ): Run {
        run.lines.forEach { (t, line) -> Log.i(TAG, "spike-line step=$step t_ms=$t text=$line") }
        report(step, run.exit == 0, run.ms, "exit=${run.exit} lines=${run.lines.size} err=\"${run.error}\"")
        return run
    }

    private fun report(
        step: String,
        ok: Boolean,
        ms: Long,
        detail: String,
    ) = Log.i(TAG, "spike step=$step device=$device ok=$ok ms=$ms $detail")

    private fun timed(block: () -> Unit): Long {
        val start = SystemClock.elapsedRealtime()
        block()
        return SystemClock.elapsedRealtime() - start
    }

    private fun sizeKb(dir: File) = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1024

    private companion object {
        const val TAG = "ytd-spike"
        const val VIDEO_URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"
        const val OFFICIAL_YTDLP = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp"
        const val PROC_TIMEOUT_S = 20L
        const val DL_TIMEOUT_S = 180L
        const val HTTP_TIMEOUT_MS = 15_000
        val WARN = Regex("WARNING")
        val CHALLENGE_WARN = Regex("WARNING.*(challenge|nsig|signature|JavaScript|JS runtime)", RegexOption.IGNORE_CASE)
        val JS_LINE = Regex("\\[jsc:|nsig|n challenge|Solving JS", RegexOption.IGNORE_CASE)
        val FORMAT_ROW = Regex("^\\S+\\s+(mp4|webm|m4a|3gp|mhtml)\\s")
    }
}
