package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Progress
import io.github.gloriouslegacy.ytdownloader.model.Stage
import java.util.Locale

/** yt-dlp 출력 한 줄의 해석 결과(F7). */
sealed interface LineInfo {
    /** `[download]  42.0% of … at … ETA …` 진행 줄 → 다운로드 중. */
    data class Download(
        val progress: Progress,
    ) : LineInfo

    /** 후처리 줄(`[Merger]`·`[ExtractAudio]`·`[Embed…]`·`[Metadata]`·`[Fixup…]` 등) → 변환 중. */
    data object Convert : LineInfo

    /** `[download] Downloading item 2 of 5` → 재생목록·채널 n/m. */
    data class Playlist(
        val n: Int,
        val m: Int,
    ) : LineInfo

    /** 진행과 무관한 줄(로그에만). */
    data object Unrelated : LineInfo
}

/** F7 진행 줄 해석과 표시 형식. 기본 `--newline` 출력의 `[download]` 줄 기준. 숫자 자릿수를 묶어 어떤 줄에도 예외를 내지 않는다. */
object ProgressParser {
    private const val MAX_PERCENT = 100.0
    private const val BYTES_PER_KIB = 1024
    private const val SECONDS_PER_MINUTE = 60
    private const val SECONDS_PER_HOUR = 3600
    private val percentRe = Regex("""^\[download]\s+(\d{1,3}(?:\.\d{1,3})?)%""")
    private val speedRe = Regex("""\bat\s+(\d{1,10}(?:\.\d{1,5})?)([KMGT]?i?B)/s""")
    private val etaRe = Regex("""\bETA\s+(\d{1,5}):(\d{2})(?::(\d{2}))?\b""")
    private val playlistRe = Regex("""^\[download]\s+Downloading (?:item|video) (\d{1,6}) of (\d{1,6})\b""")
    private val postprocessRe =
        Regex(
            """^\[(?:Merger|ExtractAudio|Embed\w*|Metadata|Fixup\w*|\w+Convertor|VideoRemuxer|""" +
                """ModifyChapters|SplitChapters|SponsorBlock|MoveFiles)]""",
        )
    private val unitBytes =
        mapOf(
            "B" to 1.0,
            "KiB" to 1024.0,
            "MiB" to 1024.0 * 1024,
            "GiB" to 1024.0 * 1024 * 1024,
            "TiB" to 1024.0 * 1024 * 1024 * 1024,
            "KB" to 1e3,
            "MB" to 1e6,
            "GB" to 1e9,
            "TB" to 1e12,
        )
    private val speedUnits = listOf("KB", "MB", "GB", "TB")

    fun parseLine(line: String): LineInfo {
        if (postprocessRe.containsMatchIn(line)) return LineInfo.Convert
        playlistRe.find(line)?.let { m ->
            val n = m.groupValues[1].toInt()
            val total = m.groupValues[2].toInt()
            return if (n in 1..total) LineInfo.Playlist(n, total) else LineInfo.Unrelated
        }
        val percent =
            percentRe
                .find(line)
                ?.groupValues
                ?.get(1)
                ?.toDouble()
        if (percent == null || percent > MAX_PERCENT) return LineInfo.Unrelated
        return LineInfo.Download(Progress(percent, parseSpeed(line), parseEta(line)))
    }

    /** 줄을 진행 상태에 반영한다. 새 재생목록 항목이 시작되면 진행 값은 불확정(null)으로 돌린다. */
    fun apply(
        state: ItemState.Running,
        line: String,
    ): ItemState.Running =
        when (val info = parseLine(line)) {
            is LineInfo.Download -> state.copy(progress = info.progress, stage = Stage.Downloading)
            LineInfo.Convert -> state.copy(stage = Stage.Converting)
            is LineInfo.Playlist -> state.copy(progress = null, stage = Stage.Downloading, n = info.n, m = info.m)
            LineInfo.Unrelated -> state
        }

    /** yt-dlp 종료 뒤 공용 폴더로 옮기는 동안 → 저장 중. */
    fun afterExit(state: ItemState.Running): ItemState.Running = state.copy(stage = Stage.Saving)

    /** 3250585 → `3.1MB/s`. KiB→KB 식으로 표시하고 KB 이상은 소수 1자리. */
    fun formatSpeed(bps: Long): String {
        if (bps < BYTES_PER_KIB) return "${bps}B/s"
        var value = bps.toDouble() / BYTES_PER_KIB
        var unit = 0
        while (value >= BYTES_PER_KIB && unit < speedUnits.lastIndex) {
            value /= BYTES_PER_KIB
            unit++
        }
        return String.format(Locale.ROOT, "%.1f%s/s", value, speedUnits[unit])
    }

    /** 1시간 미만 `m:ss`, 이상 `h:mm:ss`. */
    fun formatEta(sec: Long): String {
        val h = sec / SECONDS_PER_HOUR
        val m = sec % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
        val s = sec % SECONDS_PER_MINUTE
        return if (h > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.ROOT, "%d:%02d", m, s)
        }
    }

    private fun parseSpeed(line: String): Long? {
        val m = speedRe.find(line) ?: return null
        val mult = unitBytes[m.groupValues[2]] ?: return null
        return (m.groupValues[1].toDouble() * mult).toLong()
    }

    private fun parseEta(line: String): Long? {
        val (a, b, c) = etaRe.find(line)?.destructured ?: return null
        return if (c.isEmpty()) {
            a.toLong() * SECONDS_PER_MINUTE + b.toLong()
        } else {
            a.toLong() * SECONDS_PER_HOUR + b.toLong() * SECONDS_PER_MINUTE + c.toLong()
        }
    }
}
