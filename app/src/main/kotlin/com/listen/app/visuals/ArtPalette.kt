package com.listen.app.visuals

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.palette.graphics.Palette
import com.listen.domain.TrackId

/** The four colors a track's visuals are painted with. [deep] is always dark enough to carry white text. */
@Immutable
data class ArtPalette(val primary: Color, val secondary: Color, val accent: Color, val deep: Color) {
    companion object {
        /** Deterministic per track, so art-less songs still each get their own look. */
        fun fallback(id: TrackId): ArtPalette {
            val hue = ((id.raw * -0x61c8864680b583ebL) ushr 40).mod(360).toFloat()
            fun hsv(shift: Float, saturation: Float, value: Float) = Color.hsv((hue + shift).mod(360f), saturation, value)
            return ArtPalette(
                primary = hsv(0f, 0.62f, 0.95f),
                secondary = hsv(48f, 0.55f, 0.82f),
                accent = hsv(-64f, 0.7f, 1f),
                deep = hsv(18f, 0.72f, 0.16f),
            )
        }

        fun from(bitmap: Bitmap, id: TrackId): ArtPalette {
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()
            val base = fallback(id)
            fun pick(vararg swatches: Palette.Swatch?): Color? = swatches.firstOrNull { it != null }?.let { Color(it.rgb) }
            val primary = pick(palette.vibrantSwatch, palette.lightVibrantSwatch, palette.dominantSwatch) ?: base.primary
            val secondary = pick(palette.mutedSwatch, palette.lightMutedSwatch, palette.darkVibrantSwatch) ?: base.secondary
            val accent = pick(palette.lightVibrantSwatch, palette.lightMutedSwatch, palette.vibrantSwatch) ?: base.accent
            val rawDeep = pick(palette.darkMutedSwatch, palette.darkVibrantSwatch, palette.dominantSwatch) ?: base.deep
            val deep = if (rawDeep.luminance() > 0.06f) lerp(rawDeep, Color.Black, 0.6f) else rawDeep
            return ArtPalette(primary, secondary, accent, deep)
        }
    }
}
