package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.compose.runtime.Immutable
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.model.Settings
import io.github.gloriouslegacy.ytdownloader.model.ToolsState
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError
import io.github.gloriouslegacy.ytdownloader.ui.TextRes

/** [AddSheet] 가 쓰는 [MainUiState] 필드만(로그·진행 갱신 때 시트를 다시 그리지 않게, @Immutable 로 equals 비교). */
@Immutable
data class InputUi(
    val input: String,
    val canAdd: Boolean,
    val tools: ToolsState,
    val warnings: Map<IntakeWarning, Int>,
    val saved: Settings,
    val subsOn: Boolean,
    val subsEnabled: Boolean,
    val subsLang: String,
    val maxN: String,
    val optionErrors: Set<SettingsError>,
)

fun MainUiState.inputUi(): InputUi = InputUi(input, canAdd, tools, warnings, saved, subsOn, subsEnabled, subsLang, maxN, optionErrors)

/** 옵션 요약(F17): 자막, 재생목록 개수, 켜진 썸네일·구조화 폴더·단일 영상만. 저장된 값만 쓰고 음원이면 자막 끔. */
fun optionsSummary(saved: Settings): List<TextRes> =
    listOfNotNull(
        if (saved.subsOn && !saved.format.isAudio) {
            TextRes(R.string.opt_sum_subs_on, listOf(saved.subsLang))
        } else {
            TextRes(R.string.opt_sum_subs_off)
        },
        TextRes(R.string.opt_sum_max_n, listOf(saved.maxN)),
        TextRes(R.string.opt_thumb).takeIf { saved.thumbnail },
        TextRes(R.string.opt_structured).takeIf { saved.structured },
        TextRes(R.string.opt_single).takeIf { saved.singleOnly },
    )
