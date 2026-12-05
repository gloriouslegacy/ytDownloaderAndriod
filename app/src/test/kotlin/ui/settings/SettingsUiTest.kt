package io.github.gloriouslegacy.ytdownloader.ui.settings

import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.engine.AppUpdateFailure
import io.github.gloriouslegacy.ytdownloader.engine.AppUpdateResult
import io.github.gloriouslegacy.ytdownloader.engine.QueueView
import io.github.gloriouslegacy.ytdownloader.engine.SettingsService
import io.github.gloriouslegacy.ytdownloader.engine.SettingsUpdate
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ItemId
import io.github.gloriouslegacy.ytdownloader.model.ItemOptions
import io.github.gloriouslegacy.ytdownloader.model.ItemState
import io.github.gloriouslegacy.ytdownloader.model.QueueItem
import io.github.gloriouslegacy.ytdownloader.model.Stage
import io.github.gloriouslegacy.ytdownloader.model.Subs
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.port.Clock
import io.github.gloriouslegacy.ytdownloader.port.IoError
import io.github.gloriouslegacy.ytdownloader.port.IoResult
import io.github.gloriouslegacy.ytdownloader.port.LogLevel
import io.github.gloriouslegacy.ytdownloader.port.Logger
import io.github.gloriouslegacy.ytdownloader.port.TextStore
import io.github.gloriouslegacy.ytdownloader.rules.ReleaseAsset
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import io.github.gloriouslegacy.ytdownloader.rules.UpdateAsset
import io.github.gloriouslegacy.ytdownloader.ui.TextRes
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// F9·F1·F2·F12 설정 화면 표시 상태(app-plan D6: 순수 함수 + 실제 core SettingsService, 가짜는 저장소 경계만)
class SettingsUiTest {
    private class CountingStore : TextStore {
        var writes = 0

        override suspend fun read(name: String): IoResult<String> = IoResult.Err(IoError.NotFound)

        override suspend fun write(
            name: String,
            text: String,
        ): IoResult<Unit> {
            writes++
            return IoResult.Ok(Unit)
        }

        override suspend fun backup(name: String): IoResult<Unit> = IoResult.Ok(Unit)
    }

    private val store = CountingStore()
    private val service =
        SettingsService(
            store,
            object : Clock {
                override fun now(): Instant = Instant.EPOCH
            },
            object : Logger {
                override fun log(
                    level: LogLevel,
                    event: String,
                    fields: Map<String, Any?>,
                ) = Unit
            },
        )

    /** ViewModel 의 Edit 경로: 입력을 drafts 에 바로 넣고 → engine.updateSettings(= SettingsService.update) → after. */
    private suspend fun edit(action: SettingsAction.Edit): Pair<SettingsUpdate, SettingsUiState> {
        val typed = SettingsLocal(drafts = mapOf(action.field!! to action.text))
        val result = service.update(action::apply)
        val local = typed.after(action, result)
        return result to SettingsUiState(service.settings.value, local.drafts, local.errors)
    }

    @Test
    fun maxNOutOfRangeShowsErrorAndDoesNotSave() =
        runTest {
            for (text in listOf("0", "1000")) {
                val (result, state) = edit(SettingsAction.SetMaxN(text))
                assertEquals(SettingsUpdate.Rejected(setOf(SettingsError.MaxNOutOfRange)), result, text)
                assertEquals(setOf(SettingsError.MaxNOutOfRange), state.errors, text)
                assertEquals(text, state.maxNText, "rejected input stays in the field")
                assertEquals(5, state.settings.maxN, text)
            }
            assertEquals(0, store.writes)

            val (saved, state) = edit(SettingsAction.SetMaxN("20"))
            assertEquals(SettingsUpdate.Saved, saved)
            assertEquals(emptySet(), state.errors)
            assertEquals("20", state.maxNText)
            assertEquals(1, store.writes)
        }

    @Test
    fun subsLangFormatErrorDoesNotSave() =
        runTest {
            for (text in listOf("k", "ko_KR", "abcdefghijk")) {
                val (result, state) = edit(SettingsAction.SetSubsLang(text))
                assertEquals(SettingsUpdate.Rejected(setOf(SettingsError.SubsLangInvalid)), result, text)
                assertEquals(setOf(SettingsError.SubsLangInvalid), state.errors, text)
                assertEquals(text, state.subsLangText)
            }
            assertEquals(0, store.writes)
            assertEquals("ko", service.settings.value.subsLang)

            val (_, state) = edit(SettingsAction.SetSubsLang("en-US"))
            assertEquals(emptySet(), state.errors)
            assertEquals("en-US", state.subsLangText)
        }

    private fun queue(
        vararg states: ItemState,
        stopped: Boolean = false,
    ): QueueView {
        val options = ItemOptions(Format.BEST, Subs(false, "ko"), thumbnail = false, structured = false, maxN = 5, singleOnly = false)
        val items = states.mapIndexed { i, s -> QueueItem(ItemId(i.toLong()), "https://youtu.be/x$i", options, null, s, 1) }
        return QueueView(items, stopped, toolGate = false)
    }

    private fun tools(queue: QueueView) = ToolsUi.from(queue, ToolsState.Ready, null, needsNewApp = false, local = SettingsLocal())

    @Test
    fun toolButtonsDisabledWithReasonWhileQueueHasWaitingOrRunning() {
        val running = ItemState.Running(progress = null, stage = Stage.Downloading, n = null, m = null)
        for (view in listOf(queue(ItemState.Waiting), queue(running), queue(ItemState.Waiting, stopped = true))) {
            val ui = tools(view)
            assertFalse(ui.enabled, "$view")
            assertEquals(Note(R.string.settings_update_busy), updateNote(ui))
            assertEquals(Note(R.string.settings_reprepare_busy), reprepareNote(ui))
        }

        val idle = tools(queue(ItemState.Skipped))
        assertTrue(idle.enabled)
        assertNull(updateNote(idle))
        assertNull(reprepareNote(idle))
    }

    @Test
    fun appInfoManualCheckShowsThreeResults() {
        assertNull(appUpdateNote(null))
        assertNull(updateLink(null, abis))

        assertEquals(TextRes(R.string.common_up_to_date), appUpdateNote(AppUpdateResult.UpToDate))
        assertNull(updateLink(AppUpdateResult.UpToDate, abis))

        val newer = AppUpdateResult.NewVersion("v1.2.0", RELEASE_PAGE)
        assertEquals(TextRes(R.string.settings_app_new_version, listOf("1.2.0")), appUpdateNote(newer))
        assertEquals(UpdateLink(newer.url, apk = false), updateLink(newer, abis))

        val failed = AppUpdateResult.Failed(AppUpdateFailure.Network)
        assertEquals(TextRes(R.string.settings_app_check_failed), appUpdateNote(failed))
        assertNull(updateLink(failed, abis))
    }

    private val abis = listOf("arm64-v8a", "armeabi-v7a")

    private fun apk(abi: String) =
        ReleaseAsset("ytDownloader_1.2.0_$abi.apk", "${UpdateAsset.DOWNLOAD_PREFIX}v1.2.0/ytDownloader_1.2.0_$abi.apk")

    @Test
    fun appInfoButtonDownloadsApkWhenAssetMatchesAbi() {
        val newer = AppUpdateResult.NewVersion("v1.2.0", RELEASE_PAGE, listOf(apk("armeabi-v7a"), apk("arm64-v8a")))
        assertEquals(UpdateLink(apk("arm64-v8a").url, apk = true), updateLink(newer, abis))
        // 가짜 ABI 목록: 앞쪽 ABI 를 따른다, 맞는 ABI 가 없으면 릴리스 페이지.
        assertEquals(UpdateLink(apk("armeabi-v7a").url, apk = true), updateLink(newer, listOf("armeabi-v7a", "arm64-v8a")))
        assertEquals(UpdateLink(RELEASE_PAGE, apk = false), updateLink(newer, listOf("x86_64")))
        assertEquals(UpdateLink(RELEASE_PAGE, apk = false), updateLink(newer, emptyList()))
    }

    private companion object {
        const val RELEASE_PAGE = "https://github.com/gloriouslegacy/ytDownloaderAndriod/releases/tag/v1.2.0"
    }
}
