package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths

/** yt-dlp 실행 종류(ADR 0003 D1·D2). */
sealed interface RunMode {
    /** 1차: 단일 영상이면 본 다운로드, 재생목록이면 평면 목록만(`--flat-playlist`). */
    data class Probe(
        val url: String,
    ) : RunMode

    /** 2차(재생목록만): 평면 목록 중 공용 폴더에 없는 항목 URL 들을 한 번에, 일부 실패에도 계속(`-i`). */
    data class Entries(
        val urls: List<String>,
    ) : RunMode
}

/** F6 yt-dlp 인자 표(V1·V2). 셸 문자열이 아니라 리스트, `--ignore-config` 항상, URL 앞 `--`. */
object YtDlpArgs {
    /** 작업 폴더 아래 `.part` 등 임시 파일 폴더(`-P temp:`). 완성 파일은 작업 폴더 바로 아래(`-P home:`). */
    const val TEMP_SUBDIR = "tmp"

    /** 작업 파일 이름은 영상 ID 기준(D3). 최종 이름은 엔진이 `FileNames` 로 다시 만든다. */
    const val OUTPUT_TEMPLATE = "%(id).100B.%(ext)s"

    /** 로그에서 값(다음 인자)을 가릴 플래그. 비어 있음 — 쿠키 도입 시 채운다(D10). */
    private val SECRET_FLAGS: Set<String> = emptySet()

    private const val HEIGHT_1080 = 1080
    private const val HEIGHT_720 = 720
    private const val HEIGHT_480 = 480

    fun build(
        mode: RunMode,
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
            when (mode) {
                is RunMode.Probe -> {
                    addAll(listOf("--flat-playlist", "--playlist-end", options.maxN.toString()))
                    if (options.singleOnly) add("--no-playlist")
                }
                is RunMode.Entries -> addAll(listOf("--no-playlist", "-i"))
            }
            addAll(RunMarkers.printArgs())
            addAll(listOf("-o", OUTPUT_TEMPLATE))
            add("--")
            when (mode) {
                is RunMode.Probe -> add(mode.url)
                is RunMode.Entries -> addAll(mode.urls)
            }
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
            // F6 [변경 2026-12-01]: Music 컬렉션이 webm 을 거부(spike S7) → webm 결과만 재인코딩 없이 mka 로.
            // yt-dlp `--remux-video` 는 `원본>대상` 규칙, 규칙에 없는 확장자는 건너뛰고 -x 뒤에 돈다
            // [추정 yt-dlp README·FFmpegVideoRemuxerPP, 오디오 전용 파일 적용은 에뮬레이터 확인 필요].
            Format.AUDIO -> listOf("-f", "ba/b", "-x", "--remux-video", "webm>mka")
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
