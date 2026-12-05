package io.github.gloriouslegacy.ytdownloader.engine

import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.Http
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.rules.ReleaseAsset
import io.github.gloriouslegacy.ytdownloader.rules.ToolSources
import io.github.gloriouslegacy.ytdownloader.rules.UpdateAsset
import io.github.gloriouslegacy.ytdownloader.rules.Versions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/** F12 확인 결과. 문구는 :app(배너 "새 버전 vX.Y.Z 있음", 수동 "최신 버전이에요"·"업데이트를 확인하지 못했어요"). */
sealed interface AppUpdateResult {
    /**
     * tag 는 정식 semver 를 통과한 값, url 은 이 레포 릴리스 페이지(ToolSources.appReleasePage),
     * assets 는 UpdateAsset.parse 결과(검증 전, UpdateAsset.pick 으로 고른다).
     */
    data class NewVersion(
        val tag: String,
        val url: String,
        val assets: List<ReleaseAsset> = emptyList(),
    ) : AppUpdateResult

    /** 최신이거나, 최신 태그가 프리릴리스·비 semver 라 무시함. */
    data object UpToDate : AppUpdateResult

    data class Failed(
        val code: AppUpdateFailure,
    ) : AppUpdateResult
}

/** Network 요청 실패 / BadRelease 응답이 JSON 아님·tag_name 없음. */
enum class AppUpdateFailure { Network, BadRelease }

/** F12 앱 새 버전 확인: getJson 1회 → Versions.isNewer. 예외를 던지지 않고 디스패처는 호출자 문맥을 따른다. */
class AppUpdateCheck(
    private val http: Http,
    private val clock: Clock,
    private val logger: Logger,
    /** 현재 앱 versionName. */
    private val current: String,
) {
    private val seq = AtomicInteger()
    private val latestFlow = MutableStateFlow<AppUpdateResult?>(null)

    /** 마지막으로 성공한 확인 결과(메인 배너는 NewVersion 일 때). 실패는 넣지 않아 이전 결과가 남는다. */
    val latest: StateFlow<AppUpdateResult?> = latestFlow.asStateFlow()

    /** manual=false 는 앱 시작 때 1회(실패는 로그만, 호출자가 결과를 버린다), true 는 설정 > 앱 정보 [업데이트 확인]. */
    suspend fun check(manual: Boolean): AppUpdateResult {
        val op = "app-update-${seq.incrementAndGet()}"
        val started = clock.now()
        val (result, detail) =
            when (val response = http.getJson(ToolSources.APP_LATEST_RELEASE)) {
                is IoResult.Err -> AppUpdateResult.Failed(AppUpdateFailure.Network) to response.toString()
                is IoResult.Ok -> evaluate(response.value)
            }
        if (result !is AppUpdateResult.Failed) latestFlow.value = result
        logger.log(
            if (result is AppUpdateResult.Failed) LogLevel.Warn else LogLevel.Info,
            "app.update",
            mapOf(
                "op" to op,
                "manual" to manual,
                "result" to result::class.simpleName,
                "code" to (result as? AppUpdateResult.Failed)?.code,
                // 외부 태그는 semver 를 통과한 NewVersion 일 때만 남긴다.
                "tag" to (result as? AppUpdateResult.NewVersion)?.tag,
                "detail" to detail,
                "ms" to Duration.between(started, clock.now()).toMillis(),
            ),
        )
        return result
    }

    // 프리릴리스(`-rc.1` 등)·비 semver 태그는 isNewer 가 false 라 UpToDate(무시).
    private fun evaluate(json: String): Pair<AppUpdateResult, String> {
        val tag = ToolSources.latestTag(json) ?: return AppUpdateResult.Failed(AppUpdateFailure.BadRelease) to "tag_name missing"
        return if (Versions.isNewer(tag, current)) {
            AppUpdateResult.NewVersion(tag, ToolSources.appReleasePage(json), UpdateAsset.parse(json)) to ""
        } else {
            AppUpdateResult.UpToDate to "current=$current"
        }
    }
}
