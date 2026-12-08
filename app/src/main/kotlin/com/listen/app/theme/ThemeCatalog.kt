package com.listen.app.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import com.listen.app.R
import com.listen.domain.ResolvedTheme
import com.listen.domain.SchemeId

/** Every scheme in one table. Each entry is a hand-picked seed per brightness, expanded by [expand]. */
object ThemeCatalog {
    private class Seed(
        val primary: Long,
        val secondary: Long,
        val tertiary: Long,
        val background: Long,
        val onBackground: Long,
    )

    private class LightDark(val light: Seed, val dark: Seed)

    private val seeds: Map<SchemeId, LightDark> = mapOf(
        SchemeId.Classic to LightDark(
            light = Seed(0xFF5B4FE0, 0xFF7A6E9A, 0xFFC2487A, 0xFFFBF8FF, 0xFF1B1A22),
            dark = Seed(0xFFC6BFFF, 0xFFCBC3E6, 0xFFFFB0CB, 0xFF121118, 0xFFE6E1EC),
        ),
        SchemeId.Midnight to LightDark(
            light = Seed(0xFF1F5FBF, 0xFF4F6A8F, 0xFF00897B, 0xFFF6F9FF, 0xFF0F1A2A),
            dark = Seed(0xFF8EC5FF, 0xFFA9C1E3, 0xFF64E3D0, 0xFF0A1020, 0xFFDCE6F5),
        ),
        SchemeId.Paper to LightDark(
            light = Seed(0xFF3D3A35, 0xFF7A6F5E, 0xFFA0522D, 0xFFF7F3EA, 0xFF23201B),
            dark = Seed(0xFFE8E1D3, 0xFFC9BFAE, 0xFFE3A47C, 0xFF1C1A17, 0xFFECE6DA),
        ),
        SchemeId.WarmSunset to LightDark(
            light = Seed(0xFFD9480F, 0xFFB5476B, 0xFFC98A00, 0xFFFFF7F2, 0xFF2A1A14),
            dark = Seed(0xFFFFB38A, 0xFFFFB1C8, 0xFFFFD37A, 0xFF1A110E, 0xFFF5E3DA),
        ),
        SchemeId.Forest to LightDark(
            light = Seed(0xFF2E7D32, 0xFF5D7B5F, 0xFF8D6E3F, 0xFFF5FAF2, 0xFF172117),
            dark = Seed(0xFF8FD694, 0xFFB5CCB4, 0xFFE2C08D, 0xFF0F1610, 0xFFDDE7DA),
        ),
        SchemeId.Deepbook to LightDark(
            light = Seed(0xFF1E6EF3, 0xFF2F6FB5, 0xFF008A3F, 0xFFFFFFFF, 0xFF0A0A0A),
            dark = Seed(0xFF1E6EF3, 0xFF79ADE7, 0xFF07D065, 0xFF000000, 0xFFFFFFFF),
        ),
    )

    @Composable
    fun label(id: SchemeId): String = stringResource(
        when (id) {
            SchemeId.Classic -> R.string.theme_classic
            SchemeId.Dynamic -> R.string.theme_wallpaper
            SchemeId.Midnight -> R.string.theme_midnight
            SchemeId.Paper -> R.string.theme_paper
            SchemeId.WarmSunset -> R.string.theme_sunset
            SchemeId.Forest -> R.string.theme_forest
            SchemeId.Deepbook -> R.string.theme_deepbook
        },
    )

    fun colorScheme(theme: ResolvedTheme, context: Context): ColorScheme {
        val base = when {
            theme.scheme == SchemeId.Dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (theme.dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            else -> {
                val pair = seeds[theme.scheme] ?: seeds.getValue(SchemeId.Classic)
                expand(if (theme.dark) pair.dark else pair.light, theme.dark)
            }
        }
        val scheme = if (theme.trueBlack) obsidian(base) else base
        return if (theme.scheme == SchemeId.Deepbook) deepbookScheme(scheme, theme.dark) else scheme
    }

    private fun expand(seed: Seed, dark: Boolean): ColorScheme {
        val primary = Color(seed.primary)
        val secondary = Color(seed.secondary)
        val tertiary = Color(seed.tertiary)
        val bg = Color(seed.background)
        val fg = Color(seed.onBackground)
        val containerMix = if (dark) 0.30f else 0.18f
        val tintedInk = lerp(fg, primary, 0.35f)
        fun on(color: Color) = if (color.luminance() > 0.4f) Color(0xFF141218) else Color.White
        fun container(color: Color) = lerp(bg, color, containerMix)
        fun onContainer(color: Color) = if (dark) lerp(color, Color.White, 0.55f) else lerp(color, Color.Black, 0.5f)
        fun surface(level: Float) = lerp(bg, tintedInk, level)
        val template = if (dark) darkColorScheme() else lightColorScheme()
        return template.copy(
            primary = primary,
            onPrimary = on(primary),
            primaryContainer = container(primary),
            onPrimaryContainer = onContainer(primary),
            inversePrimary = if (dark) lerp(primary, Color.Black, 0.45f) else lerp(primary, Color.White, 0.5f),
            secondary = secondary,
            onSecondary = on(secondary),
            secondaryContainer = container(secondary),
            onSecondaryContainer = onContainer(secondary),
            tertiary = tertiary,
            onTertiary = on(tertiary),
            tertiaryContainer = container(tertiary),
            onTertiaryContainer = onContainer(tertiary),
            background = bg,
            onBackground = fg,
            surface = bg,
            onSurface = fg,
            surfaceVariant = surface(if (dark) 0.14f else 0.08f),
            onSurfaceVariant = lerp(fg, bg, 0.3f),
            surfaceTint = primary,
            inverseSurface = fg,
            inverseOnSurface = bg,
            outline = lerp(bg, fg, 0.45f),
            outlineVariant = lerp(bg, fg, 0.16f),
            surfaceBright = surface(if (dark) 0.16f else 0f),
            surfaceDim = surface(if (dark) 0f else 0.1f),
            surfaceContainerLowest = if (dark) lerp(bg, Color.Black, 0.4f) else Color.White,
            surfaceContainerLow = surface(0.03f),
            surfaceContainer = surface(0.06f),
            surfaceContainerHigh = surface(0.09f),
            surfaceContainerHighest = surface(0.12f),
        )
    }

    private fun obsidian(dark: ColorScheme): ColorScheme {
        fun lift(level: Float) = lerp(Color.Black, lerp(Color.White, dark.primary, 0.3f), level)
        return dark.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = lift(0.04f),
            surfaceContainer = lift(0.065f),
            surfaceContainerHigh = lift(0.09f),
            surfaceContainerHighest = lift(0.12f),
            surfaceBright = lift(0.16f),
            surfaceVariant = lift(0.12f),
            inverseOnSurface = Color.Black,
        )
    }

    /** Deepbook's neutral ladder is flatter and more opaque than [expand] derives. */
    private fun deepbookScheme(base: ColorScheme, dark: Boolean): ColorScheme = if (dark) base.copy(
        background = Color(0xFF000000),
        surface = Color(0xFF000000),
        surfaceContainerLowest = Color(0xFF070707),
        surfaceContainerLow = Color(0xFF0F0F0F),
        surfaceContainer = Color(0xFF141414),
        surfaceContainerHigh = Color(0xFF141414),
        surfaceContainerHighest = Color(0xFF1C1C1C),
        surfaceVariant = Color(0xFF141414),
        onSurfaceVariant = Color(0x99FFFFFF),
        outline = Color(0x33FFFFFF),
        outlineVariant = Color(0x14FFFFFF),
        primaryContainer = Color(0x331E6EF3),
        error = Color(0xFFF6465D),
    ) else base.copy(
        background = Color(0xFFFFFFFF),
        surface = Color(0xFFFFFFFF),
        surfaceContainerLowest = Color(0xFFEDEDED),
        surfaceContainerLow = Color(0xFFFAFAFA),
        surfaceContainer = Color(0xFFF5F5F5),
        surfaceContainerHigh = Color(0xFFF5F5F5),
        surfaceContainerHighest = Color(0xFFEDEDED),
        onSurfaceVariant = Color(0x99000000),
        outline = Color(0x33000000),
        outlineVariant = Color(0x14000000),
        primaryContainer = Color(0x1F1E6EF3),
        error = Color(0xFFD92D43),
    )
}
