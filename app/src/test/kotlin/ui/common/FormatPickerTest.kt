package io.github.gloriouslegacy.ytdownloader.ui.common

import io.github.gloriouslegacy.ytdownloader.model.Format
import org.junit.Test
import kotlin.test.assertEquals

/** T17.4 영상/음원 전환이 고르는 포맷. */
class FormatPickerTest {
    /** 선택 값이 차례로 [selected] 였을 때 전환하면 고를 포맷. */
    private fun switchAfter(
        vararg selected: Format,
        toAudio: Boolean,
    ) = selected.fold(InitialFormatMemory) { memory, f -> memory.seen(f) }.getValue(toAudio)

    @Test
    fun firstSwitchPicksDefaults() {
        assertEquals(Format.MP3, switchAfter(Format.P720, toAudio = true))
        assertEquals(Format.BEST, switchAfter(Format.FLAC, toAudio = false))
    }

    @Test
    fun switchingBackRestoresLastFormatOfThatSide() {
        assertEquals(Format.P720, switchAfter(Format.P720, Format.MP3, toAudio = false))
        assertEquals(Format.FLAC, switchAfter(Format.FLAC, Format.BEST, toAudio = true))
    }

    @Test
    fun followsSelectionChangedOutside() {
        // 칩이 아니라 설정 화면에서 720p → 480p 로 바뀌어도 전환 직전 값은 480p
        assertEquals(Format.P480, switchAfter(Format.P720, Format.P480, Format.MP3, toAudio = false))
    }
}
