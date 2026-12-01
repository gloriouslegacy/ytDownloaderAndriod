package io.github.gloriouslegacy.ytdownloader.service

import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

// F10 T10.3·D8: serviceNeeded 전이에만 서비스 시작·종료
@OptIn(ExperimentalCoroutinesApi::class)
class ServiceControllerTest {
    private class FakeStarter(
        private val failFirstStart: Boolean = false,
    ) : ServiceStarter {
        var starts = 0
        var stops = 0

        override fun start() {
            starts++
            check(!(failFirstStart && starts == 1)) { "fgs start not allowed" }
        }

        override fun stop() {
            stops++
        }
    }

    private object NoLog : Logger {
        override fun log(
            level: LogLevel,
            event: String,
            fields: Map<String, Any?>,
        ) = Unit
    }

    private fun TestScope.drive(
        starter: FakeStarter,
        values: List<Boolean>,
    ) {
        val needed = MutableStateFlow(false)
        ServiceController(needed, starter, NoLog).start(backgroundScope)
        runCurrent()
        for (value in values) {
            needed.value = value
            runCurrent()
        }
    }

    @Test
    fun startsOnceAndStopsOnceAcrossTransitions() =
        runTest {
            val starter = FakeStarter()
            drive(starter, listOf(true, true, false))
            assertEquals(1, starter.starts)
            assertEquals(1, starter.stops)
        }

    @Test
    fun failedStartKeepsWatching() =
        runTest {
            val starter = FakeStarter(failFirstStart = true)
            drive(starter, listOf(true, false, true))
            assertEquals(2, starter.starts)
            assertEquals(1, starter.stops)
        }
}
