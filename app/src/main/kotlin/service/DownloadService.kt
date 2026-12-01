package io.github.gloriouslegacy.ytdownloader.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import io.github.gloriouslegacy.ytdownloader.App
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput

/**
 * F10·baseline D7: 다운로드는 엔진(앱 스코프)이 하고, 이 서비스는 프로세스 유지 + 진행 알림만 한다.
 * 시작·종료는 [ServiceController], 알림 내용은 [Notifier].
 */
class DownloadService : Service() {
    private val container get() = (application as App).container
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val fresh = !foreground
        // 어떤 액션이든 먼저: startForegroundService 로 받은 시작은 종료 전에 반드시 startForeground 해야 한다(API 31+ 크래시)
        ServiceCompat.startForeground(
            this,
            Notifier.PROGRESS_ID,
            container.notifier.initial(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        foreground = true
        when (intent?.action) {
            ACTION_SHUTDOWN -> shutdown(startId)
            ACTION_STOP -> {
                // [중지] = 전체 중지(T10.4). 떠 있던 서비스는 serviceNeeded → false 에 ServiceController 가 ACTION_SHUTDOWN 을 보낸다.
                container.engine.command(QueueInput.StopAll)
                // 안 떠 있던 서비스(시작 실패 뒤 남은 진행 알림의 [중지])는 종료가 오지 않아 스스로 끝낸다
                if (fresh) shutdown(startId)
            }
        }
        return START_NOT_STICKY
    }

    /** stopSelf(startId): 뒤에 온 시작 명령이 남아 있으면 서비스를 끝내지 않는다. */
    private fun shutdown(startId: Int) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf(startId)
    }

    /** API 35+ 시스템 시간 한도: 진행 항목 실패("시스템 제한으로 중단됐어요")·큐 중지(T10.6) 뒤 종료. */
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        container.engine.command(QueueInput.SystemLimit)
        stopSelf()
    }

    companion object {
        const val ACTION_START = "io.github.gloriouslegacy.ytdownloader.action.START"
        const val ACTION_STOP = "io.github.gloriouslegacy.ytdownloader.action.STOP"
        const val ACTION_SHUTDOWN = "io.github.gloriouslegacy.ytdownloader.action.SHUTDOWN"
    }
}
