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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            // [중지] = 전체 중지(T10.4). 서비스 종료는 serviceNeeded → false 에 ServiceController 가 한다.
            container.engine.command(QueueInput.StopAll)
        } else {
            ServiceCompat.startForeground(
                this,
                Notifier.PROGRESS_ID,
                container.notifier.initial(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        }
        return START_NOT_STICKY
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
        const val ACTION_STOP = "io.github.gloriouslegacy.ytdownloader.action.STOP"
    }
}
