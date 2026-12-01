package io.github.gloriouslegacy.ytdownloader.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.gloriouslegacy.ytdownloader.MainActivity
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.system.EXTRA_TAB
import io.github.gloriouslegacy.ytdownloader.system.Opener
import io.github.gloriouslegacy.ytdownloader.system.TAB_HISTORY
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.resolve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * F10·app-plan D8: `engine.notifications` 를 OS 알림으로 보낸다. 서비스가 끝난 뒤 오는 Drained 도 보내야 해서 서비스 밖(앱 스코프)에 둔다.
 * Progress 는 서비스 알림 id 를 갱신(1초 제한은 core NotifyDriver), Done·Failed 는 건마다 새 id, Drained 는 고정 id.
 * 권한이 없으면 OS 가 알림만 버리고 서비스·다운로드는 그대로다.
 */
class Notifier(
    private val context: Context,
    private val engine: Engine,
    private val opener: Opener,
    private val logger: Logger,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val resultIds = AtomicInteger(RESULT_ID_BASE)

    fun start(scope: CoroutineScope): Job {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(
                    CHANNEL_PROGRESS,
                    context.getString(R.string.notif_channel_progress),
                    NotificationManager.IMPORTANCE_LOW,
                ),
                NotificationChannel(
                    CHANNEL_RESULT,
                    context.getString(R.string.notif_channel_result),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            ),
        )
        return scope.launch { engine.notifications.collect { post(it) } }
    }

    /** DownloadService 가 포그라운드인지. 쓰기는 [lock] 안에서만. */
    @Volatile
    var foreground = false
        private set
    private val lock = Any()

    /**
     * DownloadService 의 포그라운드 진입(첫 진행 알림). 진행 알림 갱신과 같은 잠금 안에서 해 겹치지 않게 한다.
     * 실패(FGS 시작 제한 ForegroundServiceStartNotAllowedException 등)는 Warn 후 false — 다운로드는 엔진에서 계속.
     */
    fun enterForeground(service: Service): Boolean =
        synchronized(lock) {
            try {
                val initial = progress(context.getString(R.string.notif_starting), null, 0)
                ServiceCompat.startForeground(service, PROGRESS_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                foreground = true
            } catch (e: IllegalStateException) {
                logger.log(LogLevel.Warn, "fgs.foreground", mapOf("ok" to false, "detail" to e.toString()))
            }
            foreground
        }

    /** 포그라운드 해제 + 진행 알림 제거. 이 뒤에 온 Progress 는 [post] 가 버린다. */
    fun leaveForeground(service: Service) =
        synchronized(lock) {
            ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foreground = false
        }

    private fun post(spec: NotificationSpec) {
        // 서비스가 멈춘 뒤 늦게 온 진행은 버린다(멈춘 서비스 id 로 [중지] 알림이 남지 않게)
        if (spec is NotificationSpec.Progress && !engine.serviceNeeded.value) return
        val kind = spec::class.simpleName
        val id =
            when (spec) {
                is NotificationSpec.Progress -> PROGRESS_ID
                is NotificationSpec.Drained -> DRAINED_ID
                else -> resultIds.incrementAndGet()
            }
        try {
            val notification = build(spec, id)
            if (spec is NotificationSpec.Progress) {
                // 포그라운드 전환과 같은 잠금에서 확인: 서비스 종료(알림 제거) 직후 진행 알림이 ongoing 으로 다시 올라가지 않게
                synchronized(lock) { if (foreground) manager.notify(id, notification) else return }
            } else {
                manager.notify(id, notification)
            }
            logger.log(LogLevel.Debug, "notify", mapOf("kind" to kind, "id" to id))
        } catch (e: SecurityException) {
            // 일부 기기는 권한 없을 때 버리지 않고 던진다 — 알림만 빠지고 다운로드는 계속(F10)
            logger.log(LogLevel.Warn, "notify", mapOf("kind" to kind, "id" to id, "ok" to false, "detail" to e.toString()))
        } catch (e: IllegalArgumentException) {
            // 그 밖의 실패도 collect 를 끊지 않는다
            logger.log(LogLevel.Warn, "notify", mapOf("kind" to kind, "id" to id, "ok" to false, "detail" to e.toString()))
        } catch (e: IllegalStateException) {
            logger.log(LogLevel.Warn, "notify", mapOf("kind" to kind, "id" to id, "ok" to false, "detail" to e.toString()))
        }
    }

    private fun build(
        spec: NotificationSpec,
        id: Int,
    ): Notification {
        val title = Texts.notification(spec).resolve(context.resources)
        return when (spec) {
            is NotificationSpec.Progress -> progress(title, spec.percent, spec.waiting)
            is NotificationSpec.Done -> result(title, doneIntent(spec.location, id), android.R.drawable.stat_sys_download_done)
            is NotificationSpec.Failed -> result(title, mainIntent(id, TAB_HISTORY), android.R.drawable.stat_notify_error)
            is NotificationSpec.Drained -> result(title, mainIntent(id, null), android.R.drawable.stat_sys_download_done)
        }
    }

    private fun progress(
        title: String,
        percent: Double?,
        waiting: Int,
    ): Notification =
        NotificationCompat
            .Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (waiting > 0) context.getString(R.string.notif_progress_more, waiting) else null)
            .setProgress(PERCENT_MAX, percent?.toInt() ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(mainIntent(PROGRESS_ID, null))
            .addAction(0, context.getString(R.string.notif_stop), stopIntent)
            .build()

    private fun result(
        title: String,
        tap: PendingIntent,
        icon: Int,
    ): Notification =
        NotificationCompat
            .Builder(context, CHANNEL_RESULT)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()

    /** 단일 영상 → 파일 열기, 재생목록(uri 없음)·파일 형식을 모름 → 기록 탭(F10). */
    private fun doneIntent(
        location: Location,
        id: Int,
    ): PendingIntent =
        location.uri?.let { opener.fileIntent(context, it) }?.let { activity(id, it) }
            ?: mainIntent(id, TAB_HISTORY)

    private fun mainIntent(
        id: Int,
        tab: String?,
    ): PendingIntent {
        val intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        tab?.let { intent.putExtra(EXTRA_TAB, it) }
        return activity(id, intent)
    }

    // 요청 코드 = 알림 id: 알림마다 다른 extra·data 가 서로 덮어쓰지 않게
    private fun activity(
        id: Int,
        intent: Intent,
    ): PendingIntent = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private val stopIntent: PendingIntent =
        PendingIntent.getService(
            context,
            0,
            Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        /** 포그라운드 서비스 알림 id(진행 알림이 같은 id 로 갱신). */
        const val PROGRESS_ID = 1
        private const val DRAINED_ID = 2
        private const val RESULT_ID_BASE = 100
        private const val PERCENT_MAX = 100
        private const val CHANNEL_PROGRESS = "progress"
        private const val CHANNEL_RESULT = "result"
    }
}
