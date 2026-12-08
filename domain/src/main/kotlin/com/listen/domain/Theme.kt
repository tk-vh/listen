package com.listen.domain

/** Palette family. Each defines a light and a dark scheme, so every combination with [Brightness] is legal. */
enum class SchemeId(val minSdk: Int = 26) {
    Classic,
    Dynamic(minSdk = 31),
    Midnight,
    Paper,
    WarmSunset,
    Forest,
    Deepbook,
}

/** Obsidian is the dark scheme on true-black surfaces for AMOLED. */
enum class Brightness { System, Light, Dark, Obsidian }

data class ThemeChoice(val scheme: SchemeId = SchemeId.Classic, val brightness: Brightness = Brightness.System) {
    /** A stored Dynamic choice falls back to Classic on devices that lack it. */
    fun resolve(sdkInt: Int, systemDark: Boolean): ResolvedTheme = ResolvedTheme(
        scheme = if (sdkInt >= scheme.minSdk) scheme else SchemeId.Classic,
        dark = when (brightness) {
            Brightness.System -> systemDark
            Brightness.Light -> false
            Brightness.Dark, Brightness.Obsidian -> true
        },
        trueBlack = brightness == Brightness.Obsidian,
    )

    companion object {
        fun available(sdkInt: Int): List<SchemeId> = SchemeId.entries.filter { sdkInt >= it.minSdk }
    }
}

data class ResolvedTheme(val scheme: SchemeId, val dark: Boolean, val trueBlack: Boolean)
