package io.github.gloriouslegacy.ytdownloader.platform

import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import org.junit.Assert.assertEquals
import org.junit.Test

class LevelFilterLoggerTest {
    private class Recording : Logger {
        val seen = mutableListOf<Pair<LogLevel, String>>()

        override fun log(
            level: LogLevel,
            event: String,
            fields: Map<String, Any?>,
        ) {
            seen += level to event
        }
    }

    private fun logAll(min: LogLevel): List<Pair<LogLevel, String>> {
        val fake = Recording()
        val logger = LevelFilterLogger(min, fake)
        LogLevel.entries.forEach { logger.log(it, "e_${it.name}", mapOf("k" to 1)) }
        return fake.seen
    }

    /** T14.4: 최저 레벨 Info(릴리스)면 Debug 만 버리고 나머지는 그대로 넘긴다. */
    @Test
    fun infoMinimumDropsDebugOnly() {
        assertEquals(
            listOf(LogLevel.Info to "e_Info", LogLevel.Warn to "e_Warn", LogLevel.Error to "e_Error"),
            logAll(LogLevel.Info),
        )
    }

    /** 디버그 빌드(최저 Debug)는 모든 레벨을 넘긴다(F14 불변). */
    @Test
    fun debugMinimumPassesAll() {
        assertEquals(LogLevel.entries.map { it to "e_${it.name}" }, logAll(LogLevel.Debug))
    }
}
