package io.github.gloriouslegacy.ytdownloader.rules

import org.junit.Assert.assertEquals
import org.junit.Test

class LogBufferTest {
    // T7.3 로그 5,000줄 상한
    @Test
    fun keepsLatest5000Lines() {
        var lines = emptyList<String>()
        repeat(5_003) { lines = LogBuffer.append(lines, "line $it") }
        assertEquals(5_000, lines.size)
        assertEquals("line 3", lines.first())
        assertEquals("line 5002", lines.last())
    }

    // F7 한 줄 2,000자 상한
    @Test
    fun truncatesLineOver2000Chars() {
        val line = "a".repeat(2_000) + "b"
        assertEquals(listOf("a".repeat(2_000) + "…"), LogBuffer.append(emptyList(), line))
    }

    @Test
    fun keepsLineOfExactly2000Chars() {
        val line = "a".repeat(2_000)
        assertEquals(listOf(line), LogBuffer.append(emptyList(), line))
    }

    @Test
    fun snapshotIsNotChangedByLaterAppends() {
        val snapshot = LogBuffer.append(emptyList(), "a")
        LogBuffer.append(snapshot, "b")
        assertEquals(listOf("a"), snapshot)
    }
}
