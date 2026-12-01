package io.github.gloriouslegacy.ytdownloader.platform

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.rules.ToolSources
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * LibraryTools 스모크(F1·F2, spike S1·S9, D6 T1.4): 준비·버전 4개 → 공식 yt-dlp 교체 → 깨진 파일 복원 → APK 업데이트 판정.
 * 계측 테스트 APK 의 raw yt-dlp 는 라이브러리 기본판(LIB_RAW)이다 — 앱 APK 의 공식판 동봉은 assembleDebug 산출물에서 따로 확인.
 * 결과는 Logcat 태그 `ytd` 의 `tools …` 줄과 `ytd-smoke` 의 `smoke step=` 줄.
 */
@RunWith(AndroidJUnit4::class)
class ToolsSmokeTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val staged = File(ctx.cacheDir, "yt-dlp.staged")

    private fun tools(
        versionCode: Long,
        apkVersion: String,
    ) = LibraryTools(
        ctx.noBackupFilesDir.path,
        ctx.applicationInfo.nativeLibraryDir,
        versionCode,
        apkVersion,
        {
            YoutubeDL.getInstance().init(ctx)
            FFmpeg.getInstance().init(ctx)
        },
        LogcatLogger(),
    )

    @Test
    fun prepareInstallRestoreAndAppUpdate(): Unit =
        runBlocking {
            val v1 = tools(1, LIB_RAW)
            try {
                assertEquals(IoResult.Ok(Unit), v1.reset())
                val prepared = ok("prepare", v1.prepare())
                assertTrue("4 versions $prepared", ToolId.entries.all { !prepared.versions[it].isNullOrBlank() })
                assertEquals(LIB_RAW, prepared.versions[ToolId.YtDlp])

                // 공식판 받기 + 같은 릴리스 SUMS 로 sha256() 확인 → 교체
                val bytes = fetch(ToolSources.ytDlpDownload(OFFICIAL))
                val sums = String(fetch(ToolSources.ytDlpSums(OFFICIAL)), Charsets.UTF_8)
                staged.writeBytes(bytes)
                assertEquals(ToolSources.sha256For(sums, "yt-dlp"), ok("sha256", v1.sha256(staged.path)))
                assertEquals(OFFICIAL, ok("install", v1.installYtDlp(staged.path)))
                assertEquals(OFFICIAL, ok("versions-after-install", v1.versions()).versions[ToolId.YtDlp])

                // 받다 끊긴 파일 흉내(앞 64KB) → 검증 실패·기존 판 복원
                staged.writeBytes(bytes.copyOf(BROKEN_BYTES))
                val broken = v1.installYtDlp(staged.path)
                step("install-broken", broken)
                assertEquals(IoError.VersionCheck, (broken as IoResult.Err).error)
                assertEquals(OFFICIAL, ok("versions-after-restore", v1.versions()).versions[ToolId.YtDlp])

                // T1.4 ① APK 업데이트, F2 판이 더 새것 → 유지
                assertEquals(OFFICIAL, ok("update-keep", tools(2, LIB_RAW).prepare()).versions[ToolId.YtDlp])
                // T1.4 ② APK 판이 더 새것 → 지우고 raw 에서 다시 복사(같은 프로세스 재 init 포함)
                assertEquals(LIB_RAW, ok("update-replace", tools(3, NEWER_APK).prepare()).versions[ToolId.YtDlp])
                // 같은 versionCode 재준비 → 판정 없음, 그대로
                assertEquals(LIB_RAW, ok("same-version", tools(3, NEWER_APK).prepare()).versions[ToolId.YtDlp])
            } finally {
                staged.delete()
                step("reset-end", v1.reset())
            }
        }

    private fun <T> ok(
        name: String,
        result: IoResult<T>,
    ): T {
        step(name, result)
        assertTrue("$name $result", result is IoResult.Ok)
        return (result as IoResult.Ok).value.also { assertNotNull(it) }
    }

    private fun step(
        name: String,
        result: IoResult<*>,
    ) {
        val text = if (result is IoResult.Ok && result.value is ToolVersions) (result.value as ToolVersions).versions else result
        Log.i(TAG, "smoke step=tools-$name result=$text")
    }

    private fun fetch(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = HTTP_TIMEOUT_MS
        conn.readTimeout = HTTP_TIMEOUT_MS
        return try {
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val TAG = "ytd-smoke"
        const val LIB_RAW = "2025.11.12" // youtubedl-android 0.18.1 의 R.raw.ytdlp(spike S1)
        const val OFFICIAL = "2026.11.23" // gradle/ytdlp.version 과 같은 판
        const val NEWER_APK = "2099.01.01"
        const val BROKEN_BYTES = 65_536
        const val HTTP_TIMEOUT_MS = 15_000
    }
}
