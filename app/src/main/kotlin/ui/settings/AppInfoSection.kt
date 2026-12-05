package io.github.gloriouslegacy.ytdownloader.ui.settings

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.gloriouslegacy.ytdownloader.BuildConfig
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.engine.AppUpdateResult
import io.github.gloriouslegacy.ytdownloader.rules.UpdateAsset
import io.github.gloriouslegacy.ytdownloader.ui.TextRes
import io.github.gloriouslegacy.ytdownloader.ui.Texts
import io.github.gloriouslegacy.ytdownloader.ui.resolve

/** `app-update-msg`(F12 수동 확인): 최신 / "새 버전 vX.Y.Z 있어요" / 확인 실패. 확인 전이면 null. */
fun appUpdateNote(result: AppUpdateResult?): TextRes? =
    when (result) {
        null -> null
        AppUpdateResult.UpToDate -> TextRes(R.string.common_up_to_date)
        is AppUpdateResult.NewVersion -> Texts.newVersion(result.tag, banner = false)
        is AppUpdateResult.Failed -> TextRes(Texts.appUpdateFailure(result.code))
    }

/** 새 버전 버튼이 브라우저로 열 URL. apk 면 [APK 내려받기], 아니면 [릴리스 페이지 열기]. */
data class UpdateLink(
    val url: String,
    val apk: Boolean,
)

/** `btn-app-open-release` 은 새 버전일 때만: 기기 ABI(앞쪽 우선)에 맞는 APK asset 이 있으면 그 URL, 없으면 릴리스 페이지. */
fun updateLink(
    result: AppUpdateResult?,
    abis: List<String>,
): UpdateLink? {
    val newer = result as? AppUpdateResult.NewVersion ?: return null
    val apk = UpdateAsset.pick(newer.tag.removePrefix("v"), newer.assets, abis)
    return UpdateLink(apk ?: newer.url, apk != null)
}

/** F12 앱 정보: 현재 버전, [업데이트 확인], 결과 문구, 새 버전이면 [APK 내려받기] 또는 [릴리스 페이지 열기]. abis 는 Build.SUPPORTED_ABIS 순서. */
@Composable
fun AppInfoSection(
    checking: Boolean,
    result: AppUpdateResult?,
    abis: List<String>,
    onAction: (SettingsAction) -> Unit,
) {
    SectionTitle(R.string.settings_app_info)
    SettingRow(stringResource(R.string.settings_version), sub = {
        Text(BuildConfig.VERSION_NAME, Modifier.testTag("app-version"), style = MaterialTheme.typography.bodySmall)
    }) {
        Button(onClick = { onAction(SettingsAction.CheckApp) }, enabled = !checking, modifier = Modifier.testTag("btn-app-update-check")) {
            Text(stringResource(R.string.settings_check_update))
        }
    }
    NoteText(appUpdateNote(result)?.resolve(), "app-update-msg")
    updateLink(result, abis)?.let { link ->
        OutlinedButton(onClick = { onAction(SettingsAction.OpenRelease(link.url)) }, modifier = Modifier.testTag("btn-app-open-release")) {
            Text(stringResource(if (link.apk) R.string.app_download_apk else R.string.common_open_release))
        }
    }
}
