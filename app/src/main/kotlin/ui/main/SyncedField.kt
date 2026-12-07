package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * 입력 칸이 보낸 글자 목록(보낸 순, F3 rememberSyncedField). 외부 값이 그중 하나면 echo — 그 값과 그보다 먼저 보낸 값을 지우고 무시한다.
 * 보낸 적 없는 값은 지금 칸 글자와 다를 때만 반영한다.
 */
data class SyncedField(
    val pending: List<String> = emptyList(),
) {
    fun sent(text: String): SyncedField = SyncedField(pending + text)

    /** (다음 상태, 칸에 반영할지). */
    fun receive(
        value: String,
        current: String,
    ): Pair<SyncedField, Boolean> {
        val i = pending.indexOf(value)
        return if (i >= 0) SyncedField(pending.drop(i + 1)) to false else this to (value != current)
    }
}

/**
 * 칸 글자를 로컬 TextFieldValue 로 들고(StateFlow 왕복 지연에 커서가 튀지 않게) 바뀐 글자만 [onChange] 로 보낸다.
 * [value] 가 보낸 적 없는 값으로 바뀌면(붙여넣기·추가 후 남은 줄·저장 뒤 정규화) 그 값으로 맞추고 커서를 끝에 둔다.
 * 늦게 돌아온 내 옛 값(echo)은 [SyncedField] 가 걸러 칸을 되돌리지 않는다.
 */
@Composable
internal fun rememberSyncedField(
    value: String,
    onChange: (String) -> Unit,
): Pair<TextFieldValue, (TextFieldValue) -> Unit> {
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    var sync by remember { mutableStateOf(SyncedField()) }
    LaunchedEffect(value) {
        val (next, adopt) = sync.receive(value, field.text)
        sync = next
        if (adopt) field = TextFieldValue(value, TextRange(value.length))
    }
    return field to { next ->
        val changed = next.text != field.text
        field = next
        if (changed) {
            sync = sync.sent(next.text)
            onChange(next.text)
        }
    }
}
