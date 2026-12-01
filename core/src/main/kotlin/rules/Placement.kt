package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.Format

/** F6 공용 폴더 위치(영상 Movies, 음원 Music)·구조화 경로·mime. 경로는 MediaStore 상대 경로(끝 `/`). */
object Placement {
    const val APP_FOLDER = "ytDownloader"

    fun baseDir(format: Format): String = (if (format.isAudio) "Music" else "Movies") + "/$APP_FOLDER/"

    /** 구조화 폴더(켬)면 `업로더/재생목록/`. null 인 단계(재생목록 아님 등)는 생략. */
    fun relativePath(
        format: Format,
        structured: Boolean,
        uploader: String?,
        playlist: String?,
    ): String {
        if (!structured) return baseDir(format)
        return baseDir(format) + listOfNotNull(uploader, playlist).joinToString("") { FileNames.folderName(it) + "/" }
    }

    fun mime(
        format: Format,
        ext: String,
    ): String =
        when (ext.lowercase()) {
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "flac" -> "audio/flac"
            "opus", "ogg" -> "audio/ogg"
            "mka" -> "audio/x-matroska"
            "webm" -> if (format.isAudio) "audio/webm" else "video/webm"
            else -> if (format.isAudio) "audio/*" else "video/*"
        }
}
