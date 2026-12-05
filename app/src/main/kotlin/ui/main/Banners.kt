package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        banners.forEach { banner ->
            when (banner) {
                MainBanner.ToolsPreparing ->
                    Banner("banner-tools-preparing", colors.primaryContainer) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.main_tools_preparing))
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                        }
                    }
                is MainBanner.ToolsFailed ->
                    Banner("banner-tools-failed", colors.errorContainer) {
                        Text(
                            stringResource(R.string.main_tools_failed, stringResource(Texts.toolFailure(banner.code))),
                            Modifier.weight(1f).testTag("banner-tools-failed-reason"),
                        )
                        BannerButton("btn-tools-retry", R.string.common_retry) { onAction(MainAction.RetryTools) }
                    }
                MainBanner.ToolsReady ->
                    Banner("banner-tools-ready", colors.tertiaryContainer) {
                        Text(stringResource(R.string.main_tools_ready), Modifier.weight(1f))
                    }
                is MainBanner.AppUpdate ->
                    Banner("banner-app-update", colors.primaryContainer) {
                        Text(Texts.newVersion(banner.tag, banner = true).resolve(), Modifier.weight(1f))
                        val label = if (banner.apk) R.string.app_download_apk else R.string.common_open_release
                        BannerButton("btn-open-release", label) { onOpenRelease(banner.url) }
                    }
                MainBanner.NotifOff ->
                    Banner("banner-notif-off", colors.secondaryContainer) {
                        Text(stringResource(R.string.common_notif_off), Modifier.weight(1f))
                        BannerButton("btn-notif-allow", R.string.common_allow, onAllowNotif)
                    }
            }
        }
    }
}

@Composable
private fun Banner(
    tag: String,
    color: Color,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(Modifier.fillMaxWidth().testTag(tag), shape = MaterialTheme.shapes.medium, color = color) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun BannerButton(
    tag: String,
    label: Int,
    onClick: () -> Unit,
) {
    // 배너 Surface 가 정한 on*Container 콘텐츠 색을 글자·테두리에 그대로 써서 배경과 대비를 맞춘다(기본 primary·outline 은 대비 부족).
    val content = LocalContentColor.current
    OutlinedButton(
        onClick,
        Modifier.testTag(tag),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = content),
        border = BorderStroke(1.dp, content),
    ) { Text(stringResource(label)) }
}
