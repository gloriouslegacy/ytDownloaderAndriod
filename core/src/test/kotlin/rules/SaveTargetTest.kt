package io.github.gloriouslegacy.ytdownloader.rules

import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.Subs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveTargetTest {
    private fun opts(
        format: Format,
        structured: Boolean = false,
    ) = ItemOptions(format, Subs(false, "ko"), thumbnail = false, structured = structured, maxN = 10, singleOnly = false)

    private val flat =
        RunMarker.Entry(
            type = "url",
            id = "v1",
            url = "https://www.youtube.com/watch?v=v1",
            title = "Track",
            uploader = "Guest",
            playlistTitle = "My List",
            playlistUploader = "Owner",
            playlistChannel = "Owner Ch",
        )

    private val single =
        RunMarker.Entry(id = "abc", title = "Lo-fi Mix", ext = "mp4", uploader = "Chill", channel = "Chill Ch") // P0: 단일 _type = null

    private val noFolder = SaveFolder(null, null)

    // T6.2 · F6 예시: Lo-fi Mix, 1080p → Movies/ytDownloader/Lo-fi Mix [1080p].mp4
    @Test
    fun singleVideoCandidateMatchesSpecExample() {
        val t = SaveTarget.candidates(single, opts(Format.P1080), SaveTarget.folder(single))
        assertEquals(listOf(Target("Movies/ytDownloader/", "Lo-fi Mix [1080p].mp4", "video/mp4")), t)
    }

    // T6.4 구조화: 재생목록 소유자 1폴더(F6 [변경 2026-12-01]) — 영상 업로더(Guest)가 아니라 Owner
    @Test
    fun playlistFolderUsesOwnerAndPlaylistTitle() {
        assertEquals(SaveFolder("Owner", "My List"), SaveTarget.folder(flat))
        val structured = opts(Format.MP3, structured = true)
        assertEquals("Music/ytDownloader/Owner/My List/", SaveTarget.relativePath(structured, SaveTarget.folder(flat)))
        assertEquals("Music/ytDownloader/", SaveTarget.relativePath(opts(Format.MP3), SaveTarget.folder(flat)))
    }

    @Test
    fun ownerFallsBackInOrderSkippingBlank() {
        assertEquals("Owner Ch", SaveTarget.folder(flat.copy(playlistUploader = " ")).owner)
        assertEquals("Guest", SaveTarget.folder(flat.copy(playlistUploader = null, playlistChannel = "")).owner)
        assertEquals("Chill Ch", SaveTarget.folder(single.copy(uploader = null)).owner)
        assertEquals(SaveFolder(null, null), SaveTarget.folder(RunMarker.Entry(playlistTitle = "")))
    }

    // P0 ⑦ 채널 루트 평면 항목: uploader·channel 없이 playlist_uploader·playlist_channel 만 온다
    @Test
    fun channelEntryOwnerFromPlaylistFieldsOnly() {
        val channel = RunMarker.Entry(type = "url", id = "v1", playlistTitle = "Videos", playlistUploader = "jawed", playlistChannel = "Ch")
        assertEquals(SaveFolder("jawed", "Videos"), SaveTarget.folder(channel))
        assertEquals("Ch", SaveTarget.folder(channel.copy(playlistUploader = null)).owner)
    }

    // T6.4 단일 영상(재생목록 아님)은 재생목록 단계 생략, 업로더 없으면 업로더 단계도 생략
    @Test
    fun structuredSingleVideoOmitsMissingSteps() {
        assertEquals("Movies/ytDownloader/Chill/", SaveTarget.relativePath(opts(Format.BEST, structured = true), SaveTarget.folder(single)))
        assertEquals("Movies/ytDownloader/", SaveTarget.relativePath(opts(Format.BEST, structured = true), noFolder))
    }

    // T6.7 판정 이름: 영상은 ENTRY ext(평면 항목은 mp4), MP3·FLAC 고정
    @Test
    fun candidateExtensionsByFormat() {
        fun names(
            e: RunMarker.Entry,
            f: Format,
        ) = SaveTarget.candidates(e, opts(f), noFolder).map { it.name }
        assertEquals(listOf("Track [720p].mp4"), names(flat, Format.P720))
        assertEquals(listOf("Lo-fi Mix [best].webm"), names(single.copy(ext = "webm"), Format.BEST))
        assertEquals(listOf("Lo-fi Mix [mp3].mp3"), names(single.copy(ext = "webm"), Format.MP3))
        assertEquals(listOf("Lo-fi Mix [flac].flac"), names(single.copy(ext = "m4a"), Format.FLAC))
    }

    // T6.7 AUDIO: 단일은 acodec 표(webm 원본이면 mka 도), 평면 항목·모르는 코덱은 후보 {opus, m4a, ogg, mp3, mka}
    @Test
    fun audioCandidates() {
        fun exts(
            acodec: String?,
            ext: String? = "mp4",
        ) = SaveTarget
            .candidates(single.copy(acodec = acodec, ext = ext), opts(Format.AUDIO), noFolder)
            .map { it.name.substringAfterLast('.') }
        assertEquals(listOf("opus"), exts("opus"))
        assertEquals(listOf("m4a"), exts("mp4a.40.2"))
        assertEquals(listOf("ogg"), exts("vorbis"))
        assertEquals(listOf("mp3"), exts("mp3"))
        assertEquals(listOf("flac"), exts("FLAC"))
        // F6 [변경 2026-12-01]: webm 원본 → -x 결과(opus, P0 실측) 또는 webm>mka remux 결과
        assertEquals(listOf("opus", "mka"), exts("opus", ext = "WEBM"))
        assertEquals(listOf("m4a"), exts("mp4a.40.2", ext = "m4a"))
        assertEquals(listOf("opus", "m4a", "ogg", "mp3", "mka"), exts(null))
        assertEquals(listOf("opus", "m4a", "ogg", "mp3", "mka"), exts("none", ext = "webm"))
        val flatAudio = SaveTarget.candidates(flat, opts(Format.AUDIO), noFolder)
        assertEquals(
            listOf("Track [audio].opus", "Track [audio].m4a", "Track [audio].ogg", "Track [audio].mp3", "Track [audio].mka"),
            flatAudio.map { it.name },
        )
        assertEquals(listOf("audio/ogg", "audio/mp4", "audio/ogg", "audio/mpeg", "audio/x-matroska"), flatAudio.map { it.mime })
    }

    // 제목 없음·빈 제목 → 영상 ID, 둘 다 없으면 판정 불가(빈 목록 = 받는다)
    @Test
    fun missingTitleFallsBackToIdThenNoCandidates() {
        assertEquals("abc [best].mp4", SaveTarget.candidates(single.copy(title = null), opts(Format.BEST), noFolder).single().name)
        assertEquals("abc [best].mp4", SaveTarget.candidates(single.copy(title = "  "), opts(Format.BEST), noFolder).single().name)
        assertTrue(SaveTarget.candidates(single.copy(title = null, id = ""), opts(Format.BEST), noFolder).isEmpty())
    }

    // T6.2 대체 문자는 FileNames 규칙 그대로 — 판정 이름과 저장 이름이 같다
    @Test
    fun fileTargetUsesSameNameAsCandidate() {
        val opts = opts(Format.P1080, structured = true)
        val folder = SaveTarget.folder(flat)
        val file = RunMarker.File(id = "v1", title = "AC/DC: Live", ext = "mp4", filepath = "/work/1/v1.mp4")
        val target = SaveTarget.target(file, opts, folder)
        assertEquals(Target("Movies/ytDownloader/Owner/My List/", "AC_DC_ Live [1080p].mp4", "video/mp4"), target)
        assertEquals(target, SaveTarget.candidates(flat.copy(title = "AC/DC: Live"), opts, folder).single())
    }

    @Test
    fun fileTargetFallbacks() {
        val o = opts(Format.AUDIO)
        assertEquals("v1 [audio].opus", SaveTarget.target(RunMarker.File(id = "v1", filepath = "/w/v1.opus"), o, noFolder)?.name)
        assertEquals("_ [audio].m4a", SaveTarget.target(RunMarker.File(ext = "m4a"), o, noFolder)?.name)
        assertEquals(
            Target("Music/ytDownloader/", "v1 [audio].mka", "audio/x-matroska"),
            SaveTarget.target(RunMarker.File(id = "v1", ext = "mka", filepath = "/w/v1.mka"), o, noFolder),
        )
        assertNull(SaveTarget.target(RunMarker.File(id = "v1", filepath = "/w.d/v1"), o, noFolder))
        assertNull(SaveTarget.target(RunMarker.File(id = "v1"), o, noFolder))
    }

    // T6.2 외부 메타 ext 검증(c4_r2): 소문자 [a-z0-9] 1~10자만 — 위반이면 후보는 기본 mp4, FILE 은 null(저장 실패)
    private val badExts = listOf("mp4/../../x", "../mp4", "a".repeat(4096), "", "mp4\u0000", "mp 4", "abcdefghijk")

    @Test
    fun candidateRejectsUnsafeEntryExt() {
        fun name(ext: String?) = SaveTarget.candidates(single.copy(ext = ext), opts(Format.BEST), noFolder).single().name
        badExts.forEach { assertEquals(it, "Lo-fi Mix [best].mp4", name(it)) }
        assertEquals("Lo-fi Mix [best].mp4", name("MP4"))
        assertEquals("Lo-fi Mix [best].abcdefghij", name("abcdefghij"))
    }

    @Test
    fun fileTargetRejectsUnsafeExt() {
        val o = opts(Format.BEST)
        badExts.forEach {
            assertNull(it, SaveTarget.target(RunMarker.File(id = "v1", ext = it), o, noFolder))
            assertNull(it, SaveTarget.target(RunMarker.File(id = "v1", filepath = "/w/v1.$it"), o, noFolder))
        }
        assertEquals("v1 [best].mp4", SaveTarget.target(RunMarker.File(id = "v1", ext = "MP4"), o, noFolder)?.name)
        val pathFallback = RunMarker.File(id = "v1", ext = "../x", filepath = "/w/v1.WEBM")
        assertEquals("v1 [best].webm", SaveTarget.target(pathFallback, o, noFolder)?.name)
    }

    // T6.7 재생목록 집계: 받은 것·건너뛴 것 합쳐 완료, 일부 실패 → Partial(failed, total=N)
    @Test
    fun playlistResult() {
        val rel = "Movies/ytDownloader/Owner/My List/"
        val loc = Location(rel, null)
        assertEquals(RunResult.Done(false, loc), SaveTarget.playlistResult(total = 3, saved = 2, skipped = 1, rel = rel))
        assertEquals(RunResult.Done(true, loc), SaveTarget.playlistResult(total = 3, saved = 0, skipped = 3, rel = rel))
        assertEquals(
            RunResult.Failed(FailureReason.Partial(2, 5), FailStage.Download),
            SaveTarget.playlistResult(total = 5, saved = 2, skipped = 1, rel = rel),
        )
        assertEquals(
            RunResult.Failed(FailureReason.Raw(SaveTarget.EMPTY_PLAYLIST), FailStage.Download),
            SaveTarget.playlistResult(total = 0, saved = 0, skipped = 0, rel = rel),
        )
    }
}
