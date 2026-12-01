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
        val calls = mutableListOf<String>()

        override fun send(action: String) {
            calls += action
            check(!(failFirstStart && calls.size == 1)) { "fgs start not allowed" }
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
            assertEquals(listOf(START, SHUTDOWN), starter.calls)
        }

    // 리뷰 결함: 시작 직후 false 에 stopService 가 onStartCommand 보다 먼저 오면 startForeground 미호출 크래시(API 31+)
    // → 종료도 액션 Intent 로 보내 서비스가 startForeground 뒤 끝낸다
    @Test
    fun stopBeforeStartCommandStillStartsForeground() =
        runTest {
            val starter = FakeStarter()
            drive(starter, listOf(true, false))
            assertEquals(listOf(START, SHUTDOWN), starter.calls)
        }

    // 시작 실패한 서비스에는 종료를 보내지 않는다(새로 띄우지 않게)
    @Test
    fun failedStartKeepsWatching() =
        runTest {
            val starter = FakeStarter(failFirstStart = true)
            drive(starter, listOf(true, false, true, false))
            assertEquals(listOf(START, START, SHUTDOWN), starter.calls)
        }

    private companion object {
        const val START = DownloadService.ACTION_START
        const val SHUTDOWN = DownloadService.ACTION_SHUTDOWN
    }
}
