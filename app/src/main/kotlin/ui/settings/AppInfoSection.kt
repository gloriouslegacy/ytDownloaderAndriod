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

/** `btn-app-open-release` 은 새 버전일 때만, 그 릴리스 페이지로. */
fun releaseUrl(result: AppUpdateResult?): String? = (result as? AppUpdateResult.NewVersion)?.url

/** F12 앱 정보: 현재 버전, [업데이트 확인], 결과 문구, 새 버전이면 [릴리스 페이지 열기]. */
@Composable
fun AppInfoSection(
    checking: Boolean,
    result: AppUpdateResult?,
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
    releaseUrl(result)?.let { url ->
        OutlinedButton(onClick = { onAction(SettingsAction.OpenRelease(url)) }, modifier = Modifier.testTag("btn-app-open-release")) {
            Text(stringResource(R.string.common_open_release))
        }
    }
}
