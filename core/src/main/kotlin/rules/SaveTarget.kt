package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.Location

/** 공용 폴더 저장 위치 1개: MediaStore 상대 경로(끝 `/`)·파일명·mime. */
data class Target(
    val rel: String,
    val name: String,
    val mime: String,
)

/** 구조화 폴더 단계(F6). 재생목록이면 1차 실행 첫 ENTRY 에서 만들어 2차 실행 FILE 까지 들고 간다(D3). null = 단계 생략. */
data class SaveFolder(
    val owner: String?,
    val playlist: String?,
)

private val SAFE_EXT = Regex("[a-z0-9]{1,10}")

/** 외부 메타 확장자 정규화: 소문자, `[a-z0-9]` 1~10자만. 위반이면 null(경로 조각·NUL·과대 길이가 파일명에 들어가지 않게). */
private fun safeExt(raw: String?): String? = raw?.lowercase()?.takeIf(SAFE_EXT::matches)

/** D2·D3 저장 대상 규칙: 마커 + 항목 옵션 → 최종 이름·폴더·mime, "이미 있음" 후보, 재생목록 결과. */
object SaveTarget {
    /** 재생목록 평면 항목처럼 코덱을 모를 때 AUDIO(원본) 판정 후보(D2). */
    val AUDIO_CANDIDATES = listOf("opus", "m4a", "ogg", "mp3", "mka")

    /** `-x` 원본 추출의 코덱(접두) → 확장자(D2 [추정 yt-dlp 'best' 동작]). */
    private val audioExts = listOf("opus" to "opus", "mp4a" to "m4a", "vorbis" to "ogg", "mp3" to "mp3", "flac" to "flac")

    /** 빈 재생목록 사유(D1 — 새 FailureReason 하위형을 만들지 않는다). */
    const val EMPTY_PLAYLIST = "playlist is empty"

    /** 업로더 = 재생목록 소유자 우선(F6 [변경 2026-12-01]), 비었으면 다음 값. 재생목록 = `playlist_title`. */
    fun folder(entry: RunMarker.Entry): SaveFolder =
        SaveFolder(
            owner =
                listOf(entry.playlistUploader, entry.playlistChannel, entry.uploader, entry.channel)
                    .firstNotNullOfOrNull { it.orNull() },
            playlist = entry.playlistTitle.orNull(),
        )

    fun relativePath(
        options: ItemOptions,
        folder: SaveFolder,
    ): String = Placement.relativePath(options.format, options.structured, folder.owner, folder.playlist)

    /**
     * 다운로드 전 "이미 있음" 판정에 쓸 이름들 — 하나라도 있으면 있음.
     * 제목·ID 가 모두 없으면 빈 목록(판정 불가 → 받는다).
     */
    fun candidates(
        entry: RunMarker.Entry,
        options: ItemOptions,
        folder: SaveFolder,
    ): List<Target> {
        val stem = stem(entry.title, entry.id) ?: return emptyList()
        return expectedExts(options.format, entry).map { target(stem, it, options, folder) }
    }

    /**
     * 완성 파일(FILE 마커)의 저장 대상. 확장자를 알 수 없거나 [safeExt] 위반이면 null(엔진이 저장 실패로 처리).
     * 제목·ID 가 모두 없으면 `_`.
     */
    fun target(
        file: RunMarker.File,
        options: ItemOptions,
        folder: SaveFolder,
    ): Target? {
        val pathExt = file.filepath?.substringAfterLast('/')?.substringAfterLast('.', "")
        val ext = safeExt(file.ext) ?: safeExt(pathExt) ?: return null
        return target(stem(file.title, file.id) ?: "_", ext, options, folder)
    }

    /** 재생목록 결과(D1 #6): 받지도 건너뛰지도 못한 것은 모두 실패로 센다. 실패 0 이면 완료(받은 0개 = 이미 있음). */
    fun playlistResult(
        total: Int,
        saved: Int,
        skipped: Int,
        rel: String,
    ): RunResult {
        if (total == 0) return RunResult.Failed(FailureReason.Raw(EMPTY_PLAYLIST), FailStage.Download)
        val failed = (total - saved - skipped).coerceAtLeast(0)
        return if (failed > 0) {
            RunResult.Failed(FailureReason.Partial(failed, total), FailStage.Download)
        } else {
            RunResult.Done(alreadyExists = saved == 0, location = Location(rel, null))
        }
    }

    /**
     * 영상은 형식 선택 뒤 ENTRY 의 ext(평면 항목이면 없음 → mp4), MP3·FLAC 은 고정, AUDIO 는 코덱 표 또는 후보.
     * AUDIO 원본이 webm 이면 `-x` 결과(P0 실측 opus)와 `webm>mka` remux 결과 mka 를 둘 다 후보로(F6 [변경 2026-12-01]).
     */
    private fun expectedExts(
        format: Format,
        entry: RunMarker.Entry,
    ): List<String> =
        when (format) {
            Format.MP3 -> listOf("mp3")
            Format.FLAC -> listOf("flac")
            Format.AUDIO ->
                audioExt(entry.acodec)?.let { if (safeExt(entry.ext) == "webm") listOf(it, "mka") else listOf(it) } ?: AUDIO_CANDIDATES
            Format.BEST, Format.P1080, Format.P720, Format.P480 -> listOf(safeExt(entry.ext) ?: "mp4")
        }

    private fun audioExt(acodec: String?): String? =
        acodec?.lowercase()?.let { c -> audioExts.firstOrNull { c.startsWith(it.first) }?.second }

    /** 파일명 제목 자리: 제목, 없으면 영상 ID. */
    private fun stem(
        title: String?,
        id: String?,
    ): String? = title.orNull() ?: id.orNull()

    private fun target(
        stem: String,
        ext: String,
        options: ItemOptions,
        folder: SaveFolder,
    ): Target = Target(relativePath(options, folder), FileNames.fileName(stem, options.format, ext), Placement.mime(options.format, ext))

    private fun String?.orNull(): String? = this?.takeIf { it.isNotBlank() }
}
