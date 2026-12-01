package io.github.gloriouslegacy.ytdownloader.ui.main

import org.junit.Test
import kotlin.test.assertEquals

// F7 로그 [복사]: 한도 안이면 그대로, 넘으면 마지막 쪽만 남기고 앞에 …
class LogCopyTest {
    @Test
    fun keepsTailWithEllipsisWhenOverLimit() {
        assertEquals("a\nb", logClipText(listOf("a", "b"), max = 3))
        assertEquals("…b\ncd", logClipText(listOf("a", "b", "cd"), max = 4))
        assertEquals(200_001, logClipText(listOf("x".repeat(300_000))).length)
    }
}
