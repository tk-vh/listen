package com.listen.app.artwork

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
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
    // Keyed by art: a new track must start from its own cache entry. A remembered state without
    // keys would keep the previous track's bitmap, and the load only running for a null value
    // would then never replace it.
    val state = remember(art, size) { mutableStateOf(art?.let { repository.peek(it, size) }?.asImageBitmap()) }
    LaunchedEffect(art, size) {
        val key = art ?: return@LaunchedEffect
        if (state.value == null) state.value = repository.bitmap(key, size)?.asImageBitmap()
    }
    val bitmap = state.value
    val fallback = remember(art?.track) {
        art?.track?.let(ArtPalette::fallback)?.let { Brush.linearGradient(listOf(it.primary, it.deep)) }
            ?: Brush.linearGradient(listOf(Color.Gray, Color.DarkGray))
    }
    Box(modifier.clip(shape).background(fallback), contentAlignment = Alignment.Center) {
        val image = bitmap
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
