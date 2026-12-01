package io.github.gloriouslegacy.ytdownloader.ui.main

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
