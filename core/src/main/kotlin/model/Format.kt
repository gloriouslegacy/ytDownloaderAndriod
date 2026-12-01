package io.github.gloriouslegacy.ytdownloader.model

/** F3·F6 포맷 7종(V1). 새 포맷은 여기 + rules/YtDlpArgs + rules/Placement + strings.xml(ko/en). */
enum class Format {
    BEST,
    P1080,
    P720,
    P480,
    MP3,
    AUDIO,
    FLAC,
    ;

    /** 음원 포맷이면 자막 꺼짐 고정(F3), 저장 폴더 Music(F6). */
    val isAudio: Boolean get() = this == MP3 || this == AUDIO || this == FLAC
}
