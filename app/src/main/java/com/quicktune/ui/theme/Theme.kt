package com.quicktune.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    secondary = PurpleGrey80,
    tertiary = Pink80
)

private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40
)

/** v1.10：预设主题配色（一组 primary 种子色，深浅配色由 [schemeFromSeed] 自动推出） */
data class ThemePreset(val id: String, val name: String, val seed: Int)

val THEME_PRESETS = com.quicktune.spectra.map { ThemePreset(it.id,it.title,it.seed or 0xff000000.toInt()) } + listOf(
    ThemePreset("blue", "海蓝", 0xFF1565C0.toInt()),
    ThemePreset("green", "森绿", 0xFF2E7D32.toInt()),
    ThemePreset("amber", "琥珀橙", 0xFFB26A00.toInt()),
    ThemePreset("pink", "樱粉", 0xFFC2185B.toInt()),
    ThemePreset("graphite", "石墨灰", 0xFF455A64.toInt()),
    /** v1.10.2：熊猫色（纯黑白灰，不走常规彩色推导） */
    ThemePreset("panda", "熊猫", 0xFF1B1B1F.toInt()),
)

private const val PANDA_SEED = 0xFF1B1B1F.toInt()

private fun mix(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
)

private fun onColorFor(bg: Color): Color {
    val lum = 0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue
    return if (lum > 0.6f) Color(0xFF14161C) else Color.White
}

/**
 * 用主色种子推一套完整的浅色 / 深色配色（Material 3 风格的色调混合）。
 */
fun schemeFromSeed(seed: Int, dark: Boolean): ColorScheme =
    if ((seed and 0xFFFFFF) == (PANDA_SEED and 0xFFFFFF)) {
        // 熊猫配色：黑 / 白 / 灰
        if (dark) {
            darkColorScheme(
                primary = Color(0xFFF2F2F2),
                onPrimary = Color(0xFF141414),
                primaryContainer = Color(0xFF2C2C2E),
                onPrimaryContainer = Color(0xFFEDEDED),
                secondary = Color(0xFFBDBDBD),
                tertiary = Color(0xFF9E9E9E),
                background = Color(0xFF000000),
                onBackground = Color(0xFFF2F2F2),
                surface = Color(0xFF0D0D0F),
                onSurface = Color(0xFFF2F2F2),
                surfaceVariant = Color(0xFF232325),
                onSurfaceVariant = Color(0xFFB5B5B5),
                outline = Color(0xFF6E6E6E),
            )
        } else {
            lightColorScheme(
                primary = Color(0xFF1B1B1F),
                onPrimary = Color(0xFFFFFFFF),
                primaryContainer = Color(0xFFE6E6E8),
                onPrimaryContainer = Color(0xFF1B1B1F),
                secondary = Color(0xFF5F6368),
                tertiary = Color(0xFF3C4043),
                background = Color(0xFFFFFFFF),
                onBackground = Color(0xFF1B1B1F),
                surface = Color(0xFFFFFFFF),
                onSurface = Color(0xFF1B1B1F),
                surfaceVariant = Color(0xFFE3E3E6),
                onSurfaceVariant = Color(0xFF44444A),
                outline = Color(0xFF8A8A8E),
            )
        }
    } else if (dark) {
        val p = Color(0xFF000000.toInt() or (seed and 0xFFFFFF)).let { mix(it, Color.White, 0.28f) }
        val bg = mix(Color(0xFF0E0F12), p, 0.06f)
        darkColorScheme(
            primary = p,
            onPrimary = onColorFor(p),
            primaryContainer = mix(Color(0xFF1B1B1F), p, 0.35f),
            onPrimaryContainer = mix(p, Color.White, 0.7f),
            secondary = mix(p, Color(0xFF9AA0A6), 0.5f),
            tertiary = mix(p, Color(0xFFCFA6FF), 0.5f),
            background = bg,
            onBackground = mix(Color(0xFFEDEDF0), p, 0.10f),
            surface = mix(Color(0xFF121317), p, 0.06f),
            onSurface = mix(Color(0xFFEDEDF0), p, 0.10f),
            surfaceVariant = mix(Color(0xFF26282E), p, 0.16f),
            onSurfaceVariant = mix(Color(0xFFB4B8BF), p, 0.22f),
            outline = mix(Color(0xFF6F747C), p, 0.2f),
        )
    } else {
        val p = Color(0xFF000000.toInt() or (seed and 0xFFFFFF))
        val bg = mix(Color.White, p, 0.05f)
        lightColorScheme(
            primary = p,
            onPrimary = onColorFor(p),
            primaryContainer = mix(Color.White, p, 0.16f),
            onPrimaryContainer = mix(p, Color.Black, 0.35f),
            secondary = mix(p, Color(0xFF5F6368), 0.5f),
            tertiary = mix(p, Color(0xFF7D5260), 0.4f),
            background = bg,
            onBackground = mix(Color(0xFF1B1B1F), p, 0.12f),
            surface = bg,
            onSurface = mix(Color(0xFF1B1B1F), p, 0.12f),
            surfaceVariant = mix(Color.White, p, 0.14f),
            onSurfaceVariant = mix(Color(0xFF55595F), p, 0.22f),
            outline = mix(Color(0xFF8A8F96), p, 0.2f),
        )
    }

@Composable
fun QuickTuneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    /** 非空则用这个主色种子生成整套配色（预设 / 自定义 / 保存的配色）；为空走系统动态色或默认紫 */
    seedColor: Int? = null,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        seedColor != null -> schemeFromSeed(seedColor, darkTheme)

        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}