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

    @Test
    fun snapshotIsNotChangedByLaterAppends() {
        val snapshot = LogBuffer.append(emptyList(), "a")
        LogBuffer.append(snapshot, "b")
        assertEquals(listOf("a"), snapshot)
    }
}
