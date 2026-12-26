package com.example.ui.components

import androidx.annotation.OptIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.cubicmusic.extensions.CanvasAsset
import com.example.ui.theme.PlayerSurfaceStyle
import com.example.ui.theme.VisualizerStyle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders the full-bleed player surface backdrop:
 * - When [canvasEnabled] is true and [canvasAsset] provides a looping MP4/WebM URL, mounts a
 *   muted looping Media3 [ExoPlayer] released safely via [DisposableEffect].
 * - When [surfaceStyle] is [PlayerSurfaceStyle.LIQUID], layers blurred cover artwork and
 *   smooth animated dual-prism liquid gradient orbs.
 * - Always applies a legible dark scrim so typography & transport controls remain high-contrast.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerSurfaceBackdrop(
    surfaceStyle: PlayerSurfaceStyle,
    canvasEnabled: Boolean,
    canvasAsset: CanvasAsset?,
    artworkUri: String?,
    isPlaying: Boolean,
    artworkPalette: com.example.ui.theme.ArtworkPaletteColors? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val primaryColor = artworkPalette?.primary ?: MaterialTheme.colorScheme.primary
    val secondaryColor = artworkPalette?.secondary ?: MaterialTheme.colorScheme.secondary
    val tertiaryColor = artworkPalette?.tertiary ?: MaterialTheme.colorScheme.tertiary
    val tintBase = artworkPalette?.containerTint ?: artworkPalette?.primary ?: Color(0xFF282828)
    val bgColor = MaterialTheme.colorScheme.background

    val videoUrl = if (canvasEnabled) canvasAsset?.videoUrl?.takeIf { it.isNotBlank() } else null

    Box(modifier = modifier.fillMaxSize().background(bgColor)) {
        // 1. Muted looping Canvas video background (when available & enabled)
        if (videoUrl != null) {
            val canvasPlayer = remember(videoUrl) {
                ExoPlayer.Builder(context).build().apply {
                    volume = 0f
                    repeatMode = Player.REPEAT_MODE_ONE
                    setMediaItem(MediaItem.fromUri(videoUrl))
                    prepare()
                    playWhenReady = true
                }
            }
            LaunchedEffect(canvasPlayer, isPlaying) {
                canvasPlayer.playWhenReady = isPlaying
            }
            DisposableEffect(canvasPlayer) {
                onDispose {
                    runCatching {
                        canvasPlayer.stop()
                        canvasPlayer.release()
                    }
                }
            }

            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        player = canvasPlayer
                    }
                },
                update = { view ->
                    if (view.player !== canvasPlayer) {
                        view.player = canvasPlayer
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.55f)
                    .testTag("canvas_video_backdrop"),
            )
        } else if (!artworkUri.isNullOrBlank() && surfaceStyle == PlayerSurfaceStyle.LIQUID) {
            AsyncImage(
                model = artworkUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(18.dp)
                    .alpha(0.42f),
            )
        }

        // 2. Smooth radial artwork-tinted backdrop fading cleanly into #161616 -> #121212
        val midCanvas = Color(0xFF161616)
        val deepCanvas = Color(0xFF121212)
        when (surfaceStyle) {
            PlayerSurfaceStyle.LIQUID -> {
                LiquidAtmosphericOrbs(
                    primaryColor = primaryColor,
                    secondaryColor = secondaryColor,
                    tertiaryColor = tertiaryColor,
                    isPlaying = isPlaying,
                )
            }
            PlayerSurfaceStyle.ALTERNATIVE -> {
                val radialTint = androidx.compose.ui.graphics.lerp(midCanvas, tintBase, 0.72f)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(midCanvas, deepCanvas),
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to radialTint.copy(alpha = 0.88f),
                                0.45f to androidx.compose.ui.graphics.lerp(radialTint, midCanvas, 0.62f).copy(alpha = 0.68f),
                                0.82f to midCanvas.copy(alpha = 0.25f),
                                1.0f to Color.Transparent,
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.20f),
                            radius = size.maxDimension * 0.85f,
                        ),
                    )
                }
            }
            PlayerSurfaceStyle.STANDARD -> {
                val radialTint = androidx.compose.ui.graphics.lerp(midCanvas, tintBase, 0.78f)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to midCanvas,
                                0.60f to deepCanvas,
                                1.0f to deepCanvas,
                            ),
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to radialTint.copy(alpha = 0.92f),
                                0.42f to androidx.compose.ui.graphics.lerp(radialTint, midCanvas, 0.55f).copy(alpha = 0.72f),
                                0.78f to midCanvas.copy(alpha = 0.28f),
                                1.0f to Color.Transparent,
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.18f),
                            radius = size.maxDimension * 0.88f,
                        ),
                    )
                }
            }
        }

        // 3. Subtle legibility scrim so typography & controls stay crisp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = if (surfaceStyle == PlayerSurfaceStyle.LIQUID) 0.28f else 0.10f),
                            0.55f to Color.Black.copy(alpha = if (surfaceStyle == PlayerSurfaceStyle.LIQUID) 0.48f else 0.22f),
                            1.0f to deepCanvas.copy(alpha = 0.96f),
                        ),
                    ),
                ),
        )
    }
}

@Composable
private fun LiquidAtmosphericOrbs(
    primaryColor: Color,
    secondaryColor: Color,
    tertiaryColor: Color,
    isPlaying: Boolean,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "liquid_orbs")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isPlaying) 9000 else 18000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "liquid_phase",
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val orb1 = Offset(
            x = w * (0.28f + 0.18f * cos(phase)),
            y = h * (0.24f + 0.12f * sin(phase)),
        )
        val orb2 = Offset(
            x = w * (0.74f + 0.16f * sin(phase * 0.8f)),
            y = h * (0.58f + 0.14f * cos(phase * 0.8f)),
        )
        val orb3 = Offset(
            x = w * (0.48f + 0.22f * cos(phase * 1.3f)),
            y = h * (0.76f + 0.10f * sin(phase * 1.3f)),
        )

        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(primaryColor.copy(alpha = 0.36f), Color.Transparent),
                center = orb1,
                radius = size.maxDimension * 0.62f,
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(secondaryColor.copy(alpha = 0.30f), Color.Transparent),
                center = orb2,
                radius = size.maxDimension * 0.58f,
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(tertiaryColor.copy(alpha = 0.22f), Color.Transparent),
                center = orb3,
                radius = size.maxDimension * 0.48f,
            ),
        )
    }
}

/**
 * Multi-mode audio visualizer supporting:
 * - [VisualizerStyle.SPECTRUM_BARS]: Classic studio dual-gradient vertical frequency bars
 * - [VisualizerStyle.MIRROR_WAVE]: Smooth symmetric oscilloscope ribbon wave
 * - [VisualizerStyle.RADIAL_PULSE]: Circular orbital harmonic pulses
 * - [VisualizerStyle.OFF]: Hidden
 *
 * Uses live hardware FFT from `VisualizerHelper` whenever `isHardwareActive` is true, and
 * falls back seamlessly to a playback-synced harmonic level envelope with zero AudioFlinger errors.
 */
@Composable
fun MultiModeAudioVisualizer(
    style: VisualizerStyle,
    hardwareBands: FloatArray,
    isHardwareActive: Boolean,
    isPlaying: Boolean,
    onCycleStyle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (style == VisualizerStyle.OFF) return

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary

    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, isHardwareActive) {
        if (!isHardwareActive && isPlaying) {
            while (true) {
                phase = (phase + 0.22f) % 628.3f
                delay(45L)
            }
        }
    }

    val bands = remember(hardwareBands, isHardwareActive, isPlaying, phase) {
        if (isHardwareActive) {
            hardwareBands
        } else if (!isPlaying) {
            FloatArray(24) { 0.09f }
        } else {
            FloatArray(24) { idx ->
                val norm = idx / 23f
                val envelope = 1f - kotlin.math.abs(norm - 0.5f) * 0.72f
                val wave1 = sin(phase + idx * 0.58f)
                val wave2 = cos(phase * 1.45f - idx * 0.34f)
                val wave3 = sin(phase * 0.72f + idx * 0.91f)
                val combined = (0.48f + 0.24f * wave1 + 0.18f * wave2 + 0.14f * wave3) * envelope
                combined.coerceIn(0.10f, 0.98f)
            }
        }
    }

    val heightDp = if (style == VisualizerStyle.RADIAL_PULSE) 76.dp else 44.dp

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCycleStyle() }
            .testTag("now_playing_visualizer_canvas"),
    ) {
        when (style) {
            VisualizerStyle.SPECTRUM_BARS -> {
                val count = bands.size.coerceAtLeast(1)
                val gap = 5.dp.toPx()
                val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                for (i in 0 until count) {
                    val amp = bands[i].coerceIn(0.08f, 1f)
                    val barHeight = size.height * amp
                    val x = i * (barWidth + gap)
                    val y = (size.height - barHeight) / 2f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(primaryColor, secondaryColor),
                        ),
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                    )
                }
            }

            VisualizerStyle.MIRROR_WAVE -> {
                val count = bands.size.coerceAtLeast(2)
                val midY = size.height / 2f
                val stepX = size.width / (count - 1)
                val upperPath = Path()
                val lowerPath = Path()

                for (i in 0 until count) {
                    val x = i * stepX
                    val offset = (bands[i].coerceIn(0.06f, 1f) * (size.height * 0.44f))
                    if (i == 0) {
                        upperPath.moveTo(x, midY - offset)
                        lowerPath.moveTo(x, midY + offset)
                    } else {
                        val prevX = (i - 1) * stepX
                        val ctrlX = (prevX + x) / 2f
                        val prevOffset = (bands[i - 1].coerceIn(0.06f, 1f) * (size.height * 0.44f))
                        upperPath.cubicTo(ctrlX, midY - prevOffset, ctrlX, midY - offset, x, midY - offset)
                        lowerPath.cubicTo(ctrlX, midY + prevOffset, ctrlX, midY + offset, x, midY + offset)
                    }
                }

                // Baseline axis
                drawLine(
                    color = primaryColor.copy(alpha = 0.22f),
                    start = Offset(0f, midY),
                    end = Offset(size.width, midY),
                    strokeWidth = 1.dp.toPx(),
                )
                drawPath(
                    path = upperPath,
                    brush = Brush.horizontalGradient(listOf(primaryColor, tertiaryColor, secondaryColor)),
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                )
                drawPath(
                    path = lowerPath,
                    brush = Brush.horizontalGradient(listOf(secondaryColor, primaryColor, tertiaryColor)),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            VisualizerStyle.RADIAL_PULSE -> {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = (size.minDimension * 0.26f).coerceAtLeast(10f)
                val maxExtend = size.minDimension * 0.22f
                val avgEnergy = bands.average().toFloat().coerceIn(0.08f, 1f)

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primaryColor.copy(alpha = 0.35f * avgEnergy), Color.Transparent),
                        center = center,
                        radius = baseRadius + maxExtend * 1.4f,
                    ),
                    radius = baseRadius + maxExtend * 1.4f,
                    center = center,
                )

                val count = bands.size
                for (i in 0 until count) {
                    val angle = (2.0 * PI * i / count).toFloat()
                    val amp = bands[i].coerceIn(0.08f, 1f)
                    val innerR = baseRadius
                    val outerR = baseRadius + maxExtend * amp
                    val start = Offset(
                        center.x + innerR * cos(angle),
                        center.y + innerR * sin(angle),
                    )
                    val end = Offset(
                        center.x + outerR * cos(angle),
                        center.y + outerR * sin(angle),
                    )
                    drawLine(
                        color = if (i % 2 == 0) primaryColor else secondaryColor,
                        start = start,
                        end = end,
                        strokeWidth = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // Side resonance wings so wide player width feels balanced
                val wingCount = 6
                for (w in 0 until wingCount) {
                    val amp = bands[(w * 3) % bands.size].coerceIn(0.1f, 1f)
                    val h = size.height * 0.55f * amp
                    val xLeft = center.x - baseRadius - maxExtend - 18.dp.toPx() - w * 12.dp.toPx()
                    val xRight = center.x + baseRadius + maxExtend + 18.dp.toPx() + w * 12.dp.toPx()
                    if (xLeft > 6f) {
                        drawLine(
                            color = tertiaryColor.copy(alpha = 0.65f),
                            start = Offset(xLeft, center.y - h / 2f),
                            end = Offset(xLeft, center.y + h / 2f),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    if (xRight < size.width - 6f) {
                        drawLine(
                            color = tertiaryColor.copy(alpha = 0.65f),
                            start = Offset(xRight, center.y - h / 2f),
                            end = Offset(xRight, center.y + h / 2f),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }

            VisualizerStyle.OFF -> Unit
        }
    }
}
