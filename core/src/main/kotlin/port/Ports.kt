package io.github.gloriouslegacy.ytdownloader.port

import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import java.time.Instant

// D2 I/O 경계. 구현은 :platform, 가짜는 :core 테스트. 계약: 예외를 던지지 않고 결과 값으로 실패를 낸다.
// 경로는 :platform 이 구한 절대 경로 문자열이다.

/** 포트 공통 실패 분류. detail 은 로그용 기술 정보(사용자 문구 아님). */
enum class IoError { NoSpace, NotFound, Unpack, VersionCheck, Timeout, Network, HttpStatus, Io }

sealed interface IoResult<out T> {
    data class Ok<out T>(
        val value: T,
    ) : IoResult<T>

    data class Err(
        val error: IoError,
        val detail: String = "",
    ) : IoResult<Nothing>
}

/** yt-dlp 실행 결과. NotStarted = 도구 실행 불가(F5 ToolMissing 근거). */
sealed interface Exit {
    data class Code(
        val code: Int,
    ) : Exit

    data object Cancelled : Exit

    data class NotStarted(
        val detail: String,
    ) : Exit
}

interface YtDlpRunner {
    /** args 는 리스트 그대로 전달(셸 조립 없음). runId 는 `item-<id>-<attempt>`. onLine 은 출력 줄마다. */
    suspend fun run(
        args: List<String>,
        runId: String,
        onLine: (String) -> Unit,
    ): Exit

    /**
     * 그 실행의 자식 프로세스까지 종료(SIGTERM → 3초 → SIGKILL).
     * run 전에 같은 runId 로 cancel 이 오면 그 run 은 시작 즉시 Exit.Cancelled.
     */
    suspend fun cancel(runId: String)
}

interface Tools {
    suspend fun prepare(): IoResult<ToolVersions>

    suspend fun versions(): IoResult<ToolVersions>

    /** staged 파일을 검증 후 교체, 실패 시 기존 복원. Ok 값은 새 yt-dlp 버전. */
    suspend fun installYtDlp(staged: String): IoResult<String>

    /** 파일의 SHA-256(소문자 hex 64자). 받은 실행 파일 무결성 확인용(F2). */
    suspend fun sha256(path: String): IoResult<String>

    suspend fun reset(): IoResult<Unit>
}

interface Http {
    suspend fun getJson(url: String): IoResult<String>

    /** 본문 텍스트(UTF-8). maxBytes 를 넘으면 더 읽지 않고 Err(Io). */
    suspend fun getText(
        url: String,
        maxBytes: Int,
    ): IoResult<String>

    /** Ok 값은 받은 바이트 수. */
    suspend fun download(
        url: String,
        dest: String,
    ): IoResult<Long>
}

interface TextStore {
    /** 파일이 없으면 Err(NotFound). */
    suspend fun read(name: String): IoResult<String>

    suspend fun write(
        name: String,
        text: String,
    ): IoResult<Unit>

    /** name 을 `<name>.bak` 으로 옮긴다(F8·F9 손상 파일). */
    suspend fun backup(name: String): IoResult<Unit>
}

interface WorkDir {
    /** `work/<item-id>/` 경로(없으면 만든다). */
    suspend fun itemDir(id: ItemId): IoResult<String>

    suspend fun clearPartials(id: ItemId): IoResult<Unit>

    suspend fun delete(id: ItemId): IoResult<Unit>

    suspend fun deleteAll(): IoResult<Unit>

    /** 그 항목 폴더의 완성 파일 경로들. */
    suspend fun outputs(id: ItemId): IoResult<List<String>>
}

interface MediaSaver {
    /** rel 은 `Movies/ytDownloader/…` 같은 상대 경로. 이 앱이 만든 같은 이름 파일이 있는지(F6). */
    suspend fun exists(
        rel: String,
        name: String,
    ): IoResult<Boolean>

    /** exists 와 같은 판정. Ok(null) 은 없음, 있으면 이 앱이 만든 그 파일의 content uri(F8 "이미 있음" [열기]). */
    suspend fun find(
        rel: String,
        name: String,
    ): IoResult<String?>

    /** Ok 값은 저장된 항목의 uri 문자열. */
    suspend fun save(
        file: String,
        rel: String,
        name: String,
        mime: String,
    ): IoResult<String>

    suspend fun isAlive(uri: String): IoResult<Boolean>
}

interface Clock {
    fun now(): Instant
}

enum class LogLevel { Debug, Info, Warn, Error }

interface Logger {
    /** 한 줄 `event key=value ...`(D10). fields 에 비밀값을 넣지 않는다. */
    fun log(
        level: LogLevel,
        event: String,
        fields: Map<String, Any?> = emptyMap(),
    )
}

/** 도구 실행 파일 경로(F6 `--ffmpeg-location`·`--js-runtimes quickjs:<경로>`). */
data class ToolPaths(
    val ffmpeg: String,
    val quickJs: String,
)

/** :platform 이 구해 주입하는 앱 전용 폴더 경로. */
data class Paths(
    val filesDir: String,
    val workDir: String,
    val tools: ToolPaths,
)

/** :platform `PlatformPorts.create` 가 반환하는 포트 묶음. */
data class Ports(
    val runner: YtDlpRunner,
    val tools: Tools,
    val http: Http,
    val store: TextStore,
    val workDir: WorkDir,
    val media: MediaSaver,
    val clock: Clock,
    val logger: Logger,
)
