package io.github.gloriouslegacy.ytdownloader.fakes

import io.github.gloriouslegacy.ytdownloader.port.Exit
import io.github.gloriouslegacy.ytdownloader.port.YtDlpRunner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 실행 1회의 대본(D7). lines 를 순서대로 onLine 에 넘기고 줄 앞마다 delayMs 만큼(가상 시간) 기다린다.
 * 끝나면 exit 를 낸다. hold=true 면 줄을 다 낸 뒤 cancel 이 올 때까지 멈춘다(진행 중 항목).
 * 취소되면 그 시점에 onCancel 을 낸다.
 */
data class Script(
    val lines: List<String> = emptyList(),
    val delayMs: Long = 0,
    val exit: Exit = Exit.Code(0),
    val hold: Boolean = false,
    val onCancel: Exit = Exit.Cancelled,
)

/** 마커 줄(download-pipeline D1 `YTD1 …`). json 은 yt-dlp `%(...)j` 출력 그대로. */
fun entryLine(json: String) = "YTD1 ENTRY $json"

fun fileLine(json: String) = "YTD1 FILE $json"

/** YtDlpRunner 가짜. run 마다 대본을 하나씩 꺼낸다. 호출은 calls·cancels·journal 에 기록한다. */
class FakeRunner(
    private val journal: MutableList<String> = mutableListOf(),
) : YtDlpRunner {
    data class Call(
        val args: List<String>,
        val runId: String,
    )

    private val scripts = ArrayDeque<Script>()
    private val cancelSignals = mutableMapOf<String, CompletableDeferred<Unit>>()
    val calls = mutableListOf<Call>()
    val cancels = mutableListOf<String>()

    fun enqueue(vararg script: Script) {
        scripts.addAll(script)
    }

    override suspend fun run(
        args: List<String>,
        runId: String,
        onLine: (String) -> Unit,
    ): Exit {
        calls += Call(args, runId)
        journal += "runner.run $runId"
        val script = scripts.removeFirstOrNull() ?: error("FakeRunner: no script for runId=$runId")
        val cancelled = signal(runId)
        for (line in script.lines) {
            if (withTimeoutOrNull(script.delayMs) { cancelled.await() } != null || cancelled.isCompleted) {
                return script.onCancel
            }
            onLine(line)
        }
        if (script.hold) cancelled.await()
        return if (cancelled.isCompleted) script.onCancel else script.exit
    }

    override suspend fun cancel(runId: String) {
        cancels += runId
        journal += "runner.cancel $runId"
        signal(runId).complete(Unit)
    }

    private fun signal(runId: String) = cancelSignals.getOrPut(runId) { CompletableDeferred() }
}
