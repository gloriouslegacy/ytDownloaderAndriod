package io.github.gloriouslegacy.ytdownloader.ui.main

import io.github.gloriouslegacy.ytdownloader.R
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
import io.github.gloriouslegacy.ytdownloader.ui.TextRes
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
                RowKind.Waiting,
                RowKind.Skipped,
                RowKind.Failed,
                RowKind.Done,
                RowKind.DoneExists,
            ),
            rows.map { it.kind },
        )
        assertEquals("Lo-fi Mix", rows[0].title)
        assertEquals("https://youtu.be/2", rows[1].title)
        assertEquals(FailureReason.Unavailable("Video unavailable"), rows[4].reason)
        assertNull(rows[1].progress)
        assertTrue(rows.all { it.format == Format.MP3 })
    }

    // T17.1: 받는 중 → 대기 → 실패·건너뜀 → 완료·이미 있음, 묶음 안은 큐 순서
    @Test
    fun rowsGroupedKeepingQueueOrder() {
        val failed = ItemState.Failed(FailureReason.LoginRequired, keepPartial = false)
        val items =
            listOf(
                item(9, ItemState.Done(true, loc)),
                item(8, failed),
                item(7, ItemState.Waiting),
                item(6, ItemState.Done(false, loc)),
                item(5, ItemState.Skipped),
                item(4, running),
                item(3, failed),
                item(2, ItemState.Waiting),
            )
        assertEquals(listOf<Long>(4, 7, 2, 8, 5, 3, 9, 6), state(items).rows.map { it.id.value })
    }

    // T17.2: 요약 줄은 항목이 있거나 중지 상태, 버튼은 중지면 늘 [재개]·대기나 진행이 있으면 [전체 중지]
    @Test
    fun summaryLineAndButtonConditions() {
        fun check(
            show: Boolean,
            button: QueueButton?,
            stopped: Boolean,
            vararg states: ItemState,
        ) {
            val queue = QueueView(states.mapIndexed { i, st -> item(i + 1L, st) }, stopped, toolGate = false)
            val s = MainUiState.from(queue, emptyList(), ToolsState.Ready, Settings(), MainInputs())
            assertEquals(show to button, s.showSummary to s.queueButton, "stopped=$stopped ${states.toList()}")
        }
        check(false, null, stopped = false)
        check(true, QueueButton.Resume, stopped = true)
        check(true, QueueButton.StopAll, stopped = false, ItemState.Waiting)
        check(true, QueueButton.StopAll, stopped = false, ItemState.Done(false, loc), running)
        check(true, null, stopped = false, ItemState.Skipped, ItemState.Done(false, loc))
        check(true, QueueButton.Resume, stopped = true, ItemState.Waiting)
        check(true, QueueButton.Resume, stopped = true, ItemState.Skipped)
    }

    @Test
    fun clearDoneNeedsEndedItem() {
        assertFalse(state().canClearDone)
        assertFalse(state(listOf(item(1, running), item(2, ItemState.Waiting))).canClearDone)
        val failed = ItemState.Failed(FailureReason.LoginRequired, keepPartial = false)
        listOf(ItemState.Done(false, loc), ItemState.Done(true, loc), ItemState.Skipped, failed).forEach {
            assertTrue(state(listOf(item(1, it))).canClearDone, "$it")
        }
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

    // T17.4: 자막 → 재생목록 개수 → 켜진 썸네일·구조화 폴더·단일 영상만. 입력 중인 값이 아니라 저장된 값
    @Test
    fun optionsSummaryFromSavedSettings() {
        val maxN = TextRes(R.string.opt_sum_max_n, listOf(7))
        val subsOff = TextRes(R.string.opt_sum_subs_off)
        val subsOn = Settings(format = Format.P720, subsOn = true, subsLang = "ko", maxN = 7)
        val drafts = MainInputs(maxNDraft = "0", subsLangDraft = "k")
        val typing = state(settings = subsOn, inputs = drafts)
        assertEquals(listOf(TextRes(R.string.opt_sum_subs_on, listOf("ko")), maxN), optionsSummary(typing.saved))
        assertEquals(listOf(subsOff, maxN), optionsSummary(subsOn.copy(format = Format.MP3)))
        val all = subsOn.copy(subsOn = false, thumbnail = true, structured = true, singleOnly = true)
        assertEquals(
            listOf(subsOff, maxN, TextRes(R.string.opt_thumb), TextRes(R.string.opt_structured), TextRes(R.string.opt_single)),
            optionsSummary(all),
        )
    }

    // F17: 큐 게이트(교체·다시 준비)가 잡혀 있으면 도구가 준비됨이어도 추가 시트엔 준비 중 안내
    @Test
    fun toolGateShowsAsUpdating() {
        assertEquals(ToolsState.Updating, state(toolGate = true).tools)
        assertEquals(ToolsState.Ready, state().tools)
        assertEquals(ToolsState.Failed(ToolFailure.NoSpace), state(tools = ToolsState.Failed(ToolFailure.NoSpace), toolGate = true).tools)
    }
}
