package io.github.gloriouslegacy.ytdownloader.fakes

import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.time.Duration
import java.time.Instant

/** 고정 시각 Clock. advance 로 테스트가 직접 진행한다(F2 24시간·F8 완료 시각). */
class FixedClock(
    var now: Instant = Instant.EPOCH,
) : Clock {
    override fun now(): Instant = now

    fun advance(by: Duration) {
        now += by
    }
}

/** 가상 시간 Clock: origin + 스케줄러의 가상 경과 ms(F7 알림 1초 제한을 delay·advanceTimeBy 로). */
class VirtualClock(
    private val scheduler: TestCoroutineScheduler,
    private val origin: Instant = Instant.EPOCH,
) : Clock {
    override fun now(): Instant = origin.plusMillis(scheduler.currentTime)
}

/** Logger 가짜: 받은 줄을 기록한다. */
class RecordingLogger : Logger {
    data class Entry(
        val level: LogLevel,
        val event: String,
        val fields: Map<String, Any?>,
    )

    val entries = mutableListOf<Entry>()

    override fun log(
        level: LogLevel,
        event: String,
        fields: Map<String, Any?>,
    ) {
        entries += Entry(level, event, fields)
    }

    fun events(): List<String> = entries.map { it.event }
}
