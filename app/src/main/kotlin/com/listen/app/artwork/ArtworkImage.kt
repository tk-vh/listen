package com.listen.app.artwork

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.listen.app.ui.LocalAppGraph
import com.listen.app.visuals.ArtPalette
import com.listen.domain.ArtKey

/** A track's own embedded cover, or its deterministic gradient when the file has none. */
@Composable
fun ArtworkImage(
    art: ArtKey?,
    modifier: Modifier = Modifier,
    size: ArtSize = ArtSize.Thumb,
    shape: Shape = RoundedCornerShape(10.dp),
) {
    val repository = LocalAppGraph.current.artwork
    // produceState keeps the previous value when its keys change, so the producer always assigns
    // the value for the current key; the initial peek only covers the first composition.
    val bitmap by produceState<ImageBitmap?>(art?.let { repository.peek(it, size)?.asImageBitmap() }, art, size) {
        value = art?.let { key ->
            repository.peek(key, size)?.asImageBitmap() ?: repository.bitmap(key, size)?.asImageBitmap()
        }
    }
    val fallback = remember(art?.track) {
        art?.track?.let(ArtPalette::fallback)?.let { Brush.linearGradient(listOf(it.primary, it.deep)) }
            ?: Brush.linearGradient(listOf(Color.Gray, Color.DarkGray))
    }
    Box(modifier.clip(shape).background(fallback), contentAlignment = Alignment.Center) {
        Crossfade(targetState = bitmap, animationSpec = tween(180), label = "artwork") { image ->
            if (image != null) {
                Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(
                    Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxSize(0.36f),
                )
            }
        }
    }
}
