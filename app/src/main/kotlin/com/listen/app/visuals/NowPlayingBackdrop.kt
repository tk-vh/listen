package com.listen.app.visuals

import android.graphics.RuntimeShader
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.rememberFrameClock
import com.listen.domain.SpectrumFrame
import com.listen.domain.SpectrumSmoother
import com.listen.playback.PlaybackState
import com.listen.playback.SpectrumSource
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Full-bleed visuals for the expanded player, driven by the audible spectrum of the current entry
 * and painted with the track's [ArtPalette]. Composing it activates the spectrum tap; leaving
 * composition releases it, so analysis runs only while Now Playing is open.
 *
 * Per frame, only the draw phase runs: the frame clock invalidates drawing, the draw lambda reads
 * the spectrum into preallocated frames, and nothing recomposes or allocates.
 */
@Composable
fun NowPlayingBackdrop(
    playback: State<PlaybackState>,
    palette: ArtPalette,
    focus: Offset,
    running: Boolean,
    modifier: Modifier = Modifier,
) {
    val spectrum = LocalAppGraph.current.spectrum
    DisposableEffect(spectrum, running) {
        val lease = if (running) spectrum.activate() else null
        onDispose { lease?.close() }
    }
    val engine = remember(spectrum) { SpectrumEngine(spectrum) }
    val clock = rememberFrameClock(running = running)
    val colors = PaletteColors(
        primary = animateColorAsState(palette.primary, tween(900), label = "primary"),
        secondary = animateColorAsState(palette.secondary, tween(900), label = "secondary"),
        accent = animateColorAsState(palette.accent, tween(900), label = "accent"),
        deep = animateColorAsState(palette.deep, tween(900), label = "deep"),
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AuroraLayer(clock, engine, playback, colors, focus, modifier)
    } else {
        AuraLayer(clock, engine, playback, colors, palette, focus, modifier)
    }
}

private class PaletteColors(val primary: State<Color>, val secondary: State<Color>, val accent: State<Color>, val deep: State<Color>)

/** Reads and smooths one spectrum frame per display frame. All buffers are allocated once. */
private class SpectrumEngine(private val source: SpectrumSource) {
    private val target = SpectrumFrame()
    val smooth = SpectrumFrame()
    private val smoother = SpectrumSmoother(attackMs = 30f, releaseMs = 240f)
    private var lastNanos = 0L
    var phase = 0f
        private set
    var bass = 0f
        private set
    var mid = 0f
        private set
    var treble = 0f
        private set

    /** Onset with a slower release, so beats read as pulses rather than flicker. */
    var pulse = 0f
        private set

    fun advance(frameNanos: Long, state: PlaybackState) {
        if (frameNanos == lastNanos) return
        val dtMs = if (lastNanos == 0L) 16f else ((frameNanos - lastNanos) / 1_000_000f).coerceIn(0f, 64f)
        lastNanos = frameNanos
        val row = state.current
        val audible = row != null && state.isPlaying &&
            source.read(row.entry, state.progress.positionAt(SystemClock.elapsedRealtime()) * 1000, target)
        smoother.step(if (audible) target else null, dtMs, smooth)
        val n = smooth.bandCount
        bass = average(0, n / 5)
        mid = average(n / 5, n * 3 / 5)
        treble = average(n * 3 / 5, n)
        pulse = maxOf(pulse * exp(-dtMs / 220f), smooth.onset)
        phase += dtMs / 1000f * (0.25f + 0.8f * smooth.rms + 0.6f * bass)
    }

    private fun average(from: Int, to: Int): Float {
        var sum = 0f
        for (i in from until to) sum += smooth.bands[i]
        return if (to > from) sum / (to - from) else 0f
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AuroraLayer(
    clock: State<Long>,
    engine: SpectrumEngine,
    playback: State<PlaybackState>,
    colors: PaletteColors,
    focus: Offset,
    modifier: Modifier,
) {
    val shader = remember { RuntimeShader(AURORA_AGSL) }
    val brush = remember(shader) { ShaderBrush(shader) }
    Spacer(
        modifier.fillMaxSize().drawWithCache {
            shader.setFloatUniform("resolution", size.width, size.height)
            shader.setFloatUniform("focus", focus.x / size.width, focus.y / size.height)
            onDrawBehind {
                engine.advance(clock.value, playback.value)
                shader.setFloatUniform("time", engine.phase)
                shader.setFloatUniform("bass", engine.bass)
                shader.setFloatUniform("mid", engine.mid)
                shader.setFloatUniform("treble", engine.treble)
                shader.setFloatUniform("onset", engine.pulse)
                shader.setColor("c0", colors.primary.value)
                shader.setColor("c1", colors.secondary.value)
                shader.setColor("c2", colors.accent.value)
                shader.setColor("c3", colors.deep.value)
                drawRect(brush)
            }
        },
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun RuntimeShader.setColor(name: String, color: Color) = setFloatUniform(name, color.red, color.green, color.blue)

/** API 26 to 32: layered breathing gradients plus a mirrored spectrum, from the same frames and palette. */
@Composable
private fun AuraLayer(
    clock: State<Long>,
    engine: SpectrumEngine,
    playback: State<PlaybackState>,
    colors: PaletteColors,
    palette: ArtPalette,
    focus: Offset,
    modifier: Modifier,
) {
    Spacer(
        modifier.fillMaxSize().drawWithCache {
            val radius = size.maxDimension * 0.5f
            fun blob(color: Color) = Brush.radialGradient(
                listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0f)),
                center = Offset.Zero,
                radius = radius,
            )
            val blobs = arrayOf(blob(palette.primary), blob(palette.accent), blob(palette.secondary))
            val glow = blob(palette.accent)
            val bars = engine.smooth.bandCount
            val barStep = size.width / (bars * 2)
            onDrawBehind {
                engine.advance(clock.value, playback.value)
                drawRect(colors.deep.value)
                val energy = engine.smooth.rms
                for (i in blobs.indices) {
                    val angle = engine.phase * (0.5f + 0.22f * i) + i * 2.1f
                    val cx = size.width * (0.5f + 0.34f * cos(angle))
                    val cy = size.height * (0.4f + 0.24f * sin(angle * 1.3f))
                    val band = when (i) { 0 -> engine.bass; 1 -> engine.mid; else -> engine.treble }
                    val s = 0.7f + 0.35f * band + 0.2f * engine.pulse
                    translate(cx, cy) {
                        scale(s, s, pivot = Offset.Zero) {
                            drawCircle(blobs[i], radius = radius, center = Offset.Zero, alpha = 0.45f + 0.4f * energy)
                        }
                    }
                }
                translate(focus.x, focus.y) {
                    val s = 0.55f + 0.25f * engine.bass + 0.35f * engine.pulse
                    scale(s, s, pivot = Offset.Zero) {
                        drawCircle(glow, radius = radius, center = Offset.Zero, alpha = 0.25f + 0.5f * engine.pulse)
                    }
                }
                val barColor = colors.accent.value.copy(alpha = 0.32f)
                val maxHeight = size.height * 0.14f
                for (b in 0 until bars) {
                    val h = engine.smooth.bands[b] * maxHeight + 2f
                    val right = size.width / 2 + (b + 0.5f) * barStep
                    val left = size.width - right
                    drawLine(barColor, Offset(right, size.height), Offset(right, size.height - h), strokeWidth = barStep * 0.55f, cap = StrokeCap.Round)
                    drawLine(barColor, Offset(left, size.height), Offset(left, size.height - h), strokeWidth = barStep * 0.55f, cap = StrokeCap.Round)
                }
            }
        },
    )
}

private const val AURORA_AGSL = """
uniform float2 resolution;
uniform float2 focus;
uniform float time;
uniform float bass;
uniform float mid;
uniform float treble;
uniform float onset;
uniform float3 c0;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

// Gradient noise instead of value noise. Gradients at the lattice corners, quintic fade, and a
// rotated octave each step keep the field smooth; value noise left its square lattice visible.
float2 gradient(float2 p) {
    float2 k = float2(dot(p, float2(127.1, 311.7)), dot(p, float2(269.5, 183.3)));
    return -1.0 + 2.0 * fract(float2(sin(k.x), sin(k.y)) * 43758.5453123);
}

float gnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    float a = dot(gradient(i), f);
    float b = dot(gradient(i + float2(1.0, 0.0)), f - float2(1.0, 0.0));
    float c = dot(gradient(i + float2(0.0, 1.0)), f - float2(0.0, 1.0));
    float d = dot(gradient(i + float2(1.0, 1.0)), f - float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * gnoise(p);
        p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 2.03 + float2(17.1, 9.2);
        a *= 0.5;
    }
    return clamp(v * 0.8 + 0.5, 0.0, 1.0);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / resolution;
    float aspect = resolution.x / resolution.y;
    float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5) * 2.2;
    float t = time;

    float2 q = float2(fbm(p + float2(0.0, t * 0.6)), fbm(p + float2(5.2, -t * 0.5)));
    float2 r = float2(fbm(p + 3.0 * q + float2(1.7, 9.2) + 0.4 * t), fbm(p + 3.0 * q + float2(8.3, 2.8) - 0.3 * t));
    float f = fbm(p + (2.2 + 1.6 * bass) * r);

    float3 col = mix(c3, c0, smoothstep(0.2, 0.9, f));
    col = mix(col, c1, smoothstep(0.3, 1.1, length(q)) * (0.45 + 0.35 * mid));
    col = mix(col, c2, smoothstep(0.5, 1.0, r.x * r.y * 2.2 + 0.4 * treble) * 0.55);

    float wave = uv.y + 0.16 * sin(p.x * 1.4 + t * 2.4 + f * 3.0);
    float k = (wave - 0.36) * (7.0 - 3.5 * bass);
    float ribbon = exp(-k * k);
    col += c2 * ribbon * (0.12 + 0.45 * treble + 0.5 * onset);

    float2 toFocus = (uv - focus) * float2(aspect, 1.0);
    float glow = exp(-dot(toFocus, toFocus) * (5.0 - 2.5 * bass));
    col += c0 * glow * (0.18 + 0.3 * bass + 0.45 * onset);

    float vignette = smoothstep(1.25, 0.25, length((uv - 0.5) * float2(1.0, 1.2)) * 1.6);
    col *= mix(0.5, 1.0, vignette);
    col *= mix(0.95, 0.4, smoothstep(0.5, 1.0, uv.y));
    col = mix(c3, col, 0.82);
    return half4(half3(col), 1.0);
}
"""
