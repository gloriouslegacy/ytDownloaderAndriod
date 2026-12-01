package io.github.gloriouslegacy.ytdownloader.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.engine.AppUpdateFailure
import io.github.gloriouslegacy.ytdownloader.engine.UpdateFailure
import io.github.gloriouslegacy.ytdownloader.model.FailureReason
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.model.NotificationSpec
import io.github.gloriouslegacy.ytdownloader.model.Stage
import io.github.gloriouslegacy.ytdownloader.model.ToolFailure
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError

/** 문자열 id + 포맷 인자(인자 순서 = 리소스의 %1$, %2$ …). */
data class TextRes(
    @StringRes val id: Int,
    val args: List<Any> = emptyList(),
)

@Composable
fun TextRes.resolve(): String = stringResource(id, *args.toTypedArray())

/** Composable 밖(알림·토스트)에서 쓴다. */
fun TextRes.resolve(resources: Resources): String = resources.getString(id, *args.toTypedArray())

/** core 코드 → 문자열 리소스(F11). 새 코드가 생기면 `when` 이 컴파일 오류로 알린다. */
object Texts {
    fun reason(reason: FailureReason): TextRes =
        when (reason) {
            is FailureReason.Unavailable -> TextRes(R.string.reason_unavailable, listOf(reason.raw))
            FailureReason.LoginRequired -> TextRes(R.string.reason_login_required)
            FailureReason.NoSpace -> TextRes(R.string.reason_no_space)
            FailureReason.Postprocess -> TextRes(R.string.reason_postprocess)
            FailureReason.ToolMissing -> TextRes(R.string.reason_tool_missing)
            FailureReason.SaveFailed -> TextRes(R.string.reason_save_failed)
            FailureReason.SystemLimit -> TextRes(R.string.reason_system_limit)
            // "N개 중 M개 실패": N = total, M = failed
            is FailureReason.Partial -> TextRes(R.string.reason_partial, listOf(reason.total, reason.failed))
            is FailureReason.Raw -> TextRes(R.string.reason_raw, listOf(reason.text))
        }

    fun warning(
        warning: IntakeWarning,
        count: Int,
    ): TextRes {
        val id =
            when (warning) {
                IntakeWarning.NotUrl -> R.string.warn_not_url
                IntakeWarning.Duplicate -> R.string.warn_duplicate
                IntakeWarning.OverLimit -> R.string.warn_over_limit
            }
        return TextRes(id, listOf(count))
    }

    /** 배너 "도구를 준비하지 못했어요: <사유>"(R.string.main_tools_failed)의 사유. */
    @StringRes
    fun toolFailure(failure: ToolFailure): Int =
        when (failure) {
            ToolFailure.Unpack -> R.string.tool_fail_unpack
            ToolFailure.NoSpace -> R.string.reason_no_space
            ToolFailure.VersionCheck -> R.string.tool_fail_version
        }

    /** 수동 "업데이트하지 못했어요: <사유>"(R.string.settings_update_failed)의 사유. NeedsNewApp 은 단독 문구로도 쓴다. */
    @StringRes
    fun updateFailure(failure: UpdateFailure): Int =
        when (failure) {
            UpdateFailure.Network -> R.string.update_fail_network
            UpdateFailure.BadRelease -> R.string.update_fail_bad_release
            UpdateFailure.Checksum -> R.string.update_fail_checksum
            UpdateFailure.Install -> R.string.update_fail_install
            UpdateFailure.NeedsNewApp -> R.string.update_fail_needs_new_app
        }

    @StringRes
    fun appUpdateFailure(failure: AppUpdateFailure): Int =
        when (failure) {
            AppUpdateFailure.Network, AppUpdateFailure.BadRelease -> R.string.settings_app_check_failed
        }

    /** F12 새 버전 문구. tag 는 `v` 접두가 있어도 없어도 된다. banner=true 면 메인 배너, false 면 설정 > 앱 정보. */
    fun newVersion(
        tag: String,
        banner: Boolean,
    ): TextRes = TextRes(if (banner) R.string.main_app_update else R.string.settings_app_new_version, listOf(tag.removePrefix("v")))

    /** 알림 제목(F10). 진행 알림의 "외 N개 대기"는 R.string.notif_progress_more. */
    fun notification(spec: NotificationSpec): TextRes =
        when (spec) {
            is NotificationSpec.Progress ->
                spec.percent?.let { TextRes(R.string.notif_progress, listOf(spec.title, it.toInt())) }
                    ?: TextRes(R.string.notif_progress_no_pct, listOf(spec.title))
            is NotificationSpec.Done -> TextRes(R.string.notif_done, listOf(spec.title))
            is NotificationSpec.Failed -> TextRes(R.string.notif_failed, listOf(spec.title))
            is NotificationSpec.Drained -> TextRes(R.string.notif_drained, listOf(spec.done, spec.failed))
        }

    /** 포맷 칩·배지 라벨. 설정 기본 포맷 목록의 영상 포맷은 R.string.format_video_option 으로 "(mp4)" 를 붙인다. */
    @StringRes
    fun format(format: Format): Int =
        when (format) {
            Format.BEST -> R.string.format_best
            Format.P1080 -> R.string.format_1080
            Format.P720 -> R.string.format_720
            Format.P480 -> R.string.format_480
            Format.MP3 -> R.string.format_mp3
            Format.AUDIO -> R.string.format_audio
            Format.FLAC -> R.string.format_flac
        }

    @StringRes
    fun stage(stage: Stage): Int =
        when (stage) {
            Stage.Downloading -> R.string.stage_downloading
            Stage.Converting -> R.string.stage_converting
            Stage.Saving -> R.string.stage_saving
        }

    /** 입력칸 아래 문구(F9, 메인 옵션 칸도 같음). */
    @StringRes
    fun settingsError(error: SettingsError): Int =
        when (error) {
            SettingsError.MaxNOutOfRange -> R.string.error_max_n_range
            SettingsError.SubsLangInvalid -> R.string.error_subs_lang
        }
}
