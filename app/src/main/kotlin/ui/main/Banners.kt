package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.resolve

/**
 * 상단 배너(F1·F12·F10, prototype `banner-*`). [banners] 순서대로 그린다.
 * 릴리스 페이지·알림 설정 열기는 Route 가 Opener 로 연결한다([onOpenRelease] 인자는 릴리스 URL).
 */
@Composable
fun Banners(
    banners: List<MainBanner>,
    onAction: (MainAction) -> Unit,
    onOpenRelease: (String) -> Unit,
    onAllowNotif: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        banners.forEach { banner ->
            when (banner) {
                MainBanner.ToolsPreparing ->
                    Banner("banner-tools-preparing", R.drawable.ic_waiting) {
                        Text(stringResource(R.string.main_tools_preparing))
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                is MainBanner.ToolsFailed ->
                    Banner("banner-tools-failed", R.drawable.ic_failed, colors.error, WithButton) {
                        Text(
                            stringResource(R.string.main_tools_failed, stringResource(Texts.toolFailure(banner.code))),
                            Modifier.testTag("banner-tools-failed-reason"),
                        )
                        BannerButton("btn-tools-retry", R.string.common_retry) { onAction(MainAction.RetryTools) }
                    }
                MainBanner.ToolsReady ->
                    Banner("banner-tools-ready", R.drawable.ic_done) { Text(stringResource(R.string.main_tools_ready)) }
                is MainBanner.AppUpdate ->
                    Banner("banner-app-update", R.drawable.ic_download, bottom = WithButton) {
                        Text(Texts.newVersion(banner.tag, banner = true).resolve())
                        val label = if (banner.apk) R.string.app_download_apk else R.string.common_open_release
                        BannerButton("btn-open-release", label) { onOpenRelease(banner.url) }
                    }
                MainBanner.NotifOff ->
                    Banner("banner-notif-off", R.drawable.ic_bell, bottom = WithButton) {
                        Text(stringResource(R.string.common_notif_off))
                        BannerButton("btn-notif-allow", R.string.common_allow, onAllowNotif)
                    }
            }
        }
    }
}

/** 버튼이 있는 배너의 아래 여백(버튼 높이에 이미 여백이 있다). */
private val WithButton = 4.dp

/** 무채색 면에 아이콘과 글, 버튼은 글 아래 오른쪽(F17 main-a 모양). */
@Composable
private fun Banner(
    tag: String,
    @DrawableRes icon: Int,
    iconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    bottom: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxWidth().testTag(tag), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(16.dp, 16.dp, 16.dp, bottom), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(icon), null, tint = iconColor)
            ProvideTextStyle(MaterialTheme.typography.bodyMedium) { Column(Modifier.weight(1f), content = content) }
        }
    }
}

@Composable
private fun ColumnScope.BannerButton(
    tag: String,
    @StringRes label: Int,
    onClick: () -> Unit,
) {
    TextButton(onClick, Modifier.align(Alignment.End).testTag(tag)) { Text(stringResource(label)) }
}
