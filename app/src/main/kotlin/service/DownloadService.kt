package io.github.gloriouslegacy.ytdownloader.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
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
        val notifier = container.notifier
        val plan = startAction(intent?.action, notifier.foreground)
        // 실패(Notifier 가 Warn)하면 다운로드는 엔진에서 계속, 서비스만 끝낸다
        val failed = plan.startForeground && !notifier.enterForeground(this)
        if (plan.stopAll) container.engine.command(QueueInput.StopAll)
        if (plan.removeForeground) notifier.leaveForeground(this)
        // stopSelf(startId): 뒤에 온 시작 명령이 남아 있으면 서비스를 끝내지 않는다
        if (plan.stopSelf || failed) stopSelf(startId)
        return START_NOT_STICKY
    }

    /** API 35+ 시스템 시간 한도: 진행 항목 실패("시스템 제한으로 중단됐어요")·큐 중지(T10.6) 뒤 종료. */
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        container.engine.command(QueueInput.SystemLimit)
        container.notifier.leaveForeground(this)
        stopSelf()
    }

    companion object {
        const val ACTION_START = "io.github.gloriouslegacy.ytdownloader.action.START"
        const val ACTION_STOP = "io.github.gloriouslegacy.ytdownloader.action.STOP"
        const val ACTION_SHUTDOWN = "io.github.gloriouslegacy.ytdownloader.action.SHUTDOWN"
    }
}

/** onStartCommand 가 할 일. */
internal data class StartPlan(
    val startForeground: Boolean = false,
    val stopAll: Boolean = false,
    val removeForeground: Boolean = false,
    val stopSelf: Boolean = false,
)

/** 액션·현재 포그라운드 여부만으로 정하는 순수 판정(단위 테스트용으로 분리). */
internal fun startAction(
    action: String?,
    foreground: Boolean,
): StartPlan =
    when (action) {
        // startService 로 온다: 새 인스턴스(백그라운드)가 startForeground 를 부르면 ForegroundServiceStartNotAllowedException
        DownloadService.ACTION_SHUTDOWN -> StartPlan(removeForeground = foreground, stopSelf = true)
        // [중지] = 전체 중지(T10.4, PendingIntent.getService). 떠 있으면 진행 알림을 덮지 않고, 종료는 serviceNeeded → false 에
        // ServiceController 가 보낸다. 안 떠 있던 새 인스턴스는 종료가 오지 않아 스스로 끝낸다.
        DownloadService.ACTION_STOP -> StartPlan(stopAll = true, stopSelf = !foreground)
        // START(startForegroundService): 종료 전에 반드시 startForeground(API 31+ 크래시)
        else -> StartPlan(startForeground = true)
    }
