package io.github.gloriouslegacy.ytdownloader.share

import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.ToolFailure
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.rules.ShareText
import io.github.gloriouslegacy.ytdownloader.ui.TextRes
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// F4: 공유 시트 표시 상태·도구 안내·시트 포맷(T4.2 app 쪽)
class ShareUiTest {
    private fun state(
        text: String,
        tools: ToolsState = ToolsState.Ready,
        settingsFormat: Format = Format.BEST,
        picked: Format? = null,
    ) = ShareUiState(ShareText.extract(text), picked, settingsFormat, tools)

    @Test
    fun noUrlShowsOnlyToast() {
        val urls = ShareText.extract("좋은 노래")
        assertEquals(listOf(ShareEffect.Toast(TextRes(R.string.toast_share_no_url)), ShareEffect.Finish), openingEffects(urls))
        assertFalse(state("좋은 노래").sheetVisible)
    }

    @Test
    fun fourUrlsShowThreeAndMore() {
        val s = state("이거 보세요 https://youtu.be/a https://youtu.be/b\nhttps://youtu.be/c 그리고 https://youtu.be/d")
        assertEquals(emptyList(), openingEffects(s.urls))
        assertTrue(s.sheetVisible)
        assertEquals(4, s.urls.size)
        assertEquals(listOf("https://youtu.be/a", "https://youtu.be/b", "https://youtu.be/c"), s.shownUrls)
        assertEquals(1, s.moreCount)
        assertEquals(0, state("https://youtu.be/abc?si=xyz").moreCount)
    }

    @Test
    fun toolsStateGatesStart() {
        val ready = state("https://youtu.be/a")
        assertNull(ready.toolsNotice)
        assertTrue(ready.startEnabled)
        for (tools in listOf(ToolsState.NotReady, ToolsState.Preparing, ToolsState.Updating)) {
            val s = state("https://youtu.be/a", tools)
            assertEquals(ToolsNotice.Preparing, s.toolsNotice, "$tools")
            assertEquals(R.string.share_tools_preparing, s.toolsNotice?.text)
            assertEquals(false, s.toolsNotice?.openApp)
            assertFalse(s.startEnabled, "$tools")
        }
        val failed = state("https://youtu.be/a", ToolsState.Failed(ToolFailure.Unpack))
        assertEquals(R.string.share_tools_failed, failed.toolsNotice?.text)
        assertEquals(true, failed.toolsNotice?.openApp)
        assertFalse(failed.startEnabled)
        assertFalse(ready.copy(starting = true).startEnabled)
    }

    @Test
    fun sheetFormatGoesOnlyToEnqueue() {
        // 고르지 않으면 enqueue format 인자 null(엔진이 설정 포맷 사용), 칩은 F9 현재 값(설정을 늦게 읽어도 따라감)
        val fresh = state("https://youtu.be/a", settingsFormat = Format.MP3)
        assertNull(fresh.picked)
        assertEquals(Format.MP3, fresh.format)
        assertEquals(Format.P720, fresh.copy(settingsFormat = Format.P720).format)
        // 고르면 그 포맷이 enqueue 인자, 설정 값은 그대로
        val picked = fresh.copy(picked = Format.FLAC)
        assertEquals(Format.FLAC, picked.picked)
        assertEquals(Format.FLAC, picked.format)
        assertEquals(Format.MP3, picked.settingsFormat)
        assertEquals(Format.FLAC, picked.copy(settingsFormat = Format.P720).format)
    }
}
