package io.github.gloriouslegacy.ytdownloader.ui.common

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.ui.Texts

/** 영상(false)·음원(true) 쪽마다 마지막으로 선택돼 있던 포맷(F17). 키는 [Format.isAudio]. */
typealias FormatMemory = Map<Boolean, Format>

internal val InitialFormatMemory: FormatMemory = mapOf(false to Format.BEST, true to Format.MP3)

// 기본 18dp 면 360dp 한국어에서 영상 칩 4개가 한 행을 1dp 넘는다.
private val ChipIconSize = 14.dp

/** 선택 값이 어디서 바뀌었든 그 값을 그쪽의 마지막 포맷으로 기억한다. */
internal fun FormatMemory.seen(selected: Format): FormatMemory = this + (selected.isAudio to selected)

/** 시트를 닫아도 기억이 남아야 하면 시트 밖(화면)에서 불러 [FormatPicker] 에 넘긴다. */
@Composable
fun rememberFormatMemory(selected: Format): FormatMemory {
    var past by rememberSaveable { mutableStateOf(InitialFormatMemory) }
    val now = past.seen(selected)
    SideEffect { past = now }
    return now
}

/**
 * 영상/음원 전환 + 그쪽 포맷 칩(F17·F18). 전환하면 [memory] 의 그쪽 포맷을 고르고, 이미 고른 쪽이면 변화 없음.
 * [tag] 는 기본 이름(`format-best`·`format-kind-video` …)을 화면의 testTag 로 바꾼다(메인 그대로, 공유 `share-` 접두).
 */
@Composable
fun FormatPicker(
    selected: Format,
    onSelect: (Format) -> Unit,
    tag: (String) -> String,
    modifier: Modifier = Modifier,
    memory: FormatMemory = rememberFormatMemory(selected),
) {
    Column(modifier) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            InitialFormatMemory.keys.forEachIndexed { index, audio ->
                val active = audio == selected.isAudio
                SegmentedButton(
                    selected = active,
                    onClick = { if (!active) onSelect(memory.getValue(audio)) },
                    shape = SegmentedButtonDefaults.itemShape(index, InitialFormatMemory.size),
                    modifier = Modifier.heightIn(min = 48.dp).testTag(tag(if (audio) "format-kind-audio" else "format-kind-video")),
                    icon = { if (active) CheckIcon(SegmentedButtonDefaults.IconSize) },
                    label = { Text(stringResource(if (audio) R.string.format_group_audio else R.string.format_group_video)) },
                )
            }
        }
        FormatChips(selected, onSelect, tag)
    }
}

/** 늘 한 행. 넘치면 가로로 스크롤하고 고른 칩이 가려졌을 때만 보이는 데까지 민다(bringIntoView 는 시트 세로 스크롤까지 움직여서 안 씀). */
@Composable
private fun FormatChips(
    selected: Format,
    onSelect: (Format) -> Unit,
    tag: (String) -> String,
) {
    val scroll = rememberScrollState()
    var chip by remember { mutableStateOf(IntRange.EMPTY) }
    LaunchedEffect(selected, chip, scroll.viewportSize) {
        if (chip.first < scroll.value) {
            scroll.animateScrollTo(chip.first)
        } else if (chip.last > scroll.value + scroll.viewportSize) {
            scroll.animateScrollTo(chip.last - scroll.viewportSize)
        }
    }
    Row(Modifier.padding(top = 8.dp).horizontalScroll(scroll), Arrangement.spacedBy(8.dp)) {
        Format.entries.filter { it.isAudio == selected.isAudio }.forEach { f ->
            val place =
                if (f == selected) {
                    Modifier.onPlaced {
                        val x = it.positionInParent().x.toInt()
                        chip = x..x + it.size.width
                    }
                } else {
                    Modifier
                }
            FilterChip(
                selected = f == selected,
                onClick = { onSelect(f) },
                label = { Text(stringResource(Texts.format(f))) },
                modifier = place.testTag(tag(formatTag(f))),
                leadingIcon = if (f == selected) ({ CheckIcon(ChipIconSize) }) else null,
            )
        }
    }
}

@Composable
private fun CheckIcon(size: Dp) {
    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(size))
}

private fun formatTag(format: Format): String =
    when (format) {
        Format.BEST -> "format-best"
        Format.P1080 -> "format-1080"
        Format.P720 -> "format-720"
        Format.P480 -> "format-480"
        Format.MP3 -> "format-mp3"
        Format.AUDIO -> "format-audio"
        Format.FLAC -> "format-flac"
    }
