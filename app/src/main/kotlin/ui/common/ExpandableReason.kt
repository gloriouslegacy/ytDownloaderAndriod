package io.github.gloriouslegacy.ytdownloader.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import io.github.gloriouslegacy.ytdownloader.R

private const val COLLAPSED_LINES = 2
private const val EXPANDED_ROTATION = 180f

/** 실패 사유(F17·F19): 최대 2줄, 넘칠 때만 펼침 버튼이 보이고 누르면 전체. [textModifier] 는 사유 글자의 testTag 자리. */
@Composable
fun ExpandableReason(
    text: String,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    Row(modifier) {
        Text(
            text,
            textModifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            overflow = TextOverflow.Ellipsis,
            maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_LINES,
            // 펼친 채 복원돼도 [접기]가 보이게 줄 수도 본다.
            onTextLayout = { overflows = it.hasVisualOverflow || it.lineCount > COLLAPSED_LINES },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (overflows) {
            IconButton({ expanded = !expanded }) {
                Icon(
                    painterResource(R.drawable.ic_expand),
                    stringResource(if (expanded) R.string.common_collapse else R.string.common_expand),
                    Modifier.rotate(if (expanded) EXPANDED_ROTATION else 0f),
                )
            }
        }
    }
}
