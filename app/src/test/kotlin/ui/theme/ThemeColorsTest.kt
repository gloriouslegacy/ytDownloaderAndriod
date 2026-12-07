package io.github.gloriouslegacy.ytdownloader.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// T16.1: Android 10~11 색 = docs/design/ui.md 표, 나머지 역할에 Material 기본 색(보라) 없음
class ThemeColorsTest {
    private fun ColorScheme.tableRoles() =
        listOf(
            surface,
            surfaceContainer,
            onSurface,
            onSurfaceVariant,
            outline,
            outlineVariant,
            primary,
            onPrimary,
            primaryContainer,
            onPrimaryContainer,
            error,
        )

    /** 역할 이름 → 색. 게터로 모두 모아 라이브러리가 역할을 늘려도 빠지지 않는다(Color 게터는 JVM 에서 long). */
    private fun ColorScheme.roles(): Map<String, Color> =
        ColorScheme::class.java.methods
            .filter { it.name.startsWith("get") && it.parameterCount == 0 && it.returnType == Long::class.java }
            .associate { it.name.removePrefix("get").substringBefore('-') to Color((it.invoke(this) as Long).toULong()) }

    @Test
    fun lightMatchesDesignTable() {
        val table =
            listOf(
                0xFFFAF9F9,
                0xFFEFEDED,
                0xFF1C1B1B,
                0xFF474645,
                0xFF787675,
                0xFFC9C6C5,
                0xFF245FBD,
                0xFFFFFFFF,
                0xFFD9E2FF,
                0xFF001A43,
                0xFFBA1A1A,
            )
        assertEquals(table.map { Color(it) }, FallbackLightColors.tableRoles())
    }

    @Test
    fun darkMatchesDesignTable() {
        val table =
            listOf(
                0xFF131313,
                0xFF201F1F,
                0xFFE5E2E1,
                0xFFC9C6C5,
                0xFF929090,
                0xFF474645,
                0xFFAEC6FF,
                0xFF002E6A,
                0xFF12448F,
                0xFFD9E2FF,
                0xFFFFB4AB,
            )
        assertEquals(table.map { Color(it) }, FallbackDarkColors.tableRoles())
    }

    @Test
    fun noMaterialDefaultColorRemains() {
        val defaults = lightColorScheme().roles().values + darkColorScheme().roles().values - setOf(Color.White, Color.Black)
        listOf(FallbackLightColors, FallbackDarkColors).forEach { scheme ->
            val roles = scheme.roles()
            assertTrue(roles.size >= 48, "roles=${roles.keys}")
            assertEquals(emptyMap(), roles.filterValues { it in defaults })
        }
    }
}
