package io.github.gloriouslegacy.ytdownloader.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.ui.history.HistoryRoute
import io.github.gloriouslegacy.ytdownloader.ui.main.MainRoute
import io.github.gloriouslegacy.ytdownloader.ui.settings.SettingsRoute

/** 목적지 3개(app-plan D7). Queue·History 는 하단 탭, Settings 는 탭 위에 덮는 화면. */
private enum class Screen { Queue, History, Settings }

/**
 * 큐·기록 탭과 설정 화면 이동(D7). 상단 바는 화면마다 그리고(F16) 여기는 하단 탭만.
 * [historyRequests] 가 바뀔 때마다(0 제외) 기록 탭으로 간다 — 알림 탭 EXTRA_TAB=history.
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
        bottomBar = {
            NavigationBar {
                TabItem("nav-queue", R.drawable.ic_download, R.string.nav_queue, screen == Screen.Queue) { select(Screen.Queue) }
                TabItem("nav-history", R.drawable.ic_history, R.string.nav_history, screen == Screen.History) { select(Screen.History) }
            }
        },
        // 위·좌우 여백은 안쪽 화면의 Scaffold 몫. 탭이 쓴 아래 여백은 소비해 두 번 들어가지 않게 한다.
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        val body = Modifier.padding(padding).consumeWindowInsets(padding)
        if (screen == Screen.Queue) MainRoute({ select(Screen.Settings) }, body) else HistoryRoute(body)
    }
}

@Composable
private fun RowScope.TabItem(
    tag: String,
    @DrawableRes icon: Int,
    @StringRes label: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(painterResource(icon), null) },
        label = { Text(stringResource(label)) },
        modifier = Modifier.testTag(tag),
    )
}
