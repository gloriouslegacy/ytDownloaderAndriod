package io.github.gloriouslegacy.ytdownloader.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/** [DownloadService] 에 액션 Intent 보내기(테스트는 가짜). */
fun interface ServiceStarter {
    fun send(action: String)
}

/**
 * 시작은 startForegroundService, 종료는 startService 로 보낸다(FGS 가 떠 있는 앱은 백그라운드 시작 제한을 받지 않는다).
 * stopService 는 쓰지 않는다: 시작 직후 오면 onStartCommand 의 startForeground 전에 서비스가 끝나 API 31+ 에서 크래시.
 */
class AndroidServiceStarter(
    private val context: Context,
) : ServiceStarter {
    override fun send(action: String) {
        val intent = Intent(context, DownloadService::class.java).setAction(action)
        if (action == DownloadService.ACTION_START) ContextCompat.startForegroundService(context, intent) else context.startService(intent)
    }
}

/**
 * F10·app-plan D8: `engine.serviceNeeded` 가 true 가 되면 서비스 시작, false 가 되면 종료 액션을 보낸다.
 * 시작에 성공한 서비스에만 종료를 보낸다(처음의 false·시작 실패 뒤 false 에 서비스를 새로 띄우지 않게).
 */
class ServiceController(
    private val needed: StateFlow<Boolean>,
    private val starter: ServiceStarter,
    private val logger: Logger,
) {
    private val seq = AtomicInteger()

    // collect 하나에서만 읽고 쓴다
    private var started = false

    fun start(scope: CoroutineScope): Job = scope.launch { needed.collect { switch(it) } }

    private fun switch(on: Boolean) {
        if (!on && !started) return
        val op = "fgs-${seq.incrementAndGet()}"
        val event = if (on) "fgs.start" else "fgs.stop"
        try {
            starter.send(if (on) DownloadService.ACTION_START else DownloadService.ACTION_SHUTDOWN)
            started = on
            logger.log(LogLevel.Info, event, mapOf("op" to op))
        } catch (e: IllegalStateException) {
            // FGS 시작 제한(ForegroundServiceStartNotAllowedException) 등 — 다운로드는 엔진에서 계속, 다음 전이에 다시 시도
            failed(LogLevel.Error, event, op, e)
        } catch (e: SecurityException) {
            failed(LogLevel.Error, event, op, e)
        } catch (e: IllegalArgumentException) {
            // 그 밖의 실패도 collect 를 끊지 않는다
            failed(LogLevel.Warn, event, op, e)
        }
    }

    private fun failed(
        level: LogLevel,
        event: String,
        op: String,
        e: RuntimeException,
    ) = logger.log(level, event, mapOf("op" to op, "ok" to false, "detail" to e.toString()))
}
