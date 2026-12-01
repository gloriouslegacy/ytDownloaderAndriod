package io.github.gloriouslegacy.ytdownloader.platform

import android.util.Log
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger

private const val TAG = "ytd"
private val CONTROL_CHARS = Regex("[\\u0000-\\u001f\\u007f]")

/** 한 줄 `event key=value ...`. 키·값의 제어문자(줄바꿈 포함)는 `\xNN` 으로 바꿔 한 줄을 지키고 로그 위조를 막는다. */
internal fun formatLogLine(
    event: String,
    fields: Map<String, Any?>,
): String =
    buildString {
        append(event)
        fields.forEach { (k, v) -> append(' ').append(escapeControl(k)).append('=').append(escapeControl(v.toString())) }
    }

private fun escapeControl(s: String): String = CONTROL_CHARS.replace(s) { "\\x%02x".format(it.value[0].code) }

/** Logger(D10): 태그 `ytd`, 형식은 [formatLogLine]. */
internal class LogcatLogger : Logger {
    override fun log(
        level: LogLevel,
        event: String,
        fields: Map<String, Any?>,
    ) {
        Log.println(priority(level), TAG, formatLogLine(event, fields))
    }

    private fun priority(level: LogLevel): Int =
        when (level) {
            LogLevel.Debug -> Log.DEBUG
            LogLevel.Info -> Log.INFO
            LogLevel.Warn -> Log.WARN
            LogLevel.Error -> Log.ERROR
        }
}
