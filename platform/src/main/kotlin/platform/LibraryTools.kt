package io.github.gloriouslegacy.ytdownloader.platform

import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.Tools
import io.github.gloriouslegacy.ytdownloader.rules.ToolSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tools(F1·F2·D2): youtubedl-android 0.18.1 도구 준비·버전 확인 4개·yt-dlp 교체.
 * 라이브러리 내부 경로·상태(`<noBackup>/youtubedl-android/{packages,yt-dlp/yt-dlp}`, nativeLibraryDir 의 `lib*.so`,
 * init 정적 플래그)에 기대는 곳은 이 파일뿐이다. 라이브러리 내장 업데이터(updateYoutubeDL)는 쓰지 않는다.
 *
 * @param initLibrary `YoutubeDL.init(context)`·`FFmpeg.init(context)` 를 부르는 람다 — Context 는 PlatformPorts 에서만 쓴다.
 * @param versionCode 지금 APK 의 versionCode(T1.4 앱 업데이트 판정).
 * @param apkYtDlpVersion APK 에 든 yt-dlp 버전(`gradle/ytdlp.version` 첫 줄).
 */
internal class LibraryTools(
    noBackupDir: String,
    nativeLibDir: String,
    private val versionCode: Long,
    private val apkYtDlpVersion: String,
    private val initLibrary: () -> Unit,
    private val logger: Logger,
) : Tools {
    private val root: Path = Paths.get(noBackupDir, "youtubedl-android")
    private val ytDlp: Path = root.resolve("yt-dlp/yt-dlp")
    private val backup: Path = root.resolve("yt-dlp/yt-dlp.bak")
    private val stateFile: Path = root.resolve(STATE_NAME)
    private val bin: Path = Paths.get(nativeLibDir)
    private val libPath = "${root.resolve("packages/python/usr/lib")}:${root.resolve("packages/ffmpeg/usr/lib")}"
    private val seq = AtomicInteger()

    /** T1.4 판정 → init(IO) → 버전 4개. 성공하면 준비한 versionCode·yt-dlp 버전·출처를 기록한다. */
    override suspend fun prepare(): IoResult<ToolVersions> =
        timed("prepare") { op ->
            val source = sourceAfterAppUpdate(op, readProperties(stateFile))
            try {
                initLibrary()
            } catch (e: YoutubeDLException) {
                return@timed initErr(e)
            }
            collectVersions(op).also { if (it is IoResult.Ok) saveState(it.value.versions.getValue(ToolId.YtDlp), source) }
        }

    override suspend fun versions(): IoResult<ToolVersions> = timed("versions") { op -> collectVersions(op) }

    /** 백업 → staged 를 원자 이동 → `--version` 20초 검증 → 실패면 백업 복원(staged 는 어느 쪽이든 소비된다). */
    override suspend fun installYtDlp(staged: String): IoResult<String> =
        timed("install") { op ->
            Files.copy(ytDlp, backup, REPLACE_EXISTING)
            try {
                Files.move(Paths.get(staged), ytDlp, REPLACE_EXISTING, ATOMIC_MOVE)
                when (val verified = ytDlpVersion(op)) {
                    is IoResult.Ok -> verified.also { saveState(it.value, SOURCE_UPDATE) }
                    is IoResult.Err -> {
                        // 복원 실패(IOException)는 Err(Io) 로 나간다 — yt-dlp 가 깨진 채면 다음 시작의 prepare 실패 → reset 이 APK 판으로 되돌린다
                        Files.move(backup, ytDlp, REPLACE_EXISTING, ATOMIC_MOVE)
                        IoResult.Err(IoError.VersionCheck, verified.detail)
                    }
                }
            } finally {
                Files.deleteIfExists(backup)
            }
        }

    override suspend fun sha256(path: String): IoResult<String> =
        runIo(logger, mapOf("op" to "tools", "action" to "sha256")) {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(BUF_BYTES)
            Files.newInputStream(Paths.get(path)).use { input ->
                generateSequence { input.read(buf) }.takeWhile { it >= 0 }.forEach { digest.update(buf, 0, it) }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }

    /** 라이브러리 폴더 전체(풀린 Python·ffmpeg·yt-dlp·준비 기록) 삭제. 같은 프로세스의 다음 prepare 가 다시 풀게 init 플래그도 내린다. */
    override suspend fun reset(): IoResult<Unit> =
        runIo(logger, mapOf("op" to "tools", "action" to "reset")) {
            if (Files.exists(root, NOFOLLOW_LINKS)) {
                Files.walk(root).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
            }
            clearInitFlags()
        }

    /**
     * T1.4: 준비 기록의 versionCode 가 지금과 다르면(APK 업데이트·기록 없음) F2 로 받은 판이 APK 판보다 새것일 때만 남기고,
     * 아니면 지워 init 이 APK 의 raw 를 다시 복사하게 한다(라이브러리는 파일이 없을 때만 복사 [실측 javap init_ytdlp]).
     * 반환값은 init 뒤 yt-dlp 의 출처.
     */
    private fun sourceAfterAppUpdate(
        op: String,
        state: Properties,
    ): String {
        if (Files.notExists(ytDlp)) return SOURCE_APK
        val source = state.getProperty(KEY_SOURCE, SOURCE_APK)
        if (state.getProperty(KEY_VERSION_CODE) == versionCode.toString()) return source
        val installed = state.getProperty(KEY_YTDLP).orEmpty()
        val keep = ToolSources.keepUpdatedYtDlp(source == SOURCE_UPDATE, installed, apkYtDlpVersion)
        logger.log(
            LogLevel.Info,
            "tools.app-update",
            mapOf("op" to op, "keep" to keep, "source" to source, "installed" to installed, "apk" to apkYtDlpVersion),
        )
        if (keep) return SOURCE_UPDATE
        Files.delete(ytDlp)
        clearInitFlags()
        return SOURCE_APK
    }

    private fun collectVersions(op: String): IoResult<ToolVersions> {
        val found = mutableMapOf<ToolId, String>()
        for (tool in ToolId.entries) {
            val version =
                when (tool) {
                    ToolId.YtDlp -> ytDlpVersion(op)
                    ToolId.Ffmpeg -> binVersion(bin.resolve("libffmpeg.so"), "-version", FFMPEG_VERSION, libPath)
                    ToolId.Ffprobe -> binVersion(bin.resolve("libffprobe.so"), "-version", FFPROBE_VERSION, libPath)
                    // QuickJS 2025-04-26 은 --version 이 없고 --help 첫 줄에 버전을 낸다(종료 코드는 보지 않음)
                    ToolId.QuickJs -> binVersion(bin.resolve("libqjs.so"), "--help", QJS_VERSION, libPath)
                }
            when (version) {
                is IoResult.Ok -> found[tool] = version.value
                is IoResult.Err -> return version.copy(detail = "$tool ${version.detail}")
            }
        }
        return IoResult.Ok(ToolVersions(found))
    }

    /** 다운로드와 같은 라이브러리 execute 로 `--version`. 20초 안에 안 끝나면 그 프로세스를 끊고 Timeout. */
    private fun ytDlpVersion(op: String): IoResult<String> {
        val id = "$op-ytdlp"
        val request = YoutubeDLRequest(emptyList<String>()).addCommands(listOf("--ignore-config", "--version"))
        val future =
            CompletableFuture.supplyAsync({ YoutubeDL.getInstance().execute(request, id, true).out }, { Thread(it, id).start() })
        val out =
            try {
                future.get(VERSION_TIMEOUT_MS, MILLISECONDS)
            } catch (e: TimeoutException) {
                YoutubeDL.getInstance().destroyProcessById(id)
                return IoResult.Err(IoError.Timeout, "yt-dlp --version over ${VERSION_TIMEOUT_MS}ms ${e.javaClass.simpleName}")
            } catch (e: ExecutionException) {
                // 종료 코드≠0(YoutubeDLException)·init 전(IllegalStateException)만 번역, 그 밖은 버그로 올린다
                val cause = e.cause
                if (cause !is YoutubeDLException && cause !is IllegalStateException) throw e
                val detail = "${cause.javaClass.simpleName}: ${cause.message.orEmpty().take(DETAIL_CHARS)}"
                return IoResult.Err(IoError.VersionCheck, "yt-dlp $detail")
            }
        val version = out.lines().map { it.trim() }.lastOrNull { ToolSources.isYtDlpTag(it) }
        return version?.let { IoResult.Ok(it) } ?: IoResult.Err(IoError.VersionCheck, "yt-dlp out=${out.take(DETAIL_CHARS)}")
    }

    /** 준비 기록(임시 파일 → ATOMIC_MOVE). 실패는 WARN 만 — 기록이 없으면 다음 APK 판정이 APK 판으로 되돌려 복구된다. */
    private fun saveState(
        ytDlpVersion: String,
        source: String,
    ) {
        val props = Properties()
        props.setProperty(KEY_SCHEMA, STATE_SCHEMA)
        props.setProperty(KEY_VERSION_CODE, versionCode.toString())
        props.setProperty(KEY_YTDLP, ytDlpVersion)
        props.setProperty(KEY_SOURCE, source)
        val tmp = stateFile.resolveSibling("$STATE_NAME.tmp")
        try {
            Files.newOutputStream(tmp).use { props.store(it, null) }
            Files.move(tmp, stateFile, REPLACE_EXISTING, ATOMIC_MOVE)
        } catch (e: IOException) {
            logger.log(LogLevel.Warn, "tools.state", mapOf("ok" to false, "error" to e.toString()))
        }
    }

    /** IO 디스패처에서 돌리고 IOException 을 IoResult 로 번역, 결과를 한 줄 `tools op= action= ok= ms=` 로 남긴다. */
    private suspend fun <T> timed(
        action: String,
        block: (String) -> IoResult<T>,
    ): IoResult<T> =
        withContext(Dispatchers.IO) {
            val op = "tools-$action-${seq.incrementAndGet()}"
            val start = System.nanoTime()
            val result =
                try {
                    block(op)
                } catch (e: IOException) {
                    ioErr(e)
                }
            val fields = mapOf("op" to op, "action" to action, "ms" to (System.nanoTime() - start) / NANOS_PER_MS)
            when (result) {
                is IoResult.Ok -> logger.log(if (action == "versions") LogLevel.Debug else LogLevel.Info, "tools", fields + ("ok" to true))
                is IoResult.Err ->
                    logger.log(LogLevel.Warn, "tools", fields + mapOf("ok" to false, "error" to result.error, "detail" to result.detail))
            }
            result
        }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val BUF_BYTES = 64 * 1024
        const val STATE_NAME = "ytd-tools.properties"
        const val STATE_SCHEMA = "1"
        const val KEY_SCHEMA = "schema"
        const val KEY_VERSION_CODE = "versionCode"
        const val KEY_YTDLP = "ytdlpVersion"
        const val KEY_SOURCE = "ytdlpSource"
        const val SOURCE_APK = "apk"
        const val SOURCE_UPDATE = "update"
        val FFMPEG_VERSION = Regex("""^ffmpeg version (\S+)""", RegexOption.MULTILINE)
        val FFPROBE_VERSION = Regex("""^ffprobe version (\S+)""", RegexOption.MULTILINE)
        val QJS_VERSION = Regex("""QuickJS(?:-ng)? version (\S+)""")
    }
}

private const val VERSION_TIMEOUT_MS = 20_000L
private const val DETAIL_CHARS = 300
private const val NO_SPACE = "No space left"

/** nativeLibraryDir 의 실행 파일을 라이브러리와 같은 LD_LIBRARY_PATH 로 20초 안에 실행해 버전 줄을 찾는다. */
private fun binVersion(
    exe: Path,
    arg: String,
    pattern: Regex,
    libPath: String,
): IoResult<String> {
    if (Files.notExists(exe)) return IoResult.Err(IoError.NotFound, "${exe.fileName} missing")
    val process =
        try {
            ProcessBuilder(exe.toString(), arg).redirectErrorStream(true).apply { environment()["LD_LIBRARY_PATH"] = libPath }.start()
        } catch (e: IOException) {
            return IoResult.Err(IoError.VersionCheck, "${exe.fileName} $e")
        }
    return try {
        // 버전 출력은 수 KB 라 파이프 버퍼(64KiB)를 채우지 않는다 — 끝난 뒤 한 번에 읽는다
        val out = if (process.waitFor(VERSION_TIMEOUT_MS, MILLISECONDS)) process.inputStream.bufferedReader().readText() else null
        val version = out?.let { pattern.find(it)?.groupValues?.get(1) }
        when {
            out == null -> IoResult.Err(IoError.Timeout, "${exe.fileName} over ${VERSION_TIMEOUT_MS}ms")
            version == null ->
                IoResult.Err(IoError.VersionCheck, "${exe.fileName} exit=${process.exitValue()} out=${out.take(DETAIL_CHARS)}")
            else -> IoResult.Ok(version)
        }
    } finally {
        process.destroyForcibly()
    }
}

// shortcut: 라이브러리 private 필드 반사, youtubedl-android 버전을 올리거나 R8 축소(minify)를 켜면 다시 볼 것

/** 라이브러리 init 은 프로세스당 1회(`initialized` 정적 플래그 [실측 javap]) — 지운 파일을 다시 풀게 내린다. */
private fun clearInitFlags() {
    try {
        listOf(YoutubeDL::class.java, FFmpeg::class.java).forEach {
            it.getDeclaredField("initialized").apply { isAccessible = true }.setBoolean(null, false)
        }
    } catch (e: ReflectiveOperationException) {
        throw IOException("library init flag reset failed", e)
    }
}

private fun readProperties(file: Path): Properties =
    Properties().apply { if (Files.exists(file)) Files.newInputStream(file).use { load(it) } }

private fun initErr(e: YoutubeDLException): IoResult.Err {
    val text = generateSequence<Throwable>(e) { it.cause }.joinToString(" | ") { "${it.javaClass.simpleName}: ${it.message}" }
    return IoResult.Err(if (text.contains(NO_SPACE, ignoreCase = true)) IoError.NoSpace else IoError.Unpack, text)
}

private fun ioErr(e: IOException): IoResult.Err {
    val error =
        when {
            e is NoSuchFileException -> IoError.NotFound
            e.message.orEmpty().contains(NO_SPACE, ignoreCase = true) -> IoError.NoSpace
            else -> IoError.Io
        }
    return IoResult.Err(error, e.toString())
}
