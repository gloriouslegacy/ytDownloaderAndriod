package io.github.gloriouslegacy.ytdownloader.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.ui.history.HistoryRoute
import io.github.gloriouslegacy.ytdownloader.ui.main.MainRoute
import io.github.gloriouslegacy.ytdownloader.ui.settings.SettingsRoute

/** 목적지 3개(app-plan D7). Queue·History 는 하단 탭, Settings 는 탭 위에 덮는 화면. */
private enum class Screen { Queue, History, Settings }

// 목업과 같은 글리프(아이콘 의존성 없음). 뜻은 옆 라벨·contentDescription 이 전한다.
private const val GLYPH_SETTINGS = "⚙︎"
private const val GLYPH_QUEUE = "☰"
private const val GLYPH_HISTORY = "◷"
private val BarMinHeight = 56.dp

/**
 * 큐·기록 탭과 설정 화면 이동(D7). [historyRequests] 가 바뀔 때마다(0 제외) 기록 탭으로 간다 — 알림 탭 EXTRA_TAB=history.
 * 설정에서 뒤로 가기·[뒤로]는 직전 탭으로.
 */
@Composable
fun AppNav(historyRequests: Int) {
    var screen by rememberSaveable { mutableStateOf(Screen.Queue) }
    var tab by rememberSaveable { mutableStateOf(Screen.Queue) }
    val select = { s: Screen ->
        if (s != Screen.Settings) tab = s
        screen = s
    }
    LaunchedEffect(historyRequests) { if (historyRequests > 0) select(Screen.History) }
    if (screen == Screen.Settings) {
        BackHandler { screen = tab }
        SettingsRoute(onBack = { screen = tab })
        return
    }
    Scaffold(
        topBar = { TopBar(screen) { select(Screen.Settings) } },
        bottomBar = {
            NavigationBar {
                TabItem("nav-queue", GLYPH_QUEUE, R.string.nav_queue, screen == Screen.Queue) { select(Screen.Queue) }
                TabItem("nav-history", GLYPH_HISTORY, R.string.nav_history, screen == Screen.History) { select(Screen.History) }
            }
        },
    ) { padding ->
        if (screen == Screen.Queue) MainRoute(Modifier.padding(padding)) else HistoryRoute(Modifier.padding(padding))
    }
}

/** 큐 탭: 앱 이름 + [설정](btn-settings). 기록 탭: 제목만(prototype history.html 의 [전체 삭제]는 HistoryScreen 이 그림). */
@Composable
private fun TopBar(
    screen: Screen,
    onSettings: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(min = BarMinHeight)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val title = if (screen == Screen.Queue) R.string.app_name else R.string.nav_history
        Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (screen == Screen.Queue) {
            val label = stringResource(R.string.nav_settings)
            IconButton(onSettings, Modifier.testTag("btn-settings").semantics { contentDescription = label }) {
                Text(GLYPH_SETTINGS, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

@Composable
private fun RowScope.TabItem(
    tag: String,
    glyph: String,
    @StringRes label: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Text(glyph) },
        label = { Text(stringResource(label)) },
        modifier = Modifier.testTag(tag),
    )
}
