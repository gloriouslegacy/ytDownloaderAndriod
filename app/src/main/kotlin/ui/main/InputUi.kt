package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.compose.runtime.Immutable
import io.github.gloriouslegacy.ytdownloader.model.Format
import io.github.gloriouslegacy.ytdownloader.rules.IntakeWarning
import io.github.gloriouslegacy.ytdownloader.rules.SettingsError

/** [InputSection] 이 쓰는 [MainUiState] 필드만(로그·진행 갱신 때 입력 영역을 다시 그리지 않게, @Immutable 로 equals 비교). */
@Immutable
data class InputUi(
    val input: String,
    val canAdd: Boolean,
    val warnings: Map<IntakeWarning, Int>,
    val format: Format,
    val subsOn: Boolean,
    val subsEnabled: Boolean,
    val subsLang: String,
    val thumbnail: Boolean,
    val structured: Boolean,
    val maxN: String,
    val singleOnly: Boolean,
    val optionErrors: Set<SettingsError>,
)

fun MainUiState.inputUi(): InputUi =
    InputUi(input, canAdd, warnings, format, subsOn, subsEnabled, subsLang, thumbnail, structured, maxN, singleOnly, optionErrors)
