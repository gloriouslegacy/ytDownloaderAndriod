package io.github.gloriouslegacy.ytdownloader.service

import org.junit.Test
import kotlin.test.assertEquals

// F10·D8: startForegroundService 로 온 START 만 startForeground, startService 로 온 SHUTDOWN·STOP 은 부르지 않는다
class StartActionTest {
    @Test
    fun onlyStartEntersForegroundAndStopDoesNotOverwriteProgress() {
        val cases =
            mapOf(
                (DownloadService.ACTION_START to false) to StartPlan(startForeground = true),
                (DownloadService.ACTION_SHUTDOWN to false) to StartPlan(stopSelf = true),
                (DownloadService.ACTION_SHUTDOWN to true) to StartPlan(removeForeground = true, stopSelf = true),
                (DownloadService.ACTION_STOP to false) to StartPlan(stopAll = true, stopSelf = true),
                (DownloadService.ACTION_STOP to true) to StartPlan(stopAll = true),
            )
        for ((input, expected) in cases) {
            assertEquals(expected, startAction(input.first, input.second), "$input")
        }
    }
}
