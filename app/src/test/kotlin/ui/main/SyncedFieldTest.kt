package io.github.gloriouslegacy.ytdownloader.ui.main

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// F3 입력 칸: 늦게 돌아온 내 옛 값은 칸을 되돌리지 않고, 보낸 적 없는 외부 값만 반영한다
class SyncedFieldTest {
    @Test
    fun lateEchoIsIgnoredAndExternalValueIsAdopted() {
        var sync = SyncedField().sent("a").sent("ab").sent("abc")

        // 칸은 "abc" 인데 "a" 가 늦게 도착 → echo, 무시
        val (afterA, adoptA) = sync.receive("a", "abc")
        assertFalse(adoptA)
        sync = afterA
        assertEquals(listOf("ab", "abc"), sync.pending)

        // 마지막 보낸 값 도착 → 목록 비움
        val (afterAbc, adoptAbc) = sync.receive("abc", "abc")
        assertFalse(adoptAbc)
        sync = afterAbc
        assertEquals(emptyList(), sync.pending)

        // 보낸 적 없는 값(붙여넣기·남은 줄) → 반영, 칸과 같으면 반영하지 않음
        assertTrue(sync.receive("abc\nhttps://youtu.be/x", "abc").second)
        assertFalse(sync.receive("abc", "abc").second)
    }
}
