package io.github.gloriouslegacy.ytdownloader.fakes

import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.port.Http
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.Tools

/** Tools 가짜: 결과 상태 표. 테스트가 결과 칸을 바꾸고 호출 횟수·staged 경로를 단언한다. */
class FakeTools(
    var prepareResult: IoResult<ToolVersions> = IoResult.Ok(ToolVersions(emptyMap())),
    var versionsResult: IoResult<ToolVersions> = prepareResult,
    var installResult: IoResult<String> = IoResult.Ok(""),
    var resetResult: IoResult<Unit> = IoResult.Ok(Unit),
    var sha256Result: IoResult<String> = IoResult.Ok(""),
    /** 파일 유무. 없는 파일의 sha256 은 Err(NotFound)(LibraryTools 처럼). */
    private val exists: (String) -> Boolean = { true },
) : Tools {
    var prepareCount = 0
        private set
    var resetCount = 0
        private set
    val installed = mutableListOf<String>()

    override suspend fun prepare(): IoResult<ToolVersions> = prepareResult.also { prepareCount++ }

    override suspend fun versions(): IoResult<ToolVersions> = versionsResult

    override suspend fun installYtDlp(staged: String): IoResult<String> = installResult.also { installed += staged }

    override suspend fun sha256(path: String): IoResult<String> = if (exists(path)) sha256Result else IoResult.Err(IoError.NotFound, path)

    override suspend fun reset(): IoResult<Unit> = resetResult.also { resetCount++ }
}

/** Http 가짜: url → 응답 표. 표에 없는 url 은 Err(HttpStatus, "404"). getJson·getText 는 requests 에 기록. */
class FakeHttp(
    val json: MutableMap<String, IoResult<String>> = mutableMapOf(),
    val files: MutableMap<String, IoResult<Long>> = mutableMapOf(),
    val text: MutableMap<String, IoResult<String>> = mutableMapOf(),
) : Http {
    val requests = mutableListOf<String>()
    val downloads = mutableListOf<Pair<String, String>>()

    override suspend fun getJson(url: String): IoResult<String> {
        requests += url
        return json[url] ?: NOT_FOUND
    }

    override suspend fun getText(
        url: String,
        maxBytes: Int,
    ): IoResult<String> {
        requests += url
        return text[url] ?: NOT_FOUND
    }

    override suspend fun download(
        url: String,
        dest: String,
    ): IoResult<Long> {
        downloads += url to dest
        return files[url] ?: NOT_FOUND
    }

    private companion object {
        val NOT_FOUND = IoResult.Err(IoError.HttpStatus, "404")
    }
}
