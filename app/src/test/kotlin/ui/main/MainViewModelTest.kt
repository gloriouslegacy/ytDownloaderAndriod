package io.github.gloriouslegacy.ytdownloader.ui.main

import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.Paths
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.Collections
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// F7 로그 [지우기]: 줄이 있을 때만 활성, 누르면 엔진 명령 QueueInput.ClearLogs.
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    /** 모든 I/O 포트는 실패 값만 돌려준다(엔진 시작 흐름은 실패 경로로 끝난다). */
    private inline fun <reified T> failingPort(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ ->
            IoResult.Err(IoError.Io, "test")
        } as T

    @Test
    fun clearButtonEnabledOnlyWithLines() {
        assertFalse(canClearLog(emptyList()))
        assertTrue(canClearLog(listOf("── a ──")))
    }

    @Test
    fun clearLogSendsClearLogsCommand() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                // 엔진 큐가 ClearLogs 를 받으면 logs.clear 를 남긴다(core QueueEngine).
                val events = Collections.synchronizedList(mutableListOf<String>())
                val logger =
                    object : Logger {
                        override fun log(
                            level: LogLevel,
                            event: String,
                            fields: Map<String, Any?>,
                        ) {
                            events += event
                        }
                    }
                val clock =
                    object : Clock {
                        override fun now(): Instant = Instant.EPOCH
                    }
                val ports = Ports(failingPort(), failingPort(), failingPort(), failingPort(), failingPort(), failingPort(), clock, logger)
                val io = StandardTestDispatcher(testScheduler)
                val engine = Engine(ports, Paths("files", "work", ToolPaths("ffmpeg", "qjs")), "1.0.0", backgroundScope, io)
                engine.start()
                advanceUntilIdle()
                assertEquals(0, events.count { it == "logs.clear" })

                MainViewModel(engine, logger).onAction(MainAction.ClearLog)
                advanceUntilIdle()
                assertEquals(1, events.count { it == "logs.clear" })
            } finally {
                Dispatchers.resetMain()
            }
        }
}
