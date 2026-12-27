package com.example.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.math.roundToInt
import kotlin.math.sin

private const val YETI_PREFS = "cubic_yeti_pet_prefs"
private const val KEY_YETI_HIDDEN = "yeti_hidden"
private const val KEY_SNOW_ENABLED = "winter_snow_enabled"

private enum class YetiMood {
    IDLE,
    HAPPY,
    DANCE,
    TREAT,
    SLEEPY,
    LOVE,
}

private val YETI_TAP_QUOTES = listOf(
    "Vibing! 🎵",
    "Chilly beats! ❄️",
    "Banger alert!",
    "*happy wiggle*",
    "Stay cozy! ☕",
    "Snow dance!",
)

/**
 * Returns true through December 31, 2026 (23:59:59 local time).
 * After that, the winter frost theme & snowfall turn off automatically.
 */
fun isWinterThemeActive(): Boolean {
    val end = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 31, 23, 59, 59)
        set(Calendar.MILLISECOND, 999)
    }
    return System.currentTimeMillis() <= end.timeInMillis
}

private data class SnowflakeSpec(
    val xFraction: Float,
    val radiusDp: Float,
    val speedFactor: Float,
    val phase: Float,
    val alpha: Float,
    val driftDp: Float,
)

@Composable
fun WinterYetiOverlay(
    isPlaying: Boolean,
    currentTrackId: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(YETI_PREFS, Context.MODE_PRIVATE)
    }
    val winterActive = remember { isWinterThemeActive() }
    var snowEnabled by remember { mutableStateOf(prefs.getBoolean(KEY_SNOW_ENABLED, true)) }
    var isHidden by remember { mutableStateOf(prefs.getBoolean(KEY_YETI_HIDDEN, false)) }
    var mood by remember { mutableStateOf(YetiMood.IDLE) }
    var bubbleText by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var quoteIdx by remember { mutableIntStateOf(0) }
    var lastTrackId by remember { mutableStateOf(currentTrackId) }
    var moodToken by remember { mutableIntStateOf(0) }

    // Greet on track changes while playing
    LaunchedEffect(currentTrackId, isPlaying) {
        if (currentTrackId != null && isPlaying && lastTrackId != null && lastTrackId != currentTrackId) {
            mood = YetiMood.HAPPY
            bubbleText = "Ooh, next jam! 🎧"
            moodToken++
        }
        lastTrackId = currentTrackId
    }

    // Reset temporary moods back to idle
    LaunchedEffect(moodToken) {
        if (moodToken > 0) {
            delay(2_400L)
            mood = YetiMood.IDLE
            bubbleText = null
        }
    }

    // Sleepy after 30s paused
    LaunchedEffect(isPlaying, mood) {
        if (isPlaying) {
            if (mood == YetiMood.SLEEPY) mood = YetiMood.IDLE
        } else if (mood == YetiMood.IDLE) {
            delay(30_000L)
            if (!isPlaying && mood == YetiMood.IDLE) {
                mood = YetiMood.SLEEPY
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxWpx = with(density) { maxWidth.toPx() }
        val maxHpx = with(density) { maxHeight.toPx() }
        val petSizeDp = 72.dp
        val petSizePx = with(density) { petSizeDp.toPx() }
        val minTopPx = with(density) { 48.dp.toPx() }
        val minBottomMarginPx = with(density) { 150.dp.toPx() }

        var offsetX by remember { mutableFloatStateOf((maxWpx - petSizePx - with(density) { 14.dp.toPx() }).coerceAtLeast(8f)) }
        var offsetY by remember { mutableFloatStateOf((maxHpx - petSizePx - minBottomMarginPx).coerceAtLeast(minTopPx)) }

        // 1. Subtle non-touch-blocking winter snowfall (active automatically through Dec 31, 2026)
        if (winterActive && snowEnabled) {
            WinterSnowfallLayer(modifier = Modifier.fillMaxSize())
        }

        // 2. Interactive draggable Yeti pet (or tiny peek restore button)
        if (isHidden) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 144.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0xE60F2233))
                    .border(1.dp, Color(0x667DD3FC), CircleShape)
                    .clickable {
                        isHidden = false
                        prefs.edit().putBoolean(KEY_YETI_HIDDEN, false).apply()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "❄️", fontSize = 18.sp)
            }
        } else {
            val clampedX = offsetX.coerceIn(8f, (maxWpx - petSizePx - 8f).coerceAtLeast(8f))
            val clampedY = offsetY.coerceIn(minTopPx, (maxHpx - petSizePx - 84f).coerceAtLeast(minTopPx))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
                    .pointerInput(maxWpx, maxHpx) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            offsetX = (offsetX + dragAmount.x).coerceIn(8f, (maxWpx - petSizePx - 8f).coerceAtLeast(8f))
                            offsetY = (offsetY + dragAmount.y).coerceIn(minTopPx, (maxHpx - petSizePx - 84f).coerceAtLeast(minTopPx))
                        }
                    },
            ) {
                AnimatedVisibility(
                    visible = bubbleText != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Surface(
                        color = Color(0xF00F2233),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .padding(bottom = 4.dp)
                            .border(1.dp, Color(0x807DD3FC), RoundedCornerShape(999.dp)),
                    ) {
                        Text(
                            text = bubbleText.orEmpty(),
                            color = Color(0xFFE8F7FF),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                AnimatedVisibility(visible = menuOpen) {
                    Surface(
                        color = Color(0xF20F2233),
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .padding(bottom = 6.dp)
                            .widthIn(min = 132.dp)
                            .border(1.dp, Color(0x667DD3FC), RoundedCornerShape(14.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            YetiMenuRow("👋 Pet Yeti") {
                                menuOpen = false
                                mood = YetiMood.LOVE
                                bubbleText = "Yay, pets! 💙"
                                moodToken++
                            }
                            YetiMenuRow("☕ Give Cocoa") {
                                menuOpen = false
                                mood = YetiMood.TREAT
                                bubbleText = "Warm cocoa! ☕"
                                moodToken++
                            }
                            YetiMenuRow("🕺 Snow Dance") {
                                menuOpen = false
                                mood = YetiMood.DANCE
                                bubbleText = "Woohoo! ❄️"
                                moodToken++
                            }
                            if (winterActive) {
                                YetiMenuRow(if (snowEnabled) "❄️ Snow: On" else "❄️ Snow: Off") {
                                    snowEnabled = !snowEnabled
                                    prefs.edit().putBoolean(KEY_SNOW_ENABLED, snowEnabled).apply()
                                    menuOpen = false
                                }
                            }
                            YetiMenuRow("😴 Hide Pet") {
                                menuOpen = false
                                isHidden = true
                                prefs.edit().putBoolean(KEY_YETI_HIDDEN, true).apply()
                            }
                        }
                    }
                }

                Box(contentAlignment = Alignment.TopEnd) {
                    YetiAnimatedSprite(
                        isPlaying = isPlaying,
                        mood = mood,
                        modifier = Modifier
                            .size(petSizeDp)
                            .clickable {
                                val nextQuote = YETI_TAP_QUOTES[quoteIdx % YETI_TAP_QUOTES.size]
                                quoteIdx++
                                mood = YetiMood.HAPPY
                                bubbleText = nextQuote
                                moodToken++
                            },
                    )
                    // Small menu dot
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(0xE60F2233))
                            .border(1.dp, Color(0x887DD3FC), CircleShape)
                            .clickable { menuOpen = !menuOpen },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "⋯",
                            color = Color(0xFFE8F7FF),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YetiMenuRow(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        color = Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun WinterSnowfallLayer(modifier: Modifier = Modifier) {
    val flakes = remember {
        List(20) { idx ->
            val seed = (idx + 1) * 9301 + 49297
            val r1 = (seed % 233280) / 233280f
            val r2 = ((seed * 7) % 233280) / 233280f
            val r3 = ((seed * 13) % 233280) / 233280f
            SnowflakeSpec(
                xFraction = r1,
                radiusDp = 1.6f + r2 * 2.2f,
                speedFactor = 0.65f + r3 * 0.65f,
                phase = r2,
                alpha = 0.22f + r3 * 0.35f,
                driftDp = (r1 - 0.5f) * 26f,
            )
        }
    }
    val transition = rememberInfiniteTransition(label = "winter_snow")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "snow_progress",
    )

    Canvas(modifier = modifier) {
        // Gentle top frost glow
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0x1E7DD3FC), Color.Transparent),
                startY = 0f,
                endY = size.height * 0.22f,
            ),
        )
        val w = size.width
        val h = size.height
        flakes.forEach { flake ->
            val t = (progress * flake.speedFactor + flake.phase) % 1f
            val y = t * (h + 40f) - 20f
            val sway = sin((t * 6.283f) + flake.phase * 10f) * flake.driftDp.dp.toPx()
            val x = (flake.xFraction * w + sway).coerceIn(0f, w)
            drawCircle(
                color = Color.White.copy(alpha = flake.alpha),
                radius = flake.radiusDp.dp.toPx(),
                center = Offset(x, y),
            )
        }
    }
}

@Composable
private fun YetiAnimatedSprite(
    isPlaying: Boolean,
    mood: YetiMood,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "yeti_anim")
    val beat by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mood == YetiMood.DANCE) 320 else if (isPlaying) 420 else 1_600,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "yeti_beat",
    )
    val jumpOffset by animateFloatAsState(
        targetValue = if (mood == YetiMood.HAPPY || mood == YetiMood.LOVE || mood == YetiMood.TREAT) -10f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "yeti_jump",
    )

    val bouncePx = when {
        mood == YetiMood.DANCE -> -beat * 9f
        isPlaying -> -beat * 5f
        else -> -beat * 1.5f
    }
    val tiltDeg = when {
        mood == YetiMood.DANCE -> (beat - 0.5f) * 18f
        isPlaying -> (beat - 0.5f) * 5f
        else -> 0f
    }

    Canvas(
        modifier = modifier.graphicsLayer {
            translationY = (bouncePx + jumpOffset).dp.toPx()
            rotationZ = tiltDeg
        },
    ) {
        val sx = size.width / 100f
        val sy = size.height / 100f

        // Ground shadow
        drawOval(
            color = Color(0x4D000000),
            topLeft = Offset(24f * sx, 86f * sy),
            size = Size(52f * sx, 10f * sy),
        )

        // Horns
        val leftHorn = Path().apply {
            moveTo(29f * sx, 29f * sy)
            quadraticTo(22f * sx, 14f * sy, 33f * sx, 17f * sy)
            lineTo(36f * sx, 28f * sy)
            close()
        }
        val rightHorn = Path().apply {
            moveTo(71f * sx, 29f * sy)
            quadraticTo(78f * sx, 14f * sy, 67f * sx, 17f * sy)
            lineTo(64f * sx, 28f * sy)
            close()
        }
        drawPath(leftHorn, color = Color(0xFFCBD5E1))
        drawPath(rightHorn, color = Color(0xFFCBD5E1))

        // Fluffy arms
        val armLift = if (mood == YetiMood.HAPPY || mood == YetiMood.DANCE || mood == YetiMood.LOVE) -7f else 0f
        drawOval(
            color = Color(0xFFE0F2FE),
            topLeft = Offset(12f * sx, (48f + armLift) * sy),
            size = Size(18f * sx, 26f * sy),
        )
        drawOval(
            color = Color(0xFFE0F2FE),
            topLeft = Offset(70f * sx, (48f + armLift) * sy),
            size = Size(18f * sx, 26f * sy),
        )

        // Feet
        drawOval(color = Color(0xFF93C5FD), topLeft = Offset(29f * sx, 80f * sy), size = Size(18f * sx, 10f * sy))
        drawOval(color = Color(0xFF93C5FD), topLeft = Offset(53f * sx, 80f * sy), size = Size(18f * sx, 10f * sy))

        // Fluffy Yeti Body
        drawRoundRect(
            color = Color(0xFFF0F9FF),
            topLeft = Offset(24f * sx, 20f * sy),
            size = Size(52f * sx, 65f * sy),
            cornerRadius = CornerRadius(26f * sx, 26f * sy),
        )
        drawRoundRect(
            color = Color(0xFF93C5FD),
            topLeft = Offset(24f * sx, 20f * sy),
            size = Size(52f * sx, 65f * sy),
            cornerRadius = CornerRadius(26f * sx, 26f * sy),
            style = Stroke(width = 2f * sx),
        )

        // Face oval
        drawOval(
            color = Color(0xFFBFDDF5),
            topLeft = Offset(31f * sx, 31f * sy),
            size = Size(38f * sx, 30f * sy),
        )

        // Headphones
        val hpBand = Path().apply {
            moveTo(24f * sx, 46f * sy)
            cubicTo(24f * sx, 18f * sy, 76f * sx, 18f * sy, 76f * sx, 46f * sy)
        }
        drawPath(
            hpBand,
            color = Color(0xFF1E293B),
            style = Stroke(width = 5f * sx, cap = StrokeCap.Round),
        )
        val cupStroke = if (isPlaying) Color(0xFF1DB954) else Color(0xFF38BDF8)
        drawRoundRect(color = Color(0xFF0F172A), topLeft = Offset(18f * sx, 38f * sy), size = Size(9f * sx, 16f * sy), cornerRadius = CornerRadius(4.5f * sx, 4.5f * sy))
        drawRoundRect(color = cupStroke, topLeft = Offset(18f * sx, 38f * sy), size = Size(9f * sx, 16f * sy), cornerRadius = CornerRadius(4.5f * sx, 4.5f * sy), style = Stroke(width = 2f * sx))
        drawRoundRect(color = Color(0xFF0F172A), topLeft = Offset(73f * sx, 38f * sy), size = Size(9f * sx, 16f * sy), cornerRadius = CornerRadius(4.5f * sx, 4.5f * sy))
        drawRoundRect(color = cupStroke, topLeft = Offset(73f * sx, 38f * sy), size = Size(9f * sx, 16f * sy), cornerRadius = CornerRadius(4.5f * sx, 4.5f * sy), style = Stroke(width = 2f * sx))

        // Eyes
        when (mood) {
            YetiMood.HAPPY, YetiMood.TREAT, YetiMood.LOVE -> {
                val leftArc = Path().apply {
                    moveTo(39f * sx, 45f * sy)
                    quadraticTo(43f * sx, 40f * sy, 47f * sx, 45f * sy)
                }
                val rightArc = Path().apply {
                    moveTo(53f * sx, 45f * sy)
                    quadraticTo(57f * sx, 40f * sy, 61f * sx, 45f * sy)
                }
                drawPath(leftArc, Color(0xFF0F172A), style = Stroke(width = 2.6f * sx, cap = StrokeCap.Round))
                drawPath(rightArc, Color(0xFF0F172A), style = Stroke(width = 2.6f * sx, cap = StrokeCap.Round))
            }
            YetiMood.SLEEPY -> {
                drawLine(Color(0xFF0F172A), Offset(39f * sx, 45f * sy), Offset(46f * sx, 45f * sy), strokeWidth = 2.4f * sx, cap = StrokeCap.Round)
                drawLine(Color(0xFF0F172A), Offset(54f * sx, 45f * sy), Offset(61f * sx, 45f * sy), strokeWidth = 2.4f * sx, cap = StrokeCap.Round)
            }
            else -> {
                drawCircle(Color(0xFF0F172A), radius = 3.4f * sx, center = Offset(43f * sx, 44f * sy))
                drawCircle(Color(0xFF0F172A), radius = 3.4f * sx, center = Offset(57f * sx, 44f * sy))
                drawCircle(Color.White, radius = 1.1f * sx, center = Offset(44f * sx, 42.8f * sy))
                drawCircle(Color.White, radius = 1.1f * sx, center = Offset(58f * sx, 42.8f * sy))
            }
        }

        // Rosy cheeks
        drawOval(Color(0xBFFDA4AF), topLeft = Offset(33f * sx, 47f * sy), size = Size(6.4f * sx, 4f * sy))
        drawOval(Color(0xBFFDA4AF), topLeft = Offset(60.6f * sx, 47f * sy), size = Size(6.4f * sx, 4f * sy))

        // Smile
        val mouth = Path().apply {
            moveTo(45f * sx, 51f * sy)
            quadraticTo(50f * sx, if (mood == YetiMood.HAPPY || mood == YetiMood.DANCE) 57f * sy else 54f * sy, 55f * sx, 51f * sy)
        }
        drawPath(mouth, Color(0xFF0F172A), style = Stroke(width = 2.2f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Festive winter scarf (red with green stripes)
        drawRoundRect(
            color = Color(0xFFE11D48),
            topLeft = Offset(30f * sx, 61f * sy),
            size = Size(40f * sx, 9f * sy),
            cornerRadius = CornerRadius(4f * sx, 4f * sy),
        )
        drawLine(Color(0xFF1DB954), Offset(40f * sx, 61f * sy), Offset(40f * sx, 70f * sy), strokeWidth = 2.5f * sx)
        drawLine(Color(0xFF1DB954), Offset(50f * sx, 61f * sy), Offset(50f * sx, 70f * sy), strokeWidth = 2.5f * sx)
        drawLine(Color(0xFF1DB954), Offset(60f * sx, 61f * sy), Offset(60f * sx, 70f * sy), strokeWidth = 2.5f * sx)
        // Scarf tail
        val tail = Path().apply {
            moveTo(57f * sx, 68f * sy)
            lineTo(64f * sx, 81f * sy)
            lineTo(55f * sx, 82f * sy)
            lineTo(51f * sx, 68f * sy)
            close()
        }
        drawPath(tail, color = Color(0xFFE11D48))

        // Warm cocoa mug when given treat
        if (mood == YetiMood.TREAT) {
            drawRoundRect(
                color = Color(0xFF92400E),
                topLeft = Offset(68f * sx, 59f * sy),
                size = Size(12f * sx, 11f * sy),
                cornerRadius = CornerRadius(2f * sx, 2f * sy),
            )
            drawRoundRect(
                color = Color(0xFFFDE68A),
                topLeft = Offset(68f * sx, 59f * sy),
                size = Size(12f * sx, 11f * sy),
                cornerRadius = CornerRadius(2f * sx, 2f * sy),
                style = Stroke(width = 1.2f * sx),
            )
        }
    }
}
