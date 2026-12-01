package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.HistoryEntry
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Paths
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.rules.FailStage
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.rules.RunResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.time.Duration

/**
 * :core 공개 진입점(0001 D6 수동 DI, 0003 D5·D6). 서비스·큐·알림을 조립하고 화면·서비스가 구독할 흐름과 명령을 낸다.
 * 엔진 코루틴은 [scope] 아래 SupervisorJob 에서 돌고(하나가 죽어도 나머지는 계속), 항목 실행은 [io] 에서 돈다.
 * 명령 함수는 호출자 코루틴 문맥을 따른다.
 */
class Engine(
    private val ports: Ports,
    paths: Paths,
    /** 현재 앱 버전(F12 AppUpdateCheck 가 쓴다). */
    val appVersion: String,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    // 예상 밖 예외(버그)의 종단: 로그를 남기고, 항목 실행 코루틴(이름 ITEM_RUN_NAME)이 죽었으면 그 항목을 실패로 돌려 Running 에 멈추지 않게 한다.
    private val crashHandler: CoroutineExceptionHandler =
        CoroutineExceptionHandler { context, e ->
            val running =
                queueEngine.queue.value.items
                    .firstOrNull { it.state is ItemState.Running }
                    ?.takeIf { context[CoroutineName]?.name == QueueEngine.ITEM_RUN_NAME }
            ports.logger.log(
                LogLevel.Error,
                "engine.crash",
                mapOf(
                    "item" to running?.id?.value,
                    "attempt" to running?.attempt,
                    "error" to e::class.simpleName,
                    "detail" to e.message,
                    "stack" to e.stackTraceToString(),
                ),
            )
            running?.let {
                val failed = RunResult.Failed(FailureReason.Raw(QueueEngine.CRASH_REASON), FailStage.Download)
                queueEngine.post(QueueInput.RunFinished(it.id, it.attempt, failed))
            }
        }
    private val engineScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]) + crashHandler)
    private val loaded = CompletableDeferred<Unit>()

    private val settingsService = SettingsService(ports.store, ports.clock, ports.logger)
    private val historyService = HistoryService(ports.store, ports.media, ports.clock, ports.logger)
    private val toolsService = ToolsService(ports.tools, ports.clock, ports.logger)
    private val updater = YtDlpUpdater(toolsService, ports, settingsService, "${paths.filesDir}/$STAGED_YTDLP")
    private val queueEngine: QueueEngine = QueueEngine(ports, paths.tools, historyService, engineScope, io)
    private val notifyDriver =
        NotifyDriver(queueEngine.queue, queueEngine.events, settingsService.settings, ports.clock, ports.logger, engineScope)

    val queue: StateFlow<QueueView> = queueEngine.queue
    val tools: StateFlow<ToolsState> = toolsService.state

    /** 설정 > 도구 버전 표시(F1). 준비 전·실패면 null. */
    val toolVersions: StateFlow<ToolVersions?> = toolsService.versions

    /** 도구 탭 "yt-dlp 를 업데이트하려면 새 앱 버전이 필요해요"(F2). */
    val ytDlpNeedsNewApp: StateFlow<Boolean> = updater.needsNewApp
    val settings: StateFlow<Settings> = settingsService.settings
    val history: StateFlow<List<HistoryEntry>> = historyService.entries
    val logs: StateFlow<List<String>> = queueEngine.logs
    val events: SharedFlow<QueueEvent> = queueEngine.events

    /** 보낼 알림(F7·F10). 문구는 :app Notifier. */
    val notifications: SharedFlow<NotificationSpec> = notifyDriver.specs

    /** 포그라운드 서비스 필요 여부(F10 T10.3, 0003 D5): 대기·진행 1개 이상 & 중지 아님. :app ServiceController 가 구독한다. */
    val serviceNeeded: StateFlow<Boolean> =
        queue.map(::needsService).stateIn(engineScope, SharingStarted.Eagerly, needsService(queue.value))

    /** F12 앱 새 버전 확인(app-plan D2): 배너는 `latest`, 설정 [업데이트 확인]은 `check(manual = true)`. 시작 때 1회는 [start] 가 띄운다. */
    val appUpdate: AppUpdateCheck = AppUpdateCheck(ports.http, ports.clock, ports.logger, appVersion)

    /**
     * 앱 시작 때 1회(0003 D6). 설정·기록 읽기 → 알림 구독(큐 이벤트보다 먼저) → 남은 작업 폴더 삭제·큐 시작(T10.5) → 도구 준비(F1)
     * → 준비되면 yt-dlp 자동 확인(F2, 첫 실행은 마지막 확인 시각이 없어 바로 확인). 앱 새 버전 확인(F12)은 읽기 뒤 병렬로 1회.
     * 엔진 스코프에서 돌아 호출자를 막지 않는다.
     * 다시 불러도 한 번만 돌고 같은 Job 을 돌려준다.
     */
    fun start(): Job = startJob

    private val startJob: Job by lazy {
        engineScope.launch {
            val started = ports.clock.now()
            // 읽기가 예상 밖 예외로 죽어도 crashHandler 가 로그를 남기고 기본값으로 계속한다 — enqueue 가 읽기·큐 시작을 영원히 기다리지 않게.
            try {
                supervisorScope {
                    launch { settingsService.load() }.join()
                    launch { historyService.load() }
                }
            } finally {
                loaded.complete(Unit)
            }
            // F12: 도구 준비·yt-dlp 확인과 무관하게 형제 코루틴으로 1회 — 실패는 AppUpdateCheck 가 로그만 남기고 시작 흐름을 막지 않는다.
            engineScope.launch { appUpdate.check(manual = false) }
            notifyDriver.begin()
            // F2 D4: 큐가 비면 거부로 남긴 staged 교체. 설치 검증 동안 events 수집을 막지 않게(밀리면 큐 액터가 기다림) 따로 launch.
            engineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                events.filterIsInstance<QueueEvent.Drained>().collect { engineScope.launch { updater.installPending(queueEngine) } }
            }
            queueEngine.begin()
            toolsService.prepare()
            val ms = Duration.between(started, ports.clock.now()).toMillis()
            ports.logger.log(LogLevel.Info, "engine.start", mapOf("tools" to tools.value::class.simpleName, "ms" to ms))
            if (tools.value == ToolsState.Ready) updater.autoCheck(queueEngine)
        }
    }

    /**
     * F3(App)·F4(Share)·F8 [다시 큐에]. 옵션은 지금 설정의 스냅샷이고, 설정을 읽기 전이면 다 읽을 때까지 기다린다.
     * [format] 이 있으면 스냅샷의 포맷만 바꾼다(F4 시트·F8 기록 포맷, 설정은 바꾸지도 저장하지도 않음). 음원 자막 끔은 큐가 고정한다.
     */
    suspend fun enqueue(
        text: String,
        origin: Origin,
        format: Format? = null,
    ): EnqueueOutcome {
        loaded.await()
        val options = optionsOf(settings.value)
        return queueEngine.enqueue(text, format?.let { options.copy(format = it) } ?: options, origin)
    }

    /** Skip·StopAll·Resume·Retry·Delete·ClearDone·SystemLimit(F5·F10). 추가는 [enqueue], 실행 결과·도구 게이트는 엔진 내부 입력이라 받지 않는다. */
    fun command(input: QueueInput) {
        require(
            input !is QueueInput.Enqueue &&
                input !is QueueInput.RunFinished &&
                input !is QueueInput.Progressed &&
                input != QueueInput.ToolGateStart &&
                input != QueueInput.ToolGateEnd,
        ) { "internal queue input ${input::class.simpleName}" }
        queueEngine.post(input)
    }

    /** 배너 [재시도](F1). */
    suspend fun prepareTools() = toolsService.prepare()

    /** [도구 다시 준비](F1). 큐에 진행·대기 항목이 있으면 false. */
    suspend fun resetTools(): Boolean = toolsService.reset(queueEngine)

    /** [지금 업데이트](F2). */
    suspend fun updateYtDlp(): UpdateResult = updater.updateNow(queueEngine)

    suspend fun updateSettings(transform: (Settings) -> Settings): SettingsUpdate = settingsService.update(transform)

    suspend fun deleteHistory(id: Long): IoResult<Unit> = historyService.delete(id)

    suspend fun clearHistory(): IoResult<Unit> = historyService.clear()

    /** 기록 행의 파일이 지워졌는지(F8). */
    suspend fun isMissing(entry: HistoryEntry): IoResult<Boolean> = historyService.isMissing(entry)

    private companion object {
        const val STAGED_YTDLP = "yt-dlp.staged"
    }
}

private fun needsService(view: QueueView) =
    !view.stopped && view.items.any { it.state == ItemState.Waiting || it.state is ItemState.Running }

/** [큐에 추가] 시점 옵션 스냅샷(F3). */
private fun optionsOf(s: Settings) = ItemOptions(s.format, Subs(s.subsOn, s.subsLang), s.thumbnail, s.structured, s.maxN, s.singleOnly)
