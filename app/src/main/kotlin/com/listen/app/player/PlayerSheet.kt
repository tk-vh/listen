package com.listen.app.player

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.MotionPhotosPaused
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.R
import com.listen.app.artwork.ArtSize
import com.listen.app.artwork.ArtworkImage
import com.listen.app.theme.tabular
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.rememberFrameClock
import com.listen.app.visuals.ArtPalette
import com.listen.app.visuals.NowPlayingBackdrop
import com.listen.domain.ArtistName
import com.listen.domain.PlayMode
import com.listen.domain.SleepView
import com.listen.domain.TrackId
import com.listen.playback.PlaybackState
import com.listen.playback.Player
import com.listen.playback.QueueRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 0 is the floating mini player, 1 is full-screen Now Playing. Gestures and animations share one mutex. */
@Stable
class PlayerSheetState(initial: Float) {
    var fraction by mutableFloatStateOf(initial)
        private set
    var isExpanded by mutableStateOf(initial == 1f)
        private set
    /** Full-screen cover visibility. Swipe up on Now Playing toggles it so the aurora shows. */
    var artVisible by mutableStateOf(true)
        private set
    /** Whether the aurora keeps animating. Pausing freezes the shader and stops spectrum capture. */
    var animationPlaying by mutableStateOf(true)
        private set
    /** Lyrics painted over the aurora in place of the cover. */
    var lyricsVisible by mutableStateOf(false)
        private set
    internal var travelPx = 1f

    fun toggleArt() {
        artVisible = !artVisible
    }

    fun toggleAnimation() {
        animationPlaying = !animationPlaying
    }

    fun toggleLyrics() {
        lyricsVisible = !lyricsVisible
    }

    internal val draggable = DraggableState { delta -> fraction = (fraction - delta / travelPx).coerceIn(0f, 1f) }

    suspend fun expand() = animateTo(true)
    suspend fun collapse() = animateTo(false)

    internal suspend fun settle(velocityPx: Float) = animateTo(
        when {
            velocityPx < -900f -> true
            velocityPx > 900f -> false
            else -> fraction > 0.5f
        },
        velocityPx,
    )

    internal suspend fun followBack(progress: Float) = draggable.drag { fraction = 1f - 0.12f * progress }

    private suspend fun animateTo(expanded: Boolean, velocityPx: Float = 0f) {
        isExpanded = expanded
        draggable.drag {
            animate(
                initialValue = fraction,
                targetValue = if (expanded) 1f else 0f,
                initialVelocity = -velocityPx / travelPx,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 340f),
            ) { value, _ -> fraction = value.coerceIn(0f, 1f) }
        }
    }

    companion object {
        val Saver = Saver<PlayerSheetState, Any>(
            save = { booleanArrayOf(it.isExpanded, it.artVisible, it.animationPlaying, it.lyricsVisible) },
            restore = { saved ->
                when (saved) {
                    is BooleanArray -> PlayerSheetState(if (saved[0]) 1f else 0f).apply {
                        artVisible = saved.getOrElse(1) { true }
                        animationPlaying = saved.getOrElse(2) { true }
                        lyricsVisible = saved.getOrElse(3) { false }
                    }
                    is Boolean -> PlayerSheetState(if (saved) 1f else 0f)
                    else -> PlayerSheetState(0f)
                }
            },
        )
    }
}

@Composable
fun rememberPlayerSheetState(): PlayerSheetState = rememberSaveable(saver = PlayerSheetState.Saver) { PlayerSheetState(0f) }

/** Screen-space rectangles the morph interpolates between. */
private class SheetGeometry(val mini: Rect, val full: Rect, val miniArt: Rect, val fullArt: Rect)

private fun Modifier.morph(fraction: () -> Float, from: Rect, to: Rect): Modifier = layout { measurable, _ ->
    val rect = lerp(from, to, fraction())
    val placeable = measurable.measure(Constraints.fixed(rect.width.roundToInt().coerceAtLeast(0), rect.height.roundToInt().coerceAtLeast(0)))
    layout(placeable.width, placeable.height) { placeable.place(rect.left.roundToInt(), rect.top.roundToInt()) }
}

/** Lays content out at a fixed screen rect regardless of the clipping window it is shown through. */
private fun Modifier.pinned(window: () -> Rect, to: Rect): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints.fixed(to.width.roundToInt(), to.height.roundToInt()))
    layout(constraints.maxWidth, constraints.maxHeight) {
        val w = window()
        placeable.place((to.left - w.left).roundToInt(), (to.top - w.top).roundToInt())
    }
}

/** Vertical fling on the Now Playing surface: up toggles the cover, down collapses the sheet. */
private fun Modifier.verticalSwipe(
    enabled: Boolean,
    onSwipeUp: () -> Unit,
    onSwipeDown: () -> Unit,
): Modifier = if (!enabled) this else pointerInput(enabled) {
    val threshold = 56.dp.toPx()
    var total = 0f
    detectVerticalDragGestures(
        onDragStart = { total = 0f },
        onDragCancel = { total = 0f },
        onDragEnd = {
            val travelled = total
            total = 0f
            when {
                travelled <= -threshold -> onSwipeUp()
                travelled >= threshold -> onSwipeDown()
            }
        },
        onVerticalDrag = { change, amount ->
            total += amount
            change.consume()
        },
    )
}

private enum class PlayerPanel { Queue, Sleep }

@Composable
fun PlayerSheet(
    sheet: PlayerSheetState,
    bottomReserve: Dp,
    onOpenArtist: (ArtistName) -> Unit,
    onEditTags: (TrackId) -> Unit,
) {
    val graph = LocalAppGraph.current
    val player = graph.player
    val playback = player.state.collectAsStateWithLifecycle()
    val current = playback.value.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(current == null) { if (current == null && sheet.isExpanded) sheet.collapse() }
    PredictiveBackHandler(enabled = sheet.isExpanded && current != null && !sheet.lyricsVisible) { events ->
        try {
            events.collect { sheet.followBack(it.progress) }
            scope.launch { sheet.collapse() }
        } catch (e: CancellationException) {
            scope.launch { sheet.expand() }
            throw e
        }
    }
    BackHandler(enabled = sheet.isExpanded && sheet.lyricsVisible) { sheet.toggleLyrics() }
    if (current == null) return
    LightOnDarkBars(enabled = sheet.isExpanded)

    val art = current.track.art
    val palette by produceState(graph.artwork.peekPalette(art) ?: ArtPalette.fallback(art.track), art) {
        value = graph.artwork.palette(art)
    }
    val miniSwipe = rememberSkipSwipe(onNext = player::next, onPrevious = player::previous)
    val artSwipe = rememberSkipSwipe(onNext = player::next, onPrevious = player::previous)
    val showFull by remember { derivedStateOf { sheet.fraction > 0f } }
    val showMini by remember { derivedStateOf { sheet.fraction < 1f } }
    val artShown = !sheet.isExpanded || (sheet.artVisible && !sheet.lyricsVisible)
    val artAlpha by animateFloatAsState(if (artShown) 1f else 0f, tween(280), label = "artAlpha")
    val miniColor = lerp(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.primary, 0.12f)
    val accent = MaterialTheme.colorScheme.primary

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
        val geometry = remember(constraints.maxWidth, constraints.maxHeight, bottomReserve, statusTop) {
            with(density) {
                val width = constraints.maxWidth.toFloat()
                val height = constraints.maxHeight.toFloat()
                val miniHeight = 64.dp.toPx()
                val miniBottom = height - bottomReserve.toPx() - 8.dp.toPx()
                val mini = Rect(10.dp.toPx(), miniBottom - miniHeight, width - 10.dp.toPx(), miniBottom)
                val miniArt = Rect(Offset(mini.left + 8.dp.toPx(), mini.top + 8.dp.toPx()), Size(48.dp.toPx(), 48.dp.toPx()))
                val artSize = minOf(width - 64.dp.toPx(), height * 0.42f)
                val fullArt = Rect(Offset((width - artSize) / 2, statusTop + 72.dp.toPx()), Size(artSize, artSize))
                SheetGeometry(mini, Rect(0f, 0f, width, height), miniArt, fullArt)
            }
        }
        sheet.travelPx = geometry.mini.top.coerceAtLeast(1f)
        val fraction = { sheet.fraction }
        val window = { lerp(geometry.mini, geometry.full, sheet.fraction) }

        Box(
            Modifier
                .morph(fraction, geometry.mini, geometry.full)
                .graphicsLayer {
                    val f = sheet.fraction
                    shape = RoundedCornerShape(lerp(22.dp.toPx(), 0f, f))
                    clip = true
                    shadowElevation = lerp(14.dp.toPx(), 0f, f)
                }
                .drawBehind { drawRect(lerp(miniColor, palette.deep, sheet.fraction)) }
                .draggable(sheet.draggable, Orientation.Vertical, onDragStopped = { sheet.settle(it) })
                .skipSwipe(miniSwipe, enabled = !sheet.isExpanded)
                .clickable(enabled = !sheet.isExpanded, interactionSource = null, indication = null) {
                    scope.launch { sheet.expand() }
                },
        ) {
            if (showFull) {
                Box(Modifier.pinned(window, geometry.full).graphicsLayer { alpha = ((sheet.fraction - 0.1f) / 0.5f).coerceIn(0f, 1f) }) {
                    NowPlayingBackdrop(playback, palette, geometry.fullArt.center, running = sheet.animationPlaying)
                    NowPlaying(
                        playback = playback,
                        row = current,
                        fullArt = geometry.fullArt,
                        player = player,
                        expanded = sheet.isExpanded,
                        artVisible = sheet.artVisible,
                        animationPlaying = sheet.animationPlaying,
                        lyricsVisible = sheet.lyricsVisible,
                        onToggleArt = { sheet.toggleArt() },
                        onToggleAnimation = { sheet.toggleAnimation() },
                        onToggleLyrics = { sheet.toggleLyrics() },
                        onCollapse = { scope.launch { sheet.collapse() } },
                        onOpenArtist = onOpenArtist,
                        onEditTags = onEditTags,
                    )
                }
            }
            if (showMini) {
                MiniPlayer(
                    playback = playback,
                    row = current,
                    player = player,
                    accent = accent,
                    modifier = Modifier
                        .pinned(window, geometry.mini)
                        .graphicsLayer {
                            alpha = (1f - sheet.fraction * 4f).coerceIn(0f, 1f) * (1f - 0.5f * miniSwipe.progress)
                            translationX = miniSwipe.offset
                        },
                )
            }
        }

        ArtworkImage(
            art = art,
            size = ArtSize.Large,
            shape = RoundedCornerShape(0.dp),
            modifier = Modifier
                .morph(fraction, geometry.miniArt, geometry.fullArt)
                .graphicsLayer {
                    val f = sheet.fraction
                    val breathe = if (playback.value.isPlaying) 1f else 0.86f
                    val s = lerp(1f, breathe, f) * lerp(0.9f, 1f, artAlpha)
                    scaleX = s
                    scaleY = s
                    translationX = miniSwipe.offset + artSwipe.offset
                    translationY = -(1f - artAlpha) * geometry.fullArt.height * 0.3f
                    rotationZ = artSwipe.offset / size.width * 6f
                    alpha = artAlpha * (1f - 0.4f * artSwipe.progress)
                    shape = RoundedCornerShape(lerp(10.dp.toPx(), 26.dp.toPx(), f))
                    clip = true
                    shadowElevation = lerp(0f, 28.dp.toPx(), f) * artAlpha
                }
                // When the cover is hidden, drop its gestures so swipes reach the surface behind it.
                .then(
                    if (!artShown) {
                        Modifier
                    } else if (sheet.isExpanded) {
                        Modifier
                            .verticalSwipe(
                                enabled = true,
                                onSwipeUp = { sheet.toggleArt() },
                                onSwipeDown = { scope.launch { sheet.collapse() } },
                            )
                            .skipSwipe(artSwipe, enabled = true)
                            .clickable(interactionSource = null, indication = null) { player.toggle() }
                    } else {
                        Modifier
                            .draggable(sheet.draggable, Orientation.Vertical, onDragStopped = { sheet.settle(it) })
                            .clickable(interactionSource = null, indication = null) { scope.launch { sheet.expand() } }
                    },
                ),
        )
    }
}

/** The expanded player is always dark, so the system bar icons turn light while it is open. */
@Composable
private fun LightOnDarkBars(enabled: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val themeIsLight = MaterialTheme.colorScheme.background.luminance() > 0.5f
    DisposableEffect(window, enabled, themeIsLight) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val light = themeIsLight && !enabled
        bars.isAppearanceLightStatusBars = light
        bars.isAppearanceLightNavigationBars = light
        onDispose {
            bars.isAppearanceLightStatusBars = themeIsLight
            bars.isAppearanceLightNavigationBars = themeIsLight
        }
    }
}

@Composable
private fun MiniPlayer(playback: State<PlaybackState>, row: QueueRow, player: Player, accent: Color, modifier: Modifier) {
    val state = playback.value
    val clock = rememberFrameClock(running = state.isPlaying)
    val haptics = LocalHapticFeedback.current
    Row(
        modifier
            .drawWithContent {
                drawContent()
                clock.value
                val progress = playback.value.progress
                val duration = progress.durationMs
                if (duration > 0) {
                    val f = progress.positionAt(SystemClock.elapsedRealtime()).toFloat() / duration
                    val y = size.height - 1.5.dp.toPx()
                    drawLine(accent.copy(alpha = 0.18f), Offset(16.dp.toPx(), y), Offset(size.width - 16.dp.toPx(), y), 2.dp.toPx())
                    drawLine(accent, Offset(16.dp.toPx(), y), Offset(16.dp.toPx() + (size.width - 32.dp.toPx()) * f, y), 2.dp.toPx())
                }
            }
            .padding(start = 68.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                row.track.artist ?: stringResource(R.string.unknown_artist),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            player.toggle()
        }) {
            Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = stringResource(if (state.isPlaying) R.string.pause else R.string.play))
        }
        IconButton(onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            player.next()
        }) { Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.next)) }
    }
}

@Composable
private fun NowPlaying(
    playback: State<PlaybackState>,
    row: QueueRow,
    fullArt: Rect,
    player: Player,
    expanded: Boolean,
    artVisible: Boolean,
    animationPlaying: Boolean,
    lyricsVisible: Boolean,
    onToggleArt: () -> Unit,
    onToggleAnimation: () -> Unit,
    onToggleLyrics: () -> Unit,
    onCollapse: () -> Unit,
    onOpenArtist: (ArtistName) -> Unit,
    onEditTags: (TrackId) -> Unit,
) {
    val graph = LocalAppGraph.current
    val state = playback.value
    val haptics = LocalHapticFeedback.current
    var panel by remember { mutableStateOf<PlayerPanel?>(null) }
    val artBottom = with(LocalDensity.current) { fullArt.bottom.toDp() }
    val topUnderBar = with(LocalDensity.current) { fullArt.top.toDp() } + 12.dp
    val topPad by animateDpAsState(if (artVisible && !lyricsVisible) artBottom + 28.dp else topUnderBar, tween(320), label = "topPad")

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f)))
                .verticalSwipe(enabled = expanded, onSwipeUp = onToggleArt, onSwipeDown = onCollapse),
        ) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.collapse), modifier = Modifier.size(32.dp)) }
                Spacer(Modifier.size(48.dp))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.now_playing_label), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f))
                    Text(
                        stringResource(R.string.queue_position, state.currentIndex + 1, state.queue.size),
                        style = MaterialTheme.typography.labelLarge.tabular(),
                    )
                }
                IconButton(onClick = onToggleAnimation) {
                    Icon(
                        if (animationPlaying) Icons.Rounded.MotionPhotosOn else Icons.Rounded.MotionPhotosPaused,
                        contentDescription = stringResource(if (animationPlaying) R.string.pause_visualizer else R.string.resume_visualizer),
                        modifier = Modifier.size(22.dp),
                    )
                }
                IconButton(onClick = onToggleArt) {
                    Icon(
                        if (artVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = stringResource(if (artVisible) R.string.hide_cover else R.string.show_cover),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(top = topPad)
                    .navigationBarsPadding()
                    .padding(vertical = 8.dp),
            ) {
                if (lyricsVisible) {
                    LyricsOverlay(row.track.id, state, Modifier.weight(1f).fillMaxWidth())
                } else {
                    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp)) {
                        TitleBlock(row, graph.playlists.favorites.collectAsStateWithLifecycle().value.contains(row.track.id), onOpenArtist) { favorite ->
                            graph.appScope.launch { graph.playlists.setFavorite(listOf(row.track.id), favorite) }
                        }
                        Spacer(Modifier.weight(1f))
                        ElasticScrubber(state.progress, state.isPlaying, onSeek = player::seekTo)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            PlayModeButton(state.mode) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                player.setMode(state.mode.next())
                            }
                            IconButton(onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                player.previous()
                            }, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, contentDescription = stringResource(R.string.previous), modifier = Modifier.size(40.dp)) }
                            PlayPauseButton(state.isPlaying) {
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                player.toggle()
                            }
                            IconButton(onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                player.next()
                            }, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.next), modifier = Modifier.size(40.dp)) }
                            SleepButton(state.sleep) { panel = PlayerPanel.Sleep }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                    val next = state.queue.getOrNull(state.currentIndex + 1)
                    TextButton(onClick = { panel = PlayerPanel.Queue }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.size(8.dp))
                        Text(
                            next?.let { stringResource(R.string.next_track, it.track.title) } ?: stringResource(R.string.queue),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    IconButton(onClick = onToggleLyrics) {
                        Icon(
                            Icons.Rounded.Lyrics,
                            contentDescription = stringResource(R.string.lyrics),
                            tint = if (lyricsVisible) MaterialTheme.colorScheme.primary else Color.White,
                        )
                    }
                    TextButton(onClick = { onEditTags(row.track.id) }) {
                        Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.edit_tags), tint = Color.White)
//                        Spacer(Modifier.size(8.dp))
//                        Text(stringResource(R.string.edit_tags), color = Color.White)
                    }
                }
            }
        }
    }

    when (panel) {
        PlayerPanel.Queue -> QueueSheet(state, player) { panel = null }
        PlayerPanel.Sleep -> SleepTimerSheet(state.sleep, player) { panel = null }
        null -> Unit
    }
}

@Composable
private fun TitleBlock(row: QueueRow, favorite: Boolean, onOpenArtist: (ArtistName) -> Unit, onFavorite: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val heartScale = remember { Animatable(1f) }
    var chooseArtist by remember { mutableStateOf(false) }
    val artists = row.track.artists
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            AnimatedContent(row.track.title, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "title") { title ->
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1600),
                )
            }
            Box {
                Text(
                    row.track.artist ?: stringResource(R.string.unknown_artist),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = artists.isNotEmpty()) {
                            if (artists.size == 1) onOpenArtist(artists.single()) else chooseArtist = true
                        }
                        .padding(vertical = 2.dp),
                )
                DropdownMenu(expanded = chooseArtist, onDismissRequest = { chooseArtist = false }) {
                    artists.forEach { artist ->
                        DropdownMenuItem(text = { Text(artist.display) }, onClick = {
                            chooseArtist = false
                            onOpenArtist(artist)
                        })
                    }
                }
            }
        }
        IconButton(
            onClick = {
                val next = !favorite
                haptics.performHapticFeedback(if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onFavorite(next)
                scope.launch {
                    heartScale.animateTo(if (next) 1.35f else 0.8f, tween(90))
                    heartScale.animateTo(1f, spring(dampingRatio = 0.32f, stiffness = 420f))
                }
            },
            modifier = Modifier.graphicsLayer {
                scaleX = heartScale.value
                scaleY = heartScale.value
            },
        ) {
            Icon(
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = stringResource(if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites),
                tint = if (favorite) Color(0xFFFF4D7A) else Color.White,
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

@Composable
private fun PlayPauseButton(playing: Boolean, onToggle: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, spring(dampingRatio = 0.45f, stiffness = 700f), label = "playPress")
    Box(
        Modifier
            .size(76.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(Color.White)
            .clickable(interactionSource = interaction, indication = ripple(), onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            playing,
            transitionSpec = { (scaleIn(initialScale = 0.5f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.5f) + fadeOut()) },
            label = "playPause",
        ) { isPlaying ->
            Icon(
                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
                tint = Color.Black,
                modifier = Modifier.size(40.dp),
            )
        }
    }
}

@Composable
private fun PlayModeButton(mode: PlayMode, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        AnimatedContent(mode, transitionSpec = { (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut()) }, label = "mode") { m ->
            Icon(
                when (m) {
                    PlayMode.RepeatAll -> Icons.Rounded.Repeat
                    PlayMode.RepeatOne -> Icons.Rounded.RepeatOne
                    PlayMode.Shuffle -> Icons.Rounded.Shuffle
                },
                contentDescription = stringResource(
                    when (m) {
                        PlayMode.RepeatAll -> R.string.repeat_all
                        PlayMode.RepeatOne -> R.string.repeat_one
                        PlayMode.Shuffle -> R.string.shuffle
                    },
                ),
            )
        }
    }
}

@Composable
private fun SleepButton(view: SleepView, onClick: () -> Unit) {
    BadgedBox(badge = {
        if (view != SleepView.Off) {
            Badge(containerColor = Color.White, contentColor = Color.Black) {
                SleepCountdownText(view, MaterialTheme.typography.labelSmall, compact = true)
            }
        }
    }) {
        IconButton(onClick = onClick) {
            Icon(Icons.Rounded.Bedtime, contentDescription = stringResource(R.string.sleep_timer), tint = if (view != SleepView.Off) Color.White else Color.White.copy(alpha = 0.8f))
        }
    }
}
