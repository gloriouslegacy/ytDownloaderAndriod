package io.github.gloriouslegacy.ytdownloader.ui.settings

import android.text.format.DateUtils
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.engine.UpdateFailure
import io.github.gloriouslegacy.ytdownloader.engine.UpdateResult
import io.github.gloriouslegacy.ytdownloader.model.ToolId
import io.github.gloriouslegacy.ytdownloader.ui.Texts

/** `tool-update-msg`(F2): 큐 사유 > 마지막 [지금 업데이트] 결과 > 새 앱 버전 필요. */
fun updateNote(tools: ToolsUi): Note? =
    if (tools.busy) Note(R.string.settings_update_busy) else resultNote(tools.update) ?: needsNewAppNote.takeIf { tools.needsNewApp }

/** `tool-reprepare-msg`(F1): 큐에 대기·진행 항목이 있거나 다시 준비가 거부됨. */
fun reprepareNote(tools: ToolsUi): Note? = Note(R.string.settings_reprepare_busy).takeIf { tools.busy || tools.resetDenied }

private val needsNewAppNote = Note(Texts.updateFailure(UpdateFailure.NeedsNewApp))

// 교체되면 새 버전 문자열·"방금 확인" 으로 보이니 따로 문구가 없다. NotDue 는 자동 확인에만 나온다.
private fun resultNote(result: UpdateResult?): Note? =
    when (result) {
        null, is UpdateResult.Updated, UpdateResult.NotDue -> null
        UpdateResult.UpToDate -> Note(R.string.common_up_to_date)
        UpdateResult.Denied -> Note(R.string.settings_update_busy)
        UpdateResult.NotReady -> Note(R.string.settings_update_failed, R.string.reason_tool_missing)
        is UpdateResult.Failed ->
            if (result.reason == UpdateFailure.NeedsNewApp) {
                needsNewAppNote
            } else {
                Note(R.string.settings_update_failed, Texts.updateFailure(result.reason))
            }
    }

@Composable
private fun Note.resolve(): String = reason?.let { stringResource(id, stringResource(it)) } ?: stringResource(id)

/** F1·F2 도구: 버전·마지막 확인, [지금 업데이트]·[도구 다시 준비](큐에 대기·진행이 있으면 비활성 + 사유). */
@Composable
fun ToolsSection(
    tools: ToolsUi,
    lastCheck: Long?,
    onAction: (SettingsAction) -> Unit,
) {
    val versions = tools.versions?.versions.orEmpty()
    SectionTitle(R.string.settings_tools)
    SettingRow(YT_DLP, sub = {
        SubText(versions[ToolId.YtDlp].orEmpty(), Modifier.testTag("tool-ytdlp-version"))
        SubText(checkedText(lastCheck), Modifier.testTag("tool-ytdlp-checked"))
    }) {
        OutlinedButton(
            onClick = { onAction(SettingsAction.UpdateYtDlp) },
            enabled = tools.enabled,
            modifier = Modifier.testTag("btn-tool-update"),
        ) { Text(stringResource(R.string.settings_update_now)) }
    }
    NoteText(updateNote(tools)?.resolve(), "tool-update-msg")
    VersionRow(FFMPEG, versions[ToolId.Ffmpeg], "tool-ffmpeg-version")
    VersionRow(QUICKJS, versions[ToolId.QuickJs], "tool-quickjs-version")
    OutlinedButton(
        onClick = { onAction(SettingsAction.ResetTools) },
        enabled = tools.enabled,
        modifier = Modifier.padding(horizontal = 16.dp).testTag("btn-tool-reprepare"),
    ) { Text(stringResource(R.string.settings_reprepare)) }
    NoteText(reprepareNote(tools)?.resolve(), "tool-reprepare-msg")
}

@Composable
private fun VersionRow(
    name: String,
    version: String?,
    tag: String,
) {
    SettingRow(name, sub = { SubText(version.orEmpty(), Modifier.testTag(tag)) })
}

/** 버튼 아래 안내 한 줄(prototype `.note`). text 가 null 이면 그리지 않는다. */
@Composable
private fun NoteText(
    text: String?,
    tag: String,
) {
    text ?: return
    SubText(text, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).testTag(tag))
}

/** "방금 확인"(1분 안) · "<날짜 시각> 확인" · "확인 기록 없음"(F2). */
@Composable
private fun checkedText(lastCheck: Long?): String =
    when {
        lastCheck == null -> stringResource(R.string.settings_checked_never)
        System.currentTimeMillis() - lastCheck < JUST_NOW_MS -> stringResource(R.string.settings_checked_now)
        else ->
            stringResource(
                R.string.settings_checked_at,
                DateUtils.formatDateTime(LocalContext.current, lastCheck, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME),
            )
    }

private const val JUST_NOW_MS = 60_000L

// shortcut: 도구 이름(고유명사)을 코드에 둠, strings.xml 키가 생기면 옮긴다
private const val YT_DLP = "yt-dlp"
private const val FFMPEG = "ffmpeg"
private const val QUICKJS = "QuickJS"
