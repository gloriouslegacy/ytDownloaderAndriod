package io.github.gloriouslegacy.ytdownloader.rules

/** 앱 semver(F12)·yt-dlp 날짜 버전 비교와 자동 확인 간격(F2). 순수 함수. */
object Versions {
    const val CHECK_INTERVAL_MS: Long = 24L * 60 * 60 * 1000

    // 정식 릴리스만. `-rc.1`·`+build` 등이 붙은 프리릴리스·비 semver 는 매치하지 않는다. 9자리 상한은 Int 넘침 방지.
    private val SEMVER = Regex("""^v?(\d{1,9})\.(\d{1,9})\.(\d{1,9})$""")
    private val YTDLP = Regex("""^(\d{4})\.(\d{2})\.(\d{2})(?:\.(\d{1,9}))?$""")

    /** latest 가 current 보다 새 정식 semver 면 true. 둘 중 하나라도 semver 정식 릴리스가 아니면 false(무시). */
    fun isNewer(
        latest: String,
        current: String,
    ): Boolean = newer(SEMVER, latest, current)

    /** yt-dlp 버전(YYYY.MM.DD[.N]) 비교. 형식이 아니면 false. */
    fun isNewerYtDlp(
        latest: String,
        current: String,
    ): Boolean = newer(YTDLP, latest, current)

    /** 마지막 확인(epoch ms) 뒤 24시간이 지났거나, 확인한 적이 없거나, 저장 시각이 미래(시계가 과거로 감)면 true. */
    fun dueForCheck(
        last: Long?,
        now: Long,
    ): Boolean = last == null || last > now || now - last >= CHECK_INTERVAL_MS

    private fun newer(
        pattern: Regex,
        latest: String,
        current: String,
    ): Boolean {
        val a = parts(pattern, latest) ?: return false
        val b = parts(pattern, current) ?: return false
        val diff = a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: a.size.compareTo(b.size)
        return diff > 0
    }

    private fun parts(
        pattern: Regex,
        text: String,
    ): List<Int>? =
        pattern
            .matchEntire(text)
            ?.groupValues
            ?.drop(1)
            ?.filter { it.isNotEmpty() }
            ?.map { it.toInt() }
}
