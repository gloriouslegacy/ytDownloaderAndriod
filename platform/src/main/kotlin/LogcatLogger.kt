package io.github.gloriouslegacy.ytdownloader

import android.util.Log
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger

private const val TAG = "ytd"

/** Logger(D10): 태그 `ytd`, 한 줄 `event key=value ...`. 값 안 줄바꿈은 `\n` 으로 바꿔 한 줄을 지킨다. */
internal class LogcatLogger : Logger {
    override fun log(
        level: LogLevel,
        event: String,
        fields: Map<String, Any?>,
    ) {
        val line =
            buildString {
                append(event)
                fields.forEach { (k, v) -> append(' ').append(k).append('=').append(v.toString().replace("\n", "\\n")) }
            }
        Log.println(priority(level), TAG, line)
    }

    private fun priority(level: LogLevel): Int =
        when (level) {
            LogLevel.Debug -> Log.DEBUG
            LogLevel.Info -> Log.INFO
            LogLevel.Warn -> Log.WARN
            LogLevel.Error -> Log.ERROR
        }
}
