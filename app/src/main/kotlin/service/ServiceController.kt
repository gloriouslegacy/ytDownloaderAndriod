package io.github.gloriouslegacy.ytdownloader.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/** 포그라운드 서비스 시작·종료(테스트는 가짜). */
interface ServiceStarter {
    fun start()

    fun stop()
}

/** [DownloadService] 를 startForegroundService·stopService 로 시작·종료한다. */
class AndroidServiceStarter(
    private val context: Context,
) : ServiceStarter {
    private fun intent() = Intent(context, DownloadService::class.java)

    override fun start() {
        ContextCompat.startForegroundService(context, intent())
    }

    override fun stop() {
        context.stopService(intent())
    }
}

/**
 * F10·app-plan D8: `engine.serviceNeeded` 가 true 가 되면 서비스 시작, false 가 되면 종료.
 * 처음의 false 는 아직 시작한 서비스가 없어 건너뛴다(StateFlow 라 같은 값은 다시 오지 않는다).
 */
class ServiceController(
    private val needed: StateFlow<Boolean>,
    private val starter: ServiceStarter,
    private val logger: Logger,
) {
    private val seq = AtomicInteger()

    fun start(scope: CoroutineScope): Job = scope.launch { needed.dropWhile { !it }.collect { switch(it) } }

    private fun switch(on: Boolean) {
        val op = "fgs-${seq.incrementAndGet()}"
        val event = if (on) "fgs.start" else "fgs.stop"
        try {
            if (on) starter.start() else starter.stop()
            logger.log(LogLevel.Info, event, mapOf("op" to op))
        } catch (e: IllegalStateException) {
            // FGS 시작 제한(ForegroundServiceStartNotAllowedException) 등 — 다운로드는 엔진에서 계속, 다음 전이에 다시 시도
            failed(event, op, e)
        } catch (e: SecurityException) {
            failed(event, op, e)
        }
    }

    private fun failed(
        event: String,
        op: String,
        e: RuntimeException,
    ) = logger.log(LogLevel.Error, event, mapOf("op" to op, "ok" to false, "detail" to e.toString()))
}
