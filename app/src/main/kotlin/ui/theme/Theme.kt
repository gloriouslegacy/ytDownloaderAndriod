package io.github.gloriouslegacy.ytdownloader.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// F16: Android 10~11 색. 값은 docs/design/ui.md 표, 표에 없는 역할은 파랑 강조·무채색 바탕으로 채운다(Material 기본 보라 없음).
private val Blue10 = Color(0xFF001A43)
private val Blue20 = Color(0xFF002E6A)
private val Blue30 = Color(0xFF12448F)
private val Blue40 = Color(0xFF245FBD)
private val Blue80 = Color(0xFFAEC6FF)
private val Blue90 = Color(0xFFD9E2FF)

// values/themes.xml·values-night/themes.xml 의 windowBackground 와 같은 값
private val LightSurface = Color(0xFFFAF9F9)
private val DarkSurface = Color(0xFF131313)

internal val FallbackLightColors =
    lightColorScheme(
        primary = Blue40,
        onPrimary = Color.White,
        primaryContainer = Blue90,
        onPrimaryContainer = Blue10,
        inversePrimary = Blue80,
        secondary = Blue40,
        onSecondary = Color.White,
        secondaryContainer = Blue90,
        onSecondaryContainer = Blue10,
        tertiary = Blue40,
        onTertiary = Color.White,
        tertiaryContainer = Blue90,
        onTertiaryContainer = Blue10,
        background = LightSurface,
        onBackground = Color(0xFF1C1B1B),
        surface = LightSurface,
        onSurface = Color(0xFF1C1B1B),
        surfaceVariant = Color(0xFFE5E2E1),
        onSurfaceVariant = Color(0xFF474645),
        surfaceTint = Blue40,
        inverseSurface = Color(0xFF313030),
        inverseOnSurface = Color(0xFFF3F0EF),
        error = Color(0xFFBA1A1A),
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF787675),
        outlineVariant = Color(0xFFC9C6C5),
        surfaceBright = LightSurface,
        surfaceDim = Color(0xFFDBD9D9),
        surfaceContainerLowest = LightSurface,
        surfaceContainerLow = Color(0xFFF5F3F3),
        surfaceContainer = Color(0xFFEFEDED),
        surfaceContainerHigh = Color(0xFFE9E7E7),
        surfaceContainerHighest = Color(0xFFE3E1E1),
    ).withBlueFixed()

internal val FallbackDarkColors =
    darkColorScheme(
        primary = Blue80,
        onPrimary = Blue20,
        primaryContainer = Blue30,
        onPrimaryContainer = Blue90,
        inversePrimary = Blue40,
        secondary = Blue80,
        onSecondary = Blue20,
        secondaryContainer = Blue30,
        onSecondaryContainer = Blue90,
        tertiary = Blue80,
        onTertiary = Blue20,
        tertiaryContainer = Blue30,
        onTertiaryContainer = Blue90,
        background = DarkSurface,
        onBackground = Color(0xFFE5E2E1),
        surface = DarkSurface,
        onSurface = Color(0xFFE5E2E1),
        surfaceVariant = Color(0xFF474645),
        onSurfaceVariant = Color(0xFFC9C6C5),
        surfaceTint = Blue80,
        inverseSurface = Color(0xFFE5E2E1),
        inverseOnSurface = Color(0xFF313030),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF929090),
        outlineVariant = Color(0xFF474645),
        surfaceBright = Color(0xFF393838),
        surfaceDim = DarkSurface,
        surfaceContainerLowest = DarkSurface,
        surfaceContainerLow = Color(0xFF1B1A1A),
        surfaceContainer = Color(0xFF201F1F),
        surfaceContainerHigh = Color(0xFF2A2929),
        surfaceContainerHighest = Color(0xFF353434),
    ).withBlueFixed()

/** fixed 역할은 밝게·어둡게가 같은 값이다. */
private fun ColorScheme.withBlueFixed() =
    copy(
        primaryFixed = Blue90,
        primaryFixedDim = Blue80,
        onPrimaryFixed = Blue10,
        onPrimaryFixedVariant = Blue30,
        secondaryFixed = Blue90,
        secondaryFixedDim = Blue80,
        onSecondaryFixed = Blue10,
        onSecondaryFixedVariant = Blue30,
        tertiaryFixed = Blue90,
        tertiaryFixedDim = Blue80,
        onTertiaryFixed = Blue10,
        onTertiaryFixedVariant = Blue30,
    )

/** F11: 시스템 다크 모드를 따라 실시간 전환(설정 항목 없음). Android 12+ 는 dynamic color, 그 아래는 위의 색(F16). */
@Composable
fun YtDownloaderTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme =
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
            dark -> FallbackDarkColors
            else -> FallbackLightColors
        }
    MaterialTheme(colorScheme = scheme, content = content)
}
