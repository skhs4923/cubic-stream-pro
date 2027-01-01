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
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.drawscope.rotate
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
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val YETI_PREFS = "cubic_yeti_pet_prefs"
private const val KEY_YETI_HIDDEN = "yeti_hidden"
private const val KEY_EFFECTS_ENABLED = "winter_snow_enabled"
private const val KEY_NY_2027_GREETED = "ny_2027_greeted_v1"
private const val KEY_NY_PILL_DISMISSED = "ny_2027_pill_dismissed_v1"

enum class SeasonalEvent {
    WINTER,
    NEW_YEAR,
    NONE,
}

private enum class YetiMood {
    IDLE,
    HAPPY,
    DANCE,
    TREAT,
    SLEEPY,
    LOVE,
}

private val WINTER_TAP_QUOTES = listOf(
    "Vibing! 🎵",
    "Chilly beats! ❄️",
    "Banger alert!",
    "*happy wiggle*",
    "Stay cozy! ☕",
    "Snow dance!",
)

private val NEW_YEAR_TAP_QUOTES = listOf(
    "Happy 2027! 🎆",
    "Midnight banger! 🥂",
    "New year, new vibes! 🎶",
    "Turn up 2027! ✨",
    "Confetti drop! 🎉",
    "Cheers to music! 🎧",
)

private fun winterEndMillis(): Long = Calendar.getInstance().apply {
    set(2026, Calendar.DECEMBER, 31, 23, 59, 59)
    set(Calendar.MILLISECOND, 999)
}.timeInMillis

private fun newYearStartMillis(): Long = Calendar.getInstance().apply {
    set(2027, Calendar.JANUARY, 1, 0, 0, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

// Countdown / Happy New Year pill stays visible through 4:00 AM Jan 1, 2027 local time, then disappears
private fun newYearPillEndMillis(): Long = Calendar.getInstance().apply {
    set(2027, Calendar.JANUARY, 1, 4, 0, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun newYearEndMillis(): Long = Calendar.getInstance().apply {
    set(2027, Calendar.JANUARY, 7, 23, 59, 59)
    set(Calendar.MILLISECOND, 999)
}.timeInMillis

/**
 * Exact local-time event state:
 * - WINTER through Dec 31, 2026 23:59:59.999
 * - NEW_YEAR from Jan 1, 2027 00:00:00.000 through Jan 7, 2027 23:59:59.999
 * - NONE after Jan 7, 2027 23:59:59.999
 */
fun getActiveSeasonalEvent(nowMs: Long = System.currentTimeMillis()): SeasonalEvent {
    val winterEnd = winterEndMillis()
    val nyStart = newYearStartMillis()
    val nyEnd = newYearEndMillis()
    return when {
        nowMs <= winterEnd -> SeasonalEvent.WINTER
        nowMs in nyStart..nyEnd -> SeasonalEvent.NEW_YEAR
        else -> SeasonalEvent.NONE
    }
}

fun getMsUntilNextSeasonalBoundary(nowMs: Long = System.currentTimeMillis()): Long? {
    val nyStart = newYearStartMillis()
    val nyEnd = newYearEndMillis()
    return when {
        nowMs < nyStart -> (nyStart - nowMs).coerceAtLeast(0L)
        nowMs <= nyEnd -> (nyEnd + 1L - nowMs).coerceAtLeast(0L)
        else -> null
    }
}

fun isWinterThemeActive(): Boolean = getActiveSeasonalEvent() == SeasonalEvent.WINTER

fun isNewYearThemeActive(): Boolean = getActiveSeasonalEvent() == SeasonalEvent.NEW_YEAR

/**
 * Reactive seasonal state that schedules an exact delay to flip at 00:00:00.000 Jan 1, 2027.
 */
@Composable
fun rememberSeasonalEvent(): SeasonalEvent {
    var season by remember { mutableStateOf(getActiveSeasonalEvent()) }
    LaunchedEffect(Unit) {
        while (true) {
            val current = getActiveSeasonalEvent()
            if (current != season) {
                season = current
            }
            val msUntilNext = getMsUntilNextSeasonalBoundary() ?: break
            // Wake cleanly right after boundary (capped at 30s so clock adjustments/sleep stay exact)
            delay((msUntilNext + 50L).coerceAtMost(30_000L))
        }
    }
    return season
}

private fun formatCountdown(ms: Long): String {
    val totalSec = ((ms + 999L) / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return String.format("%02d:%02d:%02d", hrs, mins, secs)
}

private data class ParticleSpec(
    val xFraction: Float,
    val radiusDp: Float,
    val speedFactor: Float,
    val phase: Float,
    val alpha: Float,
    val driftDp: Float,
    val color: Color,
    val baseRotationDeg: Float,
)

private val CONFETTI_COLORS = listOf(
    Color(0xFFF5C451),
    Color(0xFFFDE68A),
    Color(0xFFFB7185),
    Color(0xFFA78BFA),
    Color(0xFF34F596),
    Color(0xFFFFFBEB),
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
    val season = rememberSeasonalEvent()
    val winterActive = season == SeasonalEvent.WINTER
    val newYearActive = season == SeasonalEvent.NEW_YEAR

    var effectsEnabled by remember { mutableStateOf(prefs.getBoolean(KEY_EFFECTS_ENABLED, true)) }
    var isHidden by remember { mutableStateOf(prefs.getBoolean(KEY_YETI_HIDDEN, false)) }
    var mood by remember { mutableStateOf(YetiMood.IDLE) }
    var bubbleText by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var quoteIdx by remember { mutableIntStateOf(0) }
    var lastTrackId by remember { mutableStateOf(currentTrackId) }
    var moodToken by remember { mutableIntStateOf(0) }
    var showMidnightBurst by remember { mutableStateOf(false) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var pillDismissed by remember { mutableStateOf(prefs.getBoolean(KEY_NY_PILL_DISMISSED, false)) }
    var burstToken by remember { mutableIntStateOf(0) }
    var lastSeason by remember { mutableStateOf(season) }
    var countdownText by remember { mutableStateOf(formatCountdown(newYearStartMillis() - System.currentTimeMillis())) }
    val pillVisible = !pillDismissed && nowMs < newYearPillEndMillis() && (winterActive || newYearActive)

    // Play fireworks + golden confetti for ~5 seconds when opening the app during New Year 2027
    // (or right at the live midnight transition), then stop cleanly so screens stay uncluttered.
    LaunchedEffect(season) {
        val prev = lastSeason
        lastSeason = season
        if (season == SeasonalEvent.NEW_YEAR) {
            if (prev == SeasonalEvent.WINTER) {
                pillDismissed = false
                prefs.edit().putBoolean(KEY_NY_PILL_DISMISSED, false).apply()
            }
            prefs.edit().putBoolean(KEY_NY_2027_GREETED, true).apply()
            showMidnightBurst = true
            burstToken++
            if (prev == SeasonalEvent.WINTER) {
                mood = YetiMood.DANCE
                bubbleText = "Happy New Year 2027! 🎆"
                moodToken++
            }
        } else {
            showMidnightBurst = false
        }
    }

    LaunchedEffect(burstToken) {
        if (burstToken > 0) {
            delay(5_000L)
            showMidnightBurst = false
        }
    }

    // Live 1s countdown ticker before midnight; auto-hides the pill right at 4:00 AM Jan 1, 2027
    LaunchedEffect(season, pillDismissed) {
        while (!pillDismissed) {
            val current = System.currentTimeMillis()
            nowMs = current
            if (current >= newYearPillEndMillis()) break
            if (season == SeasonalEvent.WINTER) {
                countdownText = formatCountdown(newYearStartMillis() - current)
                delay(1_000L)
            } else {
                val msLeft = (newYearPillEndMillis() - current).coerceAtLeast(0L)
                delay((msLeft + 50L).coerceAtMost(30_000L))
            }
        }
    }

    // Greet on track changes while playing
    LaunchedEffect(currentTrackId, isPlaying, newYearActive) {
        if (currentTrackId != null && isPlaying && lastTrackId != null && lastTrackId != currentTrackId) {
            mood = YetiMood.HAPPY
            bubbleText = if (newYearActive) "Next 2027 jam! 🎆" else "Ooh, next jam! 🎧"
            moodToken++
        }
        lastTrackId = currentTrackId
    }

    // Reset temporary moods back to idle
    LaunchedEffect(moodToken) {
        if (moodToken > 0) {
            delay(if (mood == YetiMood.DANCE) 3_600L else 2_400L)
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

    val panelBg = if (newYearActive) Color(0xF217122B) else Color(0xF20F2233)
    val accentBorder = if (newYearActive) Color(0x88F5C451) else Color(0x807DD3FC)
    val bubbleTextColor = if (newYearActive) Color(0xFFFEF3C7) else Color(0xFFE8F7FF)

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

        // 1. Seasonal Atmosphere Layer: Snowfall (Winter) or 5s Golden Confetti burst (New Year 2027)
        if ((winterActive && effectsEnabled) || (newYearActive && showMidnightBurst)) {
            SeasonalParticlesLayer(
                isNewYear = newYearActive,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 2. Celebratory Firework Burst on Midnight Transition / Confetti Pop
        if (showMidnightBurst) {
            FireworkBurstLayer(modifier = Modifier.fillMaxSize())
        }

        // 3. Visible Live Countdown Pill (flips to Happy New Year 2027 at 12:00 AM, auto-hides at 4:00 AM)
        AnimatedVisibility(
            visible = pillVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 64.dp),
        ) {
            Surface(
                color = if (newYearActive) Color(0xF5191330) else Color(0xED0F2233),
                shape = RoundedCornerShape(999.dp),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .border(
                        1.dp,
                        if (newYearActive) Color(0xA6F5C451) else Color(0x807DD3FC),
                        RoundedCornerShape(999.dp),
                    )
                    .clickable {
                        pillDismissed = true
                        prefs.edit().putBoolean(KEY_NY_PILL_DISMISSED, true).apply()
                    },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                ) {
                    Text(text = if (newYearActive) "🎆" else "⏳", fontSize = 14.sp)
                    if (newYearActive) {
                        Text(
                            text = "Happy New Year 2027!",
                            color = Color(0xFFFDE68A),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        Text(
                            text = "New Year 2027 in $countdownText",
                            color = Color(0xFFE8F7FF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = "✕",
                        color = Color(0x99FFFFFF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // 4. Interactive draggable Yeti pet (or tiny peek restore button)
        if (isHidden) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 144.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(panelBg)
                    .border(1.dp, accentBorder, CircleShape)
                    .clickable {
                        isHidden = false
                        prefs.edit().putBoolean(KEY_YETI_HIDDEN, false).apply()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (newYearActive) "🎆" else if (winterActive) "❄️" else "🎧",
                    fontSize = 18.sp,
                )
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
                        color = panelBg,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .padding(bottom = 4.dp)
                            .border(1.dp, accentBorder, RoundedCornerShape(999.dp)),
                    ) {
                        Text(
                            text = bubbleText.orEmpty(),
                            color = bubbleTextColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                AnimatedVisibility(visible = menuOpen) {
                    Surface(
                        color = panelBg,
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .padding(bottom = 6.dp)
                            .widthIn(min = 148.dp)
                            .border(1.dp, accentBorder, RoundedCornerShape(14.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (winterActive) {
                                Text(
                                    text = "🎆 2027 in $countdownText",
                                    color = Color(0xFFFDE68A),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0x18FFFFFF))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                            YetiMenuRow("👋 Pet Yeti") {
                                menuOpen = false
                                mood = YetiMood.LOVE
                                bubbleText = if (newYearActive) "Happy 2027! 💛" else "Yay, pets! 💙"
                                moodToken++
                            }
                            YetiMenuRow(if (newYearActive) "🎉 Pop Confetti" else "☕ Give Cocoa") {
                                menuOpen = false
                                if (newYearActive) {
                                    showMidnightBurst = true
                                    burstToken++
                                    mood = YetiMood.TREAT
                                    bubbleText = "Confetti time! 🎉"
                                } else {
                                    mood = YetiMood.TREAT
                                    bubbleText = "Warm cocoa! ☕"
                                }
                                moodToken++
                            }
                            YetiMenuRow(if (newYearActive) "🕺 Party Dance" else "🕺 Snow Dance") {
                                menuOpen = false
                                mood = YetiMood.DANCE
                                bubbleText = if (newYearActive) "Party mode! 🎆" else "Woohoo! ❄️"
                                moodToken++
                            }
                            if (newYearActive) {
                                YetiMenuRow("🎆 Replay Fireworks") {
                                    menuOpen = false
                                    showMidnightBurst = true
                                    burstToken++
                                }
                            } else if (winterActive) {
                                YetiMenuRow(if (effectsEnabled) "❄️ Snow: On" else "❄️ Snow: Off") {
                                    effectsEnabled = !effectsEnabled
                                    prefs.edit().putBoolean(KEY_EFFECTS_ENABLED, effectsEnabled).apply()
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
                        isNewYear = newYearActive,
                        mood = mood,
                        modifier = Modifier
                            .size(petSizeDp)
                            .clickable {
                                val quotes = if (newYearActive) NEW_YEAR_TAP_QUOTES else WINTER_TAP_QUOTES
                                val nextQuote = quotes[quoteIdx % quotes.size]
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
                            .background(panelBg)
                            .border(1.dp, accentBorder, CircleShape)
                            .clickable { menuOpen = !menuOpen },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "⋯",
                            color = bubbleTextColor,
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
private fun SeasonalParticlesLayer(
    isNewYear: Boolean,
    modifier: Modifier = Modifier,
) {
    val particles = remember {
        List(22) { idx ->
            val seed = (idx + 1) * 9301 + 49297
            val r1 = (seed % 233280) / 233280f
            val r2 = ((seed * 7) % 233280) / 233280f
            val r3 = ((seed * 13) % 233280) / 233280f
            ParticleSpec(
                xFraction = r1,
                radiusDp = 1.6f + r2 * 2.2f,
                speedFactor = 0.65f + r3 * 0.65f,
                phase = r2,
                alpha = 0.24f + r3 * 0.42f,
                driftDp = (r1 - 0.5f) * 28f,
                color = CONFETTI_COLORS[idx % CONFETTI_COLORS.size],
                baseRotationDeg = r2 * 360f,
            )
        }
    }
    val transition = rememberInfiniteTransition(label = "seasonal_particles")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "particles_progress",
    )

    Canvas(modifier = modifier) {
        // Gentle top seasonal ambient glow
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    if (isNewYear) Color(0x24F5C451) else Color(0x1E7DD3FC),
                    Color.Transparent,
                ),
                startY = 0f,
                endY = size.height * 0.22f,
            ),
        )
        val w = size.width
        val h = size.height
        particles.forEach { p ->
            val t = (progress * p.speedFactor + p.phase) % 1f
            val y = t * (h + 40f) - 20f
            val sway = sin((t * 6.283f) + p.phase * 10f) * p.driftDp.dp.toPx()
            val x = (p.xFraction * w + sway).coerceIn(0f, w)
            if (isNewYear) {
                val cw = (p.radiusDp * 1.4f).dp.toPx()
                val ch = (p.radiusDp * 2.6f).dp.toPx()
                val angle = p.baseRotationDeg + t * 540f
                rotate(degrees = angle, pivot = Offset(x, y)) {
                    drawRoundRect(
                        color = p.color.copy(alpha = p.alpha),
                        topLeft = Offset(x - cw / 2f, y - ch / 2f),
                        size = Size(cw, ch),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                }
            } else {
                drawCircle(
                    color = Color.White.copy(alpha = p.alpha),
                    radius = p.radiusDp.dp.toPx(),
                    center = Offset(x, y),
                )
            }
        }
    }
}

@Composable
private fun FireworkBurstLayer(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "ny_fireworks")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "firework_progress",
    )
    val centers = remember {
        listOf(
            Triple(0.22f, 0.20f, Color(0xFFF5C451)),
            Triple(0.78f, 0.17f, Color(0xFFFB7185)),
            Triple(0.50f, 0.14f, Color(0xFFA78BFA)),
            Triple(0.36f, 0.30f, Color(0xFF34F596)),
            Triple(0.70f, 0.28f, Color(0xFFFDE68A)),
        )
    }
    Canvas(modifier = modifier) {
        centers.forEachIndexed { idx, (fx, fy, color) ->
            val t = (progress + idx * 0.2f) % 1f
            val cx = size.width * fx
            val cy = size.height * fy
            val maxR = 72.dp.toPx()
            val alpha = (1f - t).coerceIn(0f, 1f) * 0.85f
            val spokes = 10
            for (s in 0 until spokes) {
                val angle = (s * 2.0 * Math.PI / spokes).toFloat()
                val innerR = maxR * (0.18f + t * 0.45f)
                val outerR = maxR * (0.28f + t * 0.72f)
                drawLine(
                    color = color.copy(alpha = alpha),
                    start = Offset(cx + cos(angle) * innerR, cy + sin(angle) * innerR),
                    end = Offset(cx + cos(angle) * outerR, cy + sin(angle) * outerR),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun YetiAnimatedSprite(
    isPlaying: Boolean,
    isNewYear: Boolean,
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

    val bodyStroke = if (isNewYear) Color(0xFFFDE68A) else Color(0xFF93C5FD)
    val footColor = if (isNewYear) Color(0xFFA78BFA) else Color(0xFF93C5FD)
    val faceColor = if (isNewYear) Color(0xFFE2D9FA) else Color(0xFFBFDDF5)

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
        drawOval(color = footColor, topLeft = Offset(29f * sx, 80f * sy), size = Size(18f * sx, 10f * sy))
        drawOval(color = footColor, topLeft = Offset(53f * sx, 80f * sy), size = Size(18f * sx, 10f * sy))

        // Fluffy Yeti Body
        drawRoundRect(
            color = Color(0xFFF0F9FF),
            topLeft = Offset(24f * sx, 20f * sy),
            size = Size(52f * sx, 65f * sy),
            cornerRadius = CornerRadius(26f * sx, 26f * sy),
        )
        drawRoundRect(
            color = bodyStroke,
            topLeft = Offset(24f * sx, 20f * sy),
            size = Size(52f * sx, 65f * sy),
            cornerRadius = CornerRadius(26f * sx, 26f * sy),
            style = Stroke(width = 2f * sx),
        )

        // New Year 2027 Golden Party Cone Hat
        if (isNewYear) {
            val hat = Path().apply {
                moveTo(38f * sx, 22f * sy)
                lineTo(50f * sx, -1f * sy)
                lineTo(62f * sx, 22f * sy)
                close()
            }
            drawPath(hat, color = Color(0xFFF5C451))
            drawPath(hat, color = Color(0xFFB45309), style = Stroke(width = 1.4f * sx, join = StrokeJoin.Round))
            drawLine(Color(0xFFA78BFA), Offset(42f * sx, 15f * sy), Offset(58f * sx, 15f * sy), strokeWidth = 3f * sx, cap = StrokeCap.Round)
            drawLine(Color(0xFFFB7185), Offset(45f * sx, 8f * sy), Offset(55f * sx, 8f * sy), strokeWidth = 2.4f * sx, cap = StrokeCap.Round)
            drawCircle(Color(0xFFFFFBEB), radius = 3.8f * sx, center = Offset(50f * sx, -2f * sy))
            drawCircle(Color(0xFFF5C451), radius = 3.8f * sx, center = Offset(50f * sx, -2f * sy), style = Stroke(width = 1.2f * sx))
        }

        // Face oval
        drawOval(
            color = faceColor,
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
        val cupStroke = when {
            isPlaying -> Color(0xFF1DB954)
            isNewYear -> Color(0xFFF5C451)
            else -> Color(0xFF38BDF8)
        }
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

        // Festive scarf (Violet & Gold for New Year 2027, Red & Green for Winter)
        val scarfColor = if (isNewYear) Color(0xFF6D28D9) else Color(0xFFE11D48)
        val stripeColor = if (isNewYear) Color(0xFFF5C451) else Color(0xFF1DB954)
        drawRoundRect(
            color = scarfColor,
            topLeft = Offset(30f * sx, 61f * sy),
            size = Size(40f * sx, 9f * sy),
            cornerRadius = CornerRadius(4f * sx, 4f * sy),
        )
        drawLine(stripeColor, Offset(40f * sx, 61f * sy), Offset(40f * sx, 70f * sy), strokeWidth = 2.5f * sx)
        drawLine(stripeColor, Offset(50f * sx, 61f * sy), Offset(50f * sx, 70f * sy), strokeWidth = 2.5f * sx)
        drawLine(stripeColor, Offset(60f * sx, 61f * sy), Offset(60f * sx, 70f * sy), strokeWidth = 2.5f * sx)
        val tail = Path().apply {
            moveTo(57f * sx, 68f * sy)
            lineTo(64f * sx, 81f * sy)
            lineTo(55f * sx, 82f * sy)
            lineTo(51f * sx, 68f * sy)
            close()
        }
        drawPath(tail, color = scarfColor)

        if (isNewYear) {
            val leftBow = Path().apply {
                moveTo(43f * sx, 65f * sy)
                lineTo(50f * sx, 68f * sy)
                lineTo(43f * sx, 71f * sy)
                close()
            }
            val rightBow = Path().apply {
                moveTo(57f * sx, 65f * sy)
                lineTo(50f * sx, 68f * sy)
                lineTo(57f * sx, 71f * sy)
                close()
            }
            drawPath(leftBow, color = Color(0xFFF5C451))
            drawPath(rightBow, color = Color(0xFFF5C451))
            drawCircle(Color(0xFFFFFBEB), radius = 2.1f * sx, center = Offset(50f * sx, 68f * sy))
        }

        // Treat prop: Confetti Popper (New Year) or Cocoa Mug (Winter)
        if (mood == YetiMood.TREAT) {
            if (isNewYear) {
                val cone = Path().apply {
                    moveTo(70f * sx, 72f * sy)
                    lineTo(80f * sx, 61f * sy)
                    lineTo(85f * sx, 68f * sy)
                    close()
                }
                drawPath(cone, color = Color(0xFFF5C451))
                drawCircle(Color(0xFFFB7185), radius = 2f * sx, center = Offset(84f * sx, 56f * sy))
                drawCircle(Color(0xFF34F596), radius = 1.8f * sx, center = Offset(89f * sx, 61f * sy))
                drawCircle(Color(0xFFA78BFA), radius = 1.6f * sx, center = Offset(79f * sx, 54f * sy))
            } else {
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
}
