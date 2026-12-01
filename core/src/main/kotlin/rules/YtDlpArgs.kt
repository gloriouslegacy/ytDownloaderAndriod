package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths

/** F6 yt-dlp 인자 표(V1·V2). 셸 문자열이 아니라 리스트, `--ignore-config` 항상, URL 앞 `--`. */
object YtDlpArgs {
    /** 작업 폴더 아래 `.part` 등 임시 파일 폴더(`-P temp:`). 완성 파일은 작업 폴더 바로 아래(`-P home:`). */
    const val TEMP_SUBDIR = "tmp"

    /** 로그에서 값(다음 인자)을 가릴 플래그. 비어 있음 — 쿠키 도입 시 채운다(D10). */
    private val SECRET_FLAGS: Set<String> = emptySet()

    private const val HEIGHT_1080 = 1080
    private const val HEIGHT_720 = 720
    private const val HEIGHT_480 = 480

    fun build(
        url: String,
        options: ItemOptions,
        tools: ToolPaths,
        workDir: String,
    ): List<String> =
        buildList {
            val f = options.format
            addAll(listOf("--ignore-config", "--newline"))
            addAll(listOf("--js-runtimes", "quickjs:${tools.quickJs}", "--ffmpeg-location", tools.ffmpeg))
            addAll(listOf("-P", "home:$workDir", "-P", "temp:$workDir/$TEMP_SUBDIR"))
            addAll(formatArgs(f))
            // mp3 는 formatArgs 가 커버를 항상 넣는다. 나머지는 썸네일 켬일 때 커버 내장.
            if (options.thumbnail && f != Format.MP3) add("--embed-thumbnail")
            if (options.subs.on && !f.isAudio) {
                addAll(listOf("--write-subs", "--write-auto-subs", "--sub-langs", options.subs.lang, "--embed-subs"))
            }
            addAll(listOf("--playlist-end", options.maxN.toString()))
            if (options.singleOnly) add("--no-playlist")
            addAll(listOf("-o", "%(title).${FileNames.titleByteBudget(f)}B [${FileNames.quality(f)}].%(ext)s"))
            addAll(listOf("--", url))
        }

    fun maskForLog(args: List<String>): List<String> = args.mapIndexed { i, a -> if (i > 0 && args[i - 1] in SECRET_FLAGS) "***" else a }

    private fun formatArgs(format: Format): List<String> =
        when (format) {
            Format.BEST -> listOf("-f", "bv*+ba/b", "--merge-output-format", "mp4")
            Format.P1080 -> heightArgs(HEIGHT_1080)
            Format.P720 -> heightArgs(HEIGHT_720)
            Format.P480 -> heightArgs(HEIGHT_480)
            Format.MP3 ->
                listOf(
                    "-f",
                    "ba/b",
                    "-x",
                    "--audio-format",
                    "mp3",
                    "--audio-quality",
                    "0",
                    "--embed-thumbnail",
                    "--embed-metadata",
                )
            Format.AUDIO -> listOf("-f", "ba/b", "-x")
            Format.FLAC -> listOf("-f", "ba/b", "-x", "--audio-format", "flac")
        }

    private fun heightArgs(h: Int): List<String> =
        listOf(
            "-f",
            "bv*[height<=$h][vcodec^=avc1]+ba[acodec^=mp4a]/bv*[height<=$h]+ba/b[height<=$h]",
            "--merge-output-format",
            "mp4",
        )
}
