package io.github.gloriouslegacy.ytdownloader.platform

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Paths
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import java.io.File
import java.time.Instant

/** 시스템 시계(D2 Clock). */
internal object SystemClock : Clock {
    override fun now(): Instant = Instant.now()
}

/**
 * :platform 공개 진입점(D2): 포트 8종 조립과 앱 전용 폴더·도구 경로 계산. Context 는 여기서만 쓴다.
 * 작업 폴더는 `noBackupFilesDir/work`, 도구는 nativeLibraryDir 의 `libffmpeg.so`·`libqjs.so`(D14).
 */
object PlatformPorts {
    /** [minLogLevel] 아래 로그는 버린다(F14, app 이 BuildConfig.DEBUG 로 정함). */
    fun create(
        context: Context,
        minLogLevel: LogLevel = LogLevel.Debug,
    ): Ports {
        val app = context.applicationContext
        val paths = paths(app)
        val logger = LevelFilterLogger(minLogLevel, LogcatLogger())
        val pkg = app.packageManager.getPackageInfo(app.packageName, 0)
        return Ports(
            runner = LibraryYtDlpRunner(ProcessReaper(logger), logger),
            tools =
                LibraryTools(
                    app.noBackupFilesDir.path,
                    app.applicationInfo.nativeLibraryDir,
                    PackageInfoCompat.getLongVersionCode(pkg),
                    BuildConfig.YTDLP_VERSION,
                    {
                        YoutubeDL.getInstance().init(app)
                        FFmpeg.getInstance().init(app)
                    },
                    logger,
                ),
            http = JavaHttp("ytDownloaderAndroid/${pkg.versionName}", paths.filesDir, logger),
            store = FileTextStore(paths.filesDir, logger),
            workDir = FileWorkDir(paths.workDir, logger),
            media = MediaStoreSaver(app.contentResolver, paths.workDir, logger),
            clock = SystemClock,
            logger = logger,
        )
    }

    /** Engine 에 넘길 앱 전용 폴더·도구 경로. */
    fun paths(context: Context): Paths {
        val app = context.applicationContext
        val bin = app.applicationInfo.nativeLibraryDir
        return Paths(
            filesDir = app.filesDir.path,
            workDir = File(app.noBackupFilesDir, "work").path,
            tools = ToolPaths(ffmpeg = File(bin, "libffmpeg.so").path, quickJs = File(bin, "libqjs.so").path),
        )
    }
}
