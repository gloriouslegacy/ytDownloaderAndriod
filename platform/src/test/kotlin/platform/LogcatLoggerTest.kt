package io.github.gloriouslegacy.ytdownloader.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class LogcatLoggerTest {
    @Test
    fun formatsEventAndFieldsInOrder() {
        assertEquals("save item=7 ok=true v=null", formatLogLine("save", linkedMapOf("item" to 7, "ok" to true, "v" to null)))
    }

    @Test
    fun escapesControlCharsInKeysAndValues() {
        val line = formatLogLine("e", mapOf("a\nb" to "x\r\ny\u0000z\u007f\t"))
        assertEquals("e a\\x0ab=x\\x0d\\x0ay\\x00z\\x7f\\x09", line)
    }
}
