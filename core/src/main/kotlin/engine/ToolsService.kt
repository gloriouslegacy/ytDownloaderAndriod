package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.ToolFailure
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.Tools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/**
 * 큐 게이트(QueueMachine `ToolGateStart`/`ToolGateEnd`, 판정은 QueueEngine 액터).
 * start 가 false 면 큐에 진행·대기 항목이 있어 거부된 것이고, true 면 끝에 end 를 꼭 부른다.
 */
interface ToolGate {
    suspend fun start(): Boolean

    suspend fun end()
}

/** F1 도구 준비·다시 준비. ToolsState 의 유일한 쓰기 주체(F2 교체 중 Updating 포함). 디스패처는 호출자 코루틴 문맥을 따른다. */
class ToolsService(
    private val tools: Tools,
    private val clock: Clock,
    private val logger: Logger,
) {
    private val mutex = Mutex()
    private val seq = AtomicInteger()
    private val stateFlow = MutableStateFlow<ToolsState>(ToolsState.NotReady)
    private val versionsFlow = MutableStateFlow<ToolVersions?>(null)
    val state: StateFlow<ToolsState> = stateFlow.asStateFlow()

    /** 설정 > 도구에 보일 버전(F1). 준비 전·실패면 null. */
    val versions: StateFlow<ToolVersions?> = versionsFlow.asStateFlow()

    /** 시작·[재시도]. 이미 준비됨이면 다시 풀지 않는다(T1.3). */
    suspend fun prepare() =
        mutex.withLock {
            if (stateFlow.value == ToolsState.Ready) return@withLock
            notReadyOnCancel { prepareLocked("tools-prepare-${seq.incrementAndGet()}", clock.now()) }
        }

    /** [도구 다시 준비]: 게이트를 얻으면 지우고 같은 절차로 준비한다. 큐에 진행·대기 항목이 있으면 아무것도 안 하고 false. */
    suspend fun reset(gate: ToolGate): Boolean {
        val op = "tools-reset-${seq.incrementAndGet()}"
        val started = clock.now()
        if (!gate.start()) {
            log(LogLevel.Info, op, started, false, "reason" to "gate-denied")
            return false
        }
        try {
            mutex.withLock {
                notReadyOnCancel {
                    stateFlow.value = ToolsState.Preparing
                    when (val removed = tools.reset()) {
                        is IoResult.Err -> fail(op, started, failureOf(removed.error), "detail" to removed.detail)
                        is IoResult.Ok -> prepareLocked(op, started)
                    }
                }
            }
        } finally {
            withContext(NonCancellable) { gate.end() }
        }
        return true
    }

    /**
     * F2 교체(게이트는 호출자가 잡는다). Ready 일 때만 Updating 으로 바꿔 설치하고 결과와 무관하게 Ready 로 돌린다
     * — 실패면 기존 yt-dlp 가 그대로다(T2.1). 준비되지 않았으면 null.
     */
    suspend fun installYtDlp(staged: String): IoResult<String>? =
        mutex.withLock {
            if (stateFlow.value != ToolsState.Ready) return@withLock null
            stateFlow.value = ToolsState.Updating
            try {
                tools.installYtDlp(staged).also { result ->
                    if (result is IoResult.Ok) versionsFlow.update { it?.copy(versions = it.versions + (ToolId.YtDlp to result.value)) }
                }
            } finally {
                stateFlow.value = ToolsState.Ready
            }
        }

    /** 4개 버전이 모두 나와야 Ready(T1.1). 실패면 만들다 만 파일을 지우고 Failed(T1.2). */
    private suspend fun prepareLocked(
        op: String,
        started: Instant,
    ) {
        stateFlow.value = ToolsState.Preparing
        val result = tools.prepare()
        if (result is IoResult.Ok && ToolId.entries.all { !result.value.versions[it].isNullOrBlank() }) {
            versionsFlow.value = result.value
            stateFlow.value = ToolsState.Ready
            log(LogLevel.Info, op, started, true, "versions" to result.value.versions)
            return
        }
        val err = result as? IoResult.Err
        val code = err?.let { failureOf(it.error) } ?: ToolFailure.VersionCheck
        val cleaned = tools.reset() is IoResult.Ok
        fail(op, started, code, "detail" to (err?.detail ?: "version missing"), "cleaned" to cleaned)
    }

    /** 준비 도중 취소되면 Preparing 에 멈춰 있지 않게 NotReady 로 되돌린다(다음 prepare 가 다시 시도). */
    private inline fun notReadyOnCancel(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            versionsFlow.value = null
            stateFlow.value = ToolsState.NotReady
            throw e
        }
    }

    private fun fail(
        op: String,
        started: Instant,
        code: ToolFailure,
        vararg extra: Pair<String, Any?>,
    ) {
        versionsFlow.value = null
        stateFlow.value = ToolsState.Failed(code)
        log(LogLevel.Warn, op, started, false, "code" to code, *extra)
    }

    // 실행 불가(NotFound·Timeout)는 버전 확인 실패, 그 밖의 쓰기·풀기 오류는 압축 해제 실패로 본다.
    private fun failureOf(error: IoError): ToolFailure =
        when (error) {
            IoError.NoSpace -> ToolFailure.NoSpace
            IoError.VersionCheck, IoError.NotFound, IoError.Timeout -> ToolFailure.VersionCheck
            else -> ToolFailure.Unpack
        }

    private fun log(
        level: LogLevel,
        op: String,
        started: Instant,
        ok: Boolean,
        vararg extra: Pair<String, Any?>,
    ) = logger.log(
        level,
        "tools.prepare",
        mapOf("op" to op, "ok" to ok, "ms" to Duration.between(started, clock.now()).toMillis()) + extra,
    )
}
