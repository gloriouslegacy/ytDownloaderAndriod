package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.rules.ToolSources
import io.github.gloriouslegacy.ytdownloader.rules.Versions
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/** F2 확인·교체 결과. 문구는 :app(수동은 "업데이트하지 못했어요: <사유>", 자동은 로그만). */
sealed interface UpdateResult {
    data class Updated(
        val version: String,
    ) : UpdateResult

    data object UpToDate : UpdateResult

    /** 자동 확인: 마지막 확인 뒤 24시간 안이라 요청을 보내지 않음(T2.2). */
    data object NotDue : UpdateResult

    /** 큐에 진행·대기 항목이 있어 교체 거부, 시각 미갱신(T2.3·T2.4). */
    data object Denied : UpdateResult

    /** 도구가 준비되지 않아 교체할 yt-dlp 가 없음. */
    data object NotReady : UpdateResult

    data class Failed(
        val reason: UpdateFailure,
    ) : UpdateResult
}

/**
 * Network 확인·내려받기 실패 / BadRelease 릴리스 응답 해석 실패 / Checksum SHA2-256SUMS 항목 없음·형식 오류·해시 불일치 /
 * Install 교체 실패 / NeedsNewApp 같은 버전 검증 연속 실패(앱의 Python 이 낡음).
 */
enum class UpdateFailure { Network, BadRelease, Checksum, Install, NeedsNewApp }

/**
 * F2 yt-dlp 업데이트(D6): getJson → 버전 비교 → SUMS·download·SHA-256 확인(게이트 없이) → 게이트 → 교체 → 게이트 해제.
 * 성공·최신일 때만 마지막 확인 시각을 저장한다. 디스패처는 호출자 코루틴 문맥을 따른다.
 */
class YtDlpUpdater(
    private val tools: ToolsService,
    /** http·clock·logger 와 받은 파일 해시(`Tools.sha256`)에 쓴다. 교체는 ToolsService 로만. */
    ports: Ports,
    private val settings: SettingsService,
    /** 받은 yt-dlp 를 둘 앱 전용 폴더 안 경로(교체 전 staged). */
    private val staged: String,
) {
    private val toolFiles = ports.tools
    private val http = ports.http
    private val clock = ports.clock
    private val logger = ports.logger

    private class Outcome(
        val result: UpdateResult,
        val detail: String = "",
    )

    private val mutex = Mutex()
    private val seq = AtomicInteger()
    private var failedTag: String? = null
    private var verifyFailures = 0

    /** 교체 거부(Denied)로 검증된 staged 를 남긴 (릴리스 태그, 기대 sha256)(D4). 메모리라 재시작하면 사라진다. */
    private var pending: Pair<String, String>? = null
    private val currentYtDlp
        get() =
            tools.versions.value
                ?.versions
                ?.get(ToolId.YtDlp)
    private val needsNewAppFlow = MutableStateFlow(false)

    /** 도구 탭 "yt-dlp 를 업데이트하려면 새 앱 버전이 필요해요" 표시 여부. 성공·최신이면 false 로 돌아간다. */
    val needsNewApp: StateFlow<Boolean> = needsNewAppFlow.asStateFlow()

    /** 앱 시작 때 1회. 마지막 확인 뒤 24시간이 지났을 때만 확인한다. */
    suspend fun autoCheck(gate: ToolGate): UpdateResult {
        val last = settings.settings.value.ytdlpLastCheck
        if (!Versions.dueForCheck(last, clock.now().toEpochMilli())) {
            logger.log(LogLevel.Debug, "ytdlp.update", mapOf("auto" to true, "result" to "NotDue", "last" to last))
            return UpdateResult.NotDue
        }
        return checkNotNull(run(auto = true) { check(gate) })
    }

    /** 설정 > 도구 [지금 업데이트]. */
    suspend fun updateNow(gate: ToolGate): UpdateResult = checkNotNull(run(auto = false) { check(gate) })

    /** 큐가 비면(QueueEvent.Drained) 거부로 남긴 검증된 staged 를 교체한다(D4). 남긴 것이 없거나 현재 버전이 그 이상이면 null. */
    suspend fun installPending(gate: ToolGate): UpdateResult? =
        run(auto = true) {
            val (tag, expected) = pending ?: return@run null
            val current = currentYtDlp
            if (current == null || Versions.isNewerYtDlp(tag, current)) return@run install(gate, tag, expected)
            // 다운그레이드 방지: 그 사이 같거나 새 버전이 깔렸으면 남긴 staged 를 버린다.
            pending = null
            logger.log(LogLevel.Info, "ytdlp.staged", mapOf("discard" to "not-newer", "current" to current))
            null
        }

    /** [step] 이 null 이면(할 일 없음) 로그·시각 저장 없이 null. */
    private suspend fun run(
        auto: Boolean,
        step: suspend () -> Outcome?,
    ): UpdateResult? =
        mutex.withLock {
            val op = "ytdlp-update-${seq.incrementAndGet()}"
            val started = clock.now()
            val outcome = step() ?: return@withLock null
            val result = outcome.result
            val ok = result is UpdateResult.Updated || result == UpdateResult.UpToDate
            if (ok) needsNewAppFlow.value = false
            if (result == UpdateResult.Failed(UpdateFailure.NeedsNewApp)) needsNewAppFlow.value = true
            val saved = ok && settings.update { it.copy(ytdlpLastCheck = clock.now().toEpochMilli()) } == SettingsUpdate.Saved
            logger.log(
                if (result is UpdateResult.Failed) LogLevel.Warn else LogLevel.Info,
                "ytdlp.update",
                mapOf(
                    "op" to op,
                    "auto" to auto,
                    "ok" to ok,
                    "result" to result::class.simpleName,
                    "reason" to (result as? UpdateResult.Failed)?.reason,
                    "detail" to outcome.detail,
                    "checkSaved" to saved,
                    "ms" to Duration.between(started, clock.now()).toMillis(),
                ),
            )
            result
        }

    private suspend fun check(gate: ToolGate): Outcome {
        if (tools.state.value != ToolsState.Ready) return Outcome(UpdateResult.NotReady)
        val release = http.getJson(ToolSources.YTDLP_LATEST_RELEASE)
        val err = release as? IoResult.Err
        // 외부 응답의 태그는 URL 경로에 들어가므로 설치 버전 유무와 상관없이 먼저 형식을 확인한다(값은 로그에 남기지 않음).
        val latest =
            (release as? IoResult.Ok)?.let { ToolSources.latestTag(it.value) }?.takeIf(ToolSources::isYtDlpTag)
                ?: return Outcome(
                    UpdateResult.Failed(if (err != null) UpdateFailure.Network else UpdateFailure.BadRelease),
                    err?.toString() ?: "tag_name missing or malformed",
                )
        val current = currentYtDlp
        if (current != null && !Versions.isNewerYtDlp(latest, current)) {
            pending = null
            return Outcome(UpdateResult.UpToDate, "current=$current")
        }
        // 내려받기·해시 확인은 게이트 없이(받는 동안 큐 사용 가능), 교체만 게이트 안에서.
        return downloadVerified(gate, latest)
    }

    /**
     * 교체 직전 staged 해시를 [expected] 와 다시 비교해 다르면 설치하지 않고 [pending] 을 푼다.
     * 거부면 검증된 staged 를 두고 [pending] 에 남겨 큐가 비면 [installPending] 이 교체한다(D4).
     */
    private suspend fun install(
        gate: ToolGate,
        latest: String,
        expected: String,
    ): Outcome {
        verifyStaged(expected)?.let {
            pending = null
            return it
        }
        if (!gate.start()) return Outcome(UpdateResult.Denied, "latest=$latest").also { pending = latest to expected }
        pending = null
        val installed =
            try {
                tools.installYtDlp(staged)
            } finally {
                // 취소 중에도 게이트를 반드시 풀어 큐가 잠기지 않게 한다.
                withContext(NonCancellable) { gate.end() }
            }
        return when (installed) {
            null -> Outcome(UpdateResult.NotReady)
            is IoResult.Ok -> Outcome(UpdateResult.Updated(installed.value)).also { failedTag = null }
            is IoResult.Err -> Outcome(UpdateResult.Failed(installFailure(latest, installed.error)), installed.toString())
        }
    }

    /** 같은 릴리스 SHA2-256SUMS 의 `yt-dlp` 해시를 얻어 staged 를 (필요하면 받아) 그 해시로 [install] 한다. */
    private suspend fun downloadVerified(
        gate: ToolGate,
        latest: String,
    ): Outcome {
        val sums = http.getText(ToolSources.ytDlpSums(latest), ToolSources.SUMS_MAX_BYTES)
        val expected =
            (sums as? IoResult.Ok)?.let { ToolSources.sha256For(it.value, YTDLP_ASSET) }
                ?: return Outcome(
                    UpdateResult.Failed(if (sums is IoResult.Err) UpdateFailure.Network else UpdateFailure.Checksum),
                    (sums as? IoResult.Err)?.let { "sums $it" } ?: "sums entry missing or malformed",
                )
        // D4: 거부로 남긴 staged 가 같은 해시면 다시 받지 않는다(없는 파일은 Err 라 받는다).
        if (verifyStaged(expected) == null) {
            logger.log(LogLevel.Debug, "ytdlp.staged", mapOf("reuse" to true))
        } else {
            // 덮어쓰기 전에 푼다: 받기·검증이 실패해도 옛 태그로 검증 안 된 staged 를 설치하지 않게.
            pending = null
            val download = http.download(ToolSources.ytDlpDownload(latest), staged)
            if (download is IoResult.Err) return Outcome(UpdateResult.Failed(UpdateFailure.Network), download.toString())
        }
        return install(gate, latest, expected)
    }

    // shortcut: 해시 실패 때 staged 파일을 지울 포트가 없어 남긴다(다음 내려받기가 덮어씀), 정리 포트가 생기면 지운다.
    private suspend fun verifyStaged(expected: String): Outcome? =
        when (val actual = toolFiles.sha256(staged)) {
            is IoResult.Err -> Outcome(UpdateResult.Failed(UpdateFailure.Install), "sha256 $actual")
            is IoResult.Ok ->
                if (actual.value.equals(expected, ignoreCase = true)) {
                    null
                } else {
                    Outcome(UpdateResult.Failed(UpdateFailure.Checksum), "sha256 mismatch expected=$expected actual=${actual.value}")
                }
        }

    // 같은 태그의 버전 확인이 연속 NEEDS_APP_AFTER 회 실패하면 앱의 Python 이 그 yt-dlp 를 못 돌리는 것으로 본다(F2).
    // shortcut: 연속 횟수는 메모리에만 둔다(앱 재시작 시 0), 재시작을 넘겨 세야 하면 Settings 에 칸 추가.
    private fun installFailure(
        tag: String,
        error: IoError,
    ): UpdateFailure {
        if (error != IoError.VersionCheck) return UpdateFailure.Install
        verifyFailures = if (tag == failedTag) verifyFailures + 1 else 1
        failedTag = tag
        return if (verifyFailures >= NEEDS_APP_AFTER) UpdateFailure.NeedsNewApp else UpdateFailure.Install
    }

    private companion object {
        const val NEEDS_APP_AFTER = 2
        const val YTDLP_ASSET = "yt-dlp"
    }
}
