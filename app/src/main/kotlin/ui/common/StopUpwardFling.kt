package io.github.gloriouslegacy.ytdownloader.ui.common

import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.unit.Velocity

/**
 * 내용을 위로 빠르게 여러 번 넘기면 남은 속도로 ModalBottomSheet 가 제자리를 넘어 튀어 오르고, 그때 다시 만지면 닫혀 버린다.
 * 위쪽으로 남은 속도는 시트에 넘기지 않는다(아래로 내려 닫기는 그대로). 시트 안 스크롤 영역 바깥에 `nestedScroll` 로 단다.
 */
internal object StopUpwardFling : NestedScrollConnection {
    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity = if (available.y < 0f) available else Velocity.Zero
}
