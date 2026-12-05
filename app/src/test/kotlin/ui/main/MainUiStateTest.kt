package io.github.gloriouslegacy.ytdownloader.ui.main

import io.github.gloriouslegacy.ytdownloader.engine.AppUpdateResult
import io.github.gloriouslegacy.ytdownloader.engine.QueueView
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.Location
import io.github.gloriouslegacy.ytdownloader.model.Progress
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.model.Stage
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.model.ToolFailure
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.rules.ReleaseAsset
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// F3·F5·F7·F1·F10·F12 메인 화면 UiState 변환
class MainUiStateTest {
    private val options = ItemOptions(Format.MP3, Subs(false, "ko"), false, false, 5, false)
    private val loc = Location("Music/ytDownloader/a.mp3", "content://media/1")

    private fun item(
        id: Long,
        state: ItemState,
        title: String? = null,
    ) = QueueItem(ItemId(id), "https://youtu.be/$id", options, title, state, 1)

    private val running =
        ItemState.Running(Progress(42.0, 3_250_585, 37), Stage.Downloading, 2, 5)

    private val allKinds =
        listOf(
            item(1, running, "Lo-fi Mix"),
            item(2, ItemState.Waiting),
            item(3, ItemState.Done(false, loc)),
            item(4, ItemState.Done(true, loc)),
            item(5, ItemState.Skipped),
            item(6, ItemState.Failed(FailureReason.Unavailable("Video unavailable"), keepPartial = true)),
            item(7, ItemState.Waiting),
        )

    private fun state(
        items: List<QueueItem> = emptyList(),
        tools: ToolsState = ToolsState.Ready,
        inputs: MainInputs = MainInputs(),
        toolGate: Boolean = false,
        settings: Settings = Settings(),
    ) = MainUiState.from(QueueView(items, stopped = false, toolGate = toolGate), emptyList(), tools, settings, inputs)

    @Test
    fun summaryCountsWaitingRunningFailed() {
        assertEquals(QueueSummary(waiting = 2, running = 1, failed = 1), state(allKinds).summary)
        assertEquals(QueueSummary(0, 0, 0), state().summary)
    }

    @Test
    fun rowKindsCoverSixStates() {
        val rows = state(allKinds).rows
        assertEquals(
            listOf(
                RowKind.Running,
                RowKind.Waiting,
                RowKind.Done,
                RowKind.DoneExists,
                RowKind.Skipped,
                RowKind.Failed,
                RowKind.Waiting,
            ),
            rows.map { it.kind },
        )
        assertEquals("Lo-fi Mix", rows[0].title)
        assertEquals("https://youtu.be/2", rows[1].title)
        assertEquals(FailureReason.Unavailable("Video unavailable"), rows[5].reason)
        assertNull(rows[1].progress)
        assertTrue(rows.all { it.format == Format.MP3 })
    }

    @Test
    fun addButtonNeedsInputReadyToolsAndNoGate() {
        val text = MainInputs(urls = "https://youtu.be/abc")
        assertTrue(state(inputs = text).canAdd)
        assertFalse(state(inputs = MainInputs(urls = " \n ")).canAdd)
        assertFalse(state(inputs = text, tools = ToolsState.Preparing).canAdd)
        assertFalse(state(inputs = text, tools = ToolsState.NotReady).canAdd)
        assertFalse(state(inputs = text, tools = ToolsState.Failed(ToolFailure.NoSpace)).canAdd)
        assertFalse(state(inputs = text, tools = ToolsState.Updating).canAdd)
        assertFalse(state(inputs = text, toolGate = true).canAdd)
    }

    @Test
    fun progressStringsFromSpecExample() {
        val p = state(allKinds).rows[0].progress!!
        assertEquals(Stage.Downloading, p.stage)
        assertEquals("42%", p.percent)
        assertEquals("3.1MB/s", p.speed)
        assertEquals("0:37", p.eta)
        assertEquals("2/5", p.count)
        assertEquals(0.42f, p.fraction!!, 0.0001f)
    }

    @Test
    fun progressUnknownIsIndeterminateAndSingleHasNoCount() {
        val p = state(listOf(item(1, ItemState.Running(null, Stage.Converting, null, null)))).rows[0].progress!!
        assertEquals(RowProgress(Stage.Converting, null, null, null, null, null), p)
        val hour = state(listOf(item(1, ItemState.Running(Progress(5.5, null, 3_725), Stage.Downloading, null, null)))).rows[0].progress!!
        assertEquals("5%", hour.percent)
        assertEquals("1:02:05", hour.eta)
        assertNull(hour.speed)
    }

    @Test
    fun bannersInPriorityOrder() {
        val update = AppUpdateResult.NewVersion("v1.2.0", "https://github.com/x/releases/tag/v1.2.0")
        val off = MainInputs(notifEnabled = false)
        assertEquals(
            listOf(MainBanner.ToolsPreparing, MainBanner.AppUpdate("v1.2.0", update.url, apk = false), MainBanner.NotifOff),
            state(tools = ToolsState.Preparing, inputs = off.copy(appUpdate = update)).banners,
        )
        assertEquals(
            listOf(MainBanner.ToolsFailed(ToolFailure.NoSpace), MainBanner.NotifOff),
            state(tools = ToolsState.Failed(ToolFailure.NoSpace), inputs = off).banners,
        )
        assertEquals(listOf(MainBanner.ToolsReady), state(inputs = MainInputs(toolsReadyFlash = true)).banners)
        assertEquals(emptyList(), state(inputs = MainInputs(appUpdate = AppUpdateResult.UpToDate)).banners)
    }

    // F12 변경: 기기 ABI 에 맞는 APK asset 이 있으면 [APK 내려받기](그 URL), 없으면 [릴리스 페이지 열기]
    @Test
    fun appUpdateBannerPicksApkForDeviceAbi() {
        val page = "https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/tag/v1.2.0"
        val apkUrl = "https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/download/v1.2.0/ytDownloader_1.2.0_arm64-v8a.apk"
        val update = AppUpdateResult.NewVersion("v1.2.0", page, listOf(ReleaseAsset("ytDownloader_1.2.0_arm64-v8a.apk", apkUrl)))

        fun banner(abis: List<String>) = state(inputs = MainInputs(appUpdate = update, abis = abis)).banners.single()
        assertEquals(MainBanner.AppUpdate("v1.2.0", apkUrl, apk = true), banner(listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(MainBanner.AppUpdate("v1.2.0", page, apk = false), banner(listOf("armeabi-v7a")))
        assertEquals(MainBanner.AppUpdate("v1.2.0", page, apk = false), banner(listOf("fake-abi", "x86")))
        assertEquals(MainBanner.AppUpdate("v1.2.0", page, apk = false), banner(emptyList()))
    }

    @Test
    fun audioFormatDisablesSubsAndDraftsOverrideSettings() {
        val audio = state(settings = Settings(format = Format.FLAC, subsOn = true))
        assertFalse(audio.subsOn)
        assertFalse(audio.subsEnabled)
        val video = state(settings = Settings(format = Format.P720, subsOn = true, maxN = 7))
        assertTrue(video.subsOn)
        assertTrue(video.subsEnabled)
        assertEquals("7", video.maxN)
        assertEquals("abc", state(inputs = MainInputs(maxNDraft = "abc")).maxN)
    }
}
