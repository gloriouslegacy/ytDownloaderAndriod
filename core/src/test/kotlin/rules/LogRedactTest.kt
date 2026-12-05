package io.github.gloriouslegacy.ytdownloader.rules

import org.junit.Assert.assertEquals
import org.junit.Test

class LogRedactTest {
    // T14.1 경로 가림: 폴더·확장자 유지, 점 여럿, 확장자 없음, 폴더 없음, 빈 값
    @Test
    fun t14_1_pathHidesFileNameOnly() {
        val cases =
            listOf(
                "/data/user/0/app/no_backup/work/12/My Title.mp4" to "/data/user/0/app/no_backup/work/12/***.mp4",
                "/work/12/Title.f137.mp4.part" to "/work/12/***.part",
                "Title.f137.mp4.part" to "***.part",
                "/work/12/noext" to "/work/12/***",
                "Title.mp4" to "***.mp4",
                "noext" to "***",
                "" to "",
                "/work/12/" to "/work/12/",
            )
        assertEquals(cases.map { it.second }, cases.map { LogRedact.path(it.first) })
    }
}
