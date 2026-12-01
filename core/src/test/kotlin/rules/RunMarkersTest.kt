package io.github.gloriouslegacy.ytdownloader.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RunMarkersTest {
    private val nul = '\u0000'

    // 형식 고정: 바뀌면 #P0 스모크 결과와 함께 이 기대값을 고친다
    @Test
    fun printArgsUseVideoAndAfterMoveTemplates() {
        val entryFields =
            "_type,id,url,title,ext,acodec,uploader,channel,playlist_title,playlist_uploader,playlist_channel,playlist_index,n_entries"
        assertEquals(
            listOf(
                "--no-quiet",
                "--print",
                "video:YTD1 ENTRY %(.{$entryFields})j",
                "--print",
                "after_move:YTD1 FILE %(.{id,title,ext,filepath,uploader,channel})j",
            ),
            RunMarkers.printArgs(),
        )
    }

    @Test
    fun flatPlaylistEntry() {
        val line =
            """YTD1 ENTRY {"_type": "url", "id": "a1", "url": "https://www.youtube.com/watch?v=a1", "title": "First", """ +
                """"playlist_title": "Mix", "playlist_uploader": "Owner", "playlist_channel": null, "playlist_index": 1, "n_entries": 3}"""
        val expected =
            RunMarker.Entry(
                type = "url",
                id = "a1",
                url = "https://www.youtube.com/watch?v=a1",
                title = "First",
                playlistTitle = "Mix",
                playlistUploader = "Owner",
                playlistIndex = 1,
                nEntries = 3,
            )
        assertEquals(expected, RunMarkers.parse(line))
    }

    // P0 실측: 단일 영상 ENTRY 의 _type 은 null("video" 아님)
    @Test
    fun singleVideoEntryIgnoresUnknownKeys() {
        val line =
            """YTD1 ENTRY {"_type":null,"id":"abc","title":"Lo-fi \"Mix\"\nnext","ext":"mp4","acodec":"opus",""" +
                """"uploader":"Up","channel":"Ch","extra":{"x":[1,2]}}"""
        val expected =
            RunMarker.Entry(
                type = null,
                id = "abc",
                title = "Lo-fi \"Mix\"\nnext",
                ext = "mp4",
                acodec = "opus",
                uploader = "Up",
                channel = "Ch",
            )
        assertEquals(expected, RunMarkers.parse(line))
    }

    @Test
    fun fileMarker() {
        val line = """YTD1 FILE {"id":"abc","title":"Lo-fi","ext":"mp3","filepath":"/w/1/abc.mp3","uploader":"Up","channel":null}"""
        assertEquals(
            RunMarker.File(id = "abc", title = "Lo-fi", ext = "mp3", filepath = "/w/1/abc.mp3", uploader = "Up"),
            RunMarkers.parse(line),
        )
        assertEquals(RunMarker.File(), RunMarkers.parse("YTD1 FILE {}"))
    }

    @Test
    fun brokenOrForeignLinesAreIgnored() {
        val lines =
            listOf(
                "",
                "[download]  10.0% of 5.00MiB at 1.00MiB/s ETA 00:04",
                "YTD1 ENTRY",
                "YTD1 ENTRY ",
                "YTD1 ENTRY {\"id\":\"abc\"",
                "YTD1 ENTRY \"NA\"",
                "YTD1 ENTRY [1,2]",
                "YTD1 ENTRY NA",
                "YTD1 ENTRY {\"id\":\"abc\"} trailing",
                "YTD1 ENTRY {\"playlist_index\":\"one\"}",
                "YTD1 FILE {\"filepath\":{\"a\":1}}",
                "YTD1 OTHER {}",
                "YTD1  ENTRY {}",
                "ytd1 ENTRY {}",
                " YTD1 ENTRY {}",
                "[info] YTD1 FILE {}",
            )
        for (l in lines) assertNull(l, RunMarkers.parse(l))
    }

    @Test
    fun hugeLinesAreIgnoredWithoutFailing() {
        val mb = 1024 * 1024
        assertNull(RunMarkers.parse("x".repeat(mb)))
        assertNull(RunMarkers.parse("YTD1 ENTRY {\"title\":\"" + "a".repeat(mb) + "\"}"))
        assertNull(RunMarkers.parse("YTD1 ENTRY {\"title\":\"" + "a".repeat(mb)))

        val head = "YTD1 ENTRY {\"title\":\""
        val longest = "a".repeat(RunMarkers.MAX_LINE_CHARS - head.length - 2)
        assertEquals(RunMarker.Entry(title = longest), RunMarkers.parse("$head$longest\"}"))
    }

    @Test
    fun nulCharacters() {
        // JSON 이스케이프된 NUL 은 값으로 그대로 넘긴다(파일명 치환은 FileNames 가 한다)
        assertEquals(RunMarker.Entry(title = "a${nul}b"), RunMarkers.parse("YTD1 ENTRY {\"title\":\"a\\u0000b\"}"))
        // 줄 앞이나 머리 안의 NUL 은 마커가 아니다
        assertNull(RunMarkers.parse("${nul}YTD1 ENTRY {}"))
        assertNull(RunMarkers.parse("YTD1${nul}ENTRY {}"))
        // JSON 밖(구조 자리)의 날 NUL 은 깨진 JSON
        assertNull(RunMarkers.parse("YTD1 FILE {${nul}\"id\":\"a\"}"))
    }
}
