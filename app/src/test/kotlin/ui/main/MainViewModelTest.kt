package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.lifecycle.viewModelScope
import io.github.gloriouslegacy.ytdownloader.engine.Engine
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.model.ToolVersions
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.Paths
import io.github.gloriouslegacy.ytdownloader.port.Ports
import io.github.gloriouslegacy.ytdownloader.port.ToolPaths
import io.github.gloriouslegacy.ytdownloader.port.Tools
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import io.github.gloriouslegacy.ytdownloader.rules.Origin
import io.github.gloriouslegacy.ytdownloader.rules.UrlIntake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.Collections
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// F7 로그 [복사]·[지우기]: 줄이 있을 때만 활성, [지우기]는 엔진 명령 QueueInput.ClearLogs. T17.3: 추가 시트 경고·Added.
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    /** 모든 호출에 [result] 만 돌려주는 I/O 포트. */
    private inline fun <reified T> port(result: IoResult<Any> = IoResult.Err(IoError.Io, "test")): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ -> result } as T

    /** 도구만 준비되고 나머지 I/O 는 실패하는 엔진을 시작해 [block] 을 돌린다. events 는 로그 이벤트 이름. */
    private fun withEngine(block: suspend TestScope.(engine: Engine, logger: Logger, events: List<String>) -> Unit) =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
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
                val tools = port<Tools>(IoResult.Ok(ToolVersions(ToolId.entries.associateWith { "1" })))
                val ports = Ports(port(), tools, port(), port(), port(), port(), clock, logger)
                val io = StandardTestDispatcher(testScheduler)
                val engine = Engine(ports, Paths("files", "work", ToolPaths("ffmpeg", "qjs")), "1.0.0", backgroundScope, io)
                engine.start()
                advanceUntilIdle()
                block(engine, logger, events)
            } finally {
                Dispatchers.resetMain()
            }
        }

    @Test
    fun logButtonsEnabledOnlyWithLines() {
        assertFalse(logButtonsEnabled(emptyList()))
        assertTrue(logButtonsEnabled(listOf("── a ──")))
    }

    @Test
    fun clearLogSendsClearLogsCommand() =
        withEngine { engine, logger, events ->
            // 엔진 큐가 ClearLogs 를 받으면 logs.clear 를 남긴다(core QueueEngine).
            assertEquals(0, events.count { it == "logs.clear" })
            MainViewModel(engine, logger).onAction(MainAction.ClearLog)
            advanceUntilIdle()
            assertEquals(1, events.count { it == "logs.clear" })
        }

    // T17.3: 경고 없을 때만 Added, 남은 줄은 입력에, 시트를 다시 열면 경고 없음, [다시 큐에]의 경고는 들어오지 않음
    @Test
    fun addedOnlyWithoutWarnings() =
        withEngine { engine, logger, _ ->
            val vm = MainViewModel(engine, logger)
            val messages = mutableListOf<MainMessage>()
            backgroundScope.launch { vm.state.collect {} }
            backgroundScope.launch { vm.messages.collect { messages += it } }

            suspend fun add(text: String): Map<IntakeWarning, Int> {
                messages.clear()
                vm.onAction(MainAction.InputChanged(text))
                runCurrent()
                assertTrue(vm.state.value.canAdd, text)
                vm.onAction(MainAction.AddToQueue)
                runCurrent()
                return vm.state.value.warnings
            }
            runCurrent()
            assertEquals(emptyMap(), add("https://youtu.be/1\n\n https://youtu.be/2 \n"))
            assertEquals(listOf<MainMessage>(MainMessage.Added), messages)
            assertEquals("", vm.state.value.input)

            assertEquals(mapOf(IntakeWarning.NotUrl to 1), add("https://youtu.be/3\nhello"))
            assertEquals(emptyList(), messages)
            assertEquals("hello", vm.state.value.input)

            assertEquals(mapOf(IntakeWarning.Duplicate to 2), add("https://youtu.be/4\n".repeat(3)))
            assertEquals(emptyList(), messages)

            val tooMany = "hello\n" + "https://youtu.be/5\n".repeat(UrlIntake.MAX_LINES + 1)
            val expected =
                mapOf(IntakeWarning.NotUrl to 1, IntakeWarning.Duplicate to UrlIntake.MAX_LINES - 2, IntakeWarning.OverLimit to 2)
            assertEquals(expected, add(tooMany))
            assertEquals(emptyList(), messages)

            vm.onAction(MainAction.OpenAddSheet)
            engine.enqueue("hello", Origin.App)
            runCurrent()
            assertEquals(emptyMap(), vm.state.value.warnings)
            // resetMain 뒤에 Main 으로 재개되지 않게 VM 을 먼저 끝낸다.
            vm.viewModelScope.cancel()
            runCurrent()
        }

    // 버튼을 누른 직후 도구 교체가 먼저 시작돼 거부되면(F2) 글이 남고 Added 가 없어 시트가 열린 채다(F17).
    @Test
    fun rejectedAddKeepsInputAndSheet() =
        withEngine { engine, logger, _ ->
            val vm = MainViewModel(engine, logger)
            val messages = mutableListOf<MainMessage>()
            backgroundScope.launch { vm.state.collect {} }
            backgroundScope.launch { vm.messages.collect { messages += it } }
            val text = "https://youtu.be/1\nhttps://youtu.be/2"
            vm.onAction(MainAction.InputChanged(text))
            runCurrent()
            assertTrue(vm.state.value.canAdd)

            backgroundScope.launch { engine.resetTools() }
            vm.onAction(MainAction.AddToQueue)
            runCurrent()
            assertEquals(emptyList(), engine.queue.value.items)
            assertEquals(text, vm.state.value.input)
            assertEquals(emptyMap(), vm.state.value.warnings)
            assertEquals(emptyList(), messages)
            vm.viewModelScope.cancel()
            runCurrent()
        }
}
