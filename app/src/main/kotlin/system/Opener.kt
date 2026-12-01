package io.github.gloriouslegacy.ytdownloader.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import java.util.concurrent.atomic.AtomicInteger

/** 알림 탭 → MainActivity 탭 지정 extra(D7). 값은 [TAB_HISTORY]. */
const val EXTRA_TAB = "io.github.gloriouslegacy.ytdownloader.extra.TAB"
const val TAB_HISTORY = "history"

private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/**
 * 기록 행·완료 알림을 탭했을 때 열 대상(F8·F10). 단일 완료는 파일, uri 없는 완료는 폴더
 * (재생목록 경로는 `/` 로 끝나 그대로, 단일 파일 경로는 부모 폴더), 실패는 없음.
 */
sealed interface OpenTarget {
    data class File(
        val uri: String,
    ) : OpenTarget

    data class Folder(
        val path: String,
    ) : OpenTarget

    data object None : OpenTarget

    companion object {
        fun of(location: Location?): OpenTarget =
            if (location == null) None else location.uri?.let(::File) ?: Folder(folderOf(location.path))

        private fun folderOf(path: String): String = if (path.endsWith('/')) path else path.substringBeforeLast('/')

        fun of(entry: HistoryEntry): OpenTarget = if (entry.failure != null) None else of(entry.location)
    }
}

/** Intent 실행 결과 코드. 문구는 화면이 Texts 로 만든다. */
sealed interface OpenResult {
    data object Opened : OpenResult

    data object NoApp : OpenResult

    /** MediaStore 가 uri 의 형식을 모름 = 파일이 지워짐(isMissing 판정 뒤 탭 사이에 지워진 경우). */
    data object Missing : OpenResult

    /** 파일 앱으로 폴더를 못 열었음 → "파일 앱에서 <path> 를 열어 주세요". */
    data class FolderHint(
        val path: String,
    ) : OpenResult
}

/** 열기·공유·폴더·브라우저·앱 알림 설정 Intent(F8·F10·F12). 파일 없음 판정은 호출하는 화면이 Engine.isMissing 으로 한다. */
class Opener(
    private val logger: Logger,
) {
    private val seq = AtomicInteger()

    /** 단일 완료 파일을 보는 Intent(알림 PendingIntent 에도 쓴다). 형식을 모르면 null. */
    fun fileIntent(
        context: Context,
        uri: String,
    ): Intent? {
        val parsed = Uri.parse(uri)
        val mime = context.contentResolver.getType(parsed) ?: return null
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(parsed, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun openFile(
        context: Context,
        uri: String,
    ): OpenResult = fileIntent(context, uri)?.let { launch(context, "file", it) } ?: missing("file")

    fun share(
        context: Context,
        uri: String,
    ): OpenResult {
        val parsed = Uri.parse(uri)
        val mime = context.contentResolver.getType(parsed) ?: return missing("share")
        val send =
            Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, parsed)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return launch(context, "share", chooser)
    }

    /** 공용 폴더 경로(`Movies/ytDownloader/…`)를 파일 앱(DocumentsUI)으로 연다. 못 열면 FolderHint. */
    fun openFolder(
        context: Context,
        path: String,
    ): OpenResult {
        val doc = DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, "primary:${path.trimEnd('/')}")
        val intent =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(doc, DocumentsContract.Document.MIME_TYPE_DIR)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return when (launch(context, "folder", intent)) {
            OpenResult.Opened -> OpenResult.Opened
            else -> OpenResult.FolderHint(path)
        }
    }

    fun openBrowser(
        context: Context,
        url: String,
    ): OpenResult = launch(context, "browser", Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** F10 [허용하기]: 이 앱의 시스템 알림 설정 화면. */
    fun openNotificationSettings(context: Context): OpenResult =
        launch(
            context,
            "notifSettings",
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )

    private fun launch(
        context: Context,
        action: String,
        intent: Intent,
    ): OpenResult {
        val op = "open-${seq.incrementAndGet()}"
        return try {
            context.startActivity(intent)
            logger.log(LogLevel.Debug, "open", mapOf("op" to op, "action" to action, "result" to "opened"))
            OpenResult.Opened
        } catch (e: ActivityNotFoundException) {
            noApp(op, action, e)
        } catch (e: SecurityException) {
            noApp(op, action, e)
        }
    }

    private fun noApp(
        op: String,
        action: String,
        e: RuntimeException,
    ): OpenResult {
        logger.log(LogLevel.Warn, "open", mapOf("op" to op, "action" to action, "result" to "noApp", "detail" to e.toString()))
        return OpenResult.NoApp
    }

    private fun missing(action: String): OpenResult {
        logger.log(LogLevel.Warn, "open", mapOf("op" to "open-${seq.incrementAndGet()}", "action" to action, "result" to "missing"))
        return OpenResult.Missing
    }
}
