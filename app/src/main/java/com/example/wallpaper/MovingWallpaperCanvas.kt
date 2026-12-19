package com.example.wallpaper

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.data.model.MotionStyle
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class ComposeParticle(
    val xRatio: Float,
    val yRatio: Float,
    val speed: Float,
    val sizeDp: Float,
    val phase: Float
)

/**
 * Real-time HD moving wallpaper canvas rendered inside Jetpack Compose.
 * Mirrors SelahWallpaperService so the in-app sanctuary matches the homescreen Live Wallpaper.
 */
@Composable
fun MovingWallpaperCanvas(
    scene: WallpaperScene,
    motion: MotionStyle,
    palette: WallpaperPalette,
    modifier: Modifier = Modifier,
    scrimIntensity: Float = 0.52f
) {
    var elapsedSec by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var firstNanos = -1L
        while (true) {
            withFrameNanos { frameNanos ->
                if (firstNanos < 0L) firstNanos = frameNanos
                elapsedSec = (frameNanos - firstNanos) / 1_000_000_000f
            }
        }
    }

    val particles = remember {
        List(40) { idx ->
            val seed = (idx + 1) * 37.13f
            ComposeParticle(
                xRatio = (sin(seed) * 0.5f + 0.5f) * 0.94f + 0.03f,
                yRatio = (cos(seed * 1.7f) * 0.5f + 0.5f),
                speed = 0.016f + (idx % 7) * 0.005f,
                sizeDp = 1.6f + (idx % 5) * 0.7f,
                phase = seed * 0.85f
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bottomColor)
    ) {
        val drawableRes = scene.drawableRes
        if (drawableRes != null) {
            val kenBurnsScale = 1.08f + 0.045f * sin(elapsedSec * 0.14f)
            val driftX = sin(elapsedSec * 0.11f) * 18f
            val driftY = cos(elapsedSec * 0.08f) * 14f
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = kenBurnsScale
                        scaleY = kenBurnsScale
                        translationX = driftX
                        translationY = driftY
                    }
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // Procedural living skies when no photographic backdrop is selected
            if (drawableRes == null) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(palette.topColor, palette.midColor, palette.bottomColor)
                    )
                )
                when (scene) {
                    WallpaperScene.CELESTIAL_AURORA -> {
                        for (band in 0..2) {
                            val path = Path()
                            val baseY = h * (0.22f + band * 0.12f)
                            path.moveTo(0f, baseY)
                            val steps = 18
                            for (i in 0..steps) {
                                val x = w * i / steps
                                val wave = sin(elapsedSec * (0.5f + band * 0.14f) + i * 0.55f + band * 1.3f) * h * 0.055f
                                path.lineTo(x, baseY + wave)
                            }
                            path.lineTo(w, baseY + h * 0.17f)
                            path.lineTo(0f, baseY + h * 0.17f)
                            path.close()
                            drawPath(
                                path = path,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        palette.accentColor.copy(alpha = 0.24f - band * 0.05f),
                                        Color.Transparent
                                    ),
                                    startY = baseY - h * 0.05f,
                                    endY = baseY + h * 0.18f
                                )
                            )
                        }
                    }

                    WallpaperScene.QUIET_PINES -> {
                        // Soft twilight mist glow behind the distant ridge
                        val mistGlowCenter = Offset(
                            x = w * (0.5f + 0.05f * sin(elapsedSec * 0.10f)),
                            y = h * 0.58f
                        )
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    palette.accentColor.copy(alpha = 0.26f),
                                    palette.midColor.copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                center = mistGlowCenter,
                                radius = maxOf(w, h) * 0.58f
                            )
                        )

                        // Three receding evergreen ridge silhouettes separated by slow mountain fog
                        val ridgeHeights = floatArrayOf(0.64f, 0.74f, 0.85f)
                        val ridgeAlphas = floatArrayOf(0.46f, 0.68f, 0.90f)
                        for (layer in 0..2) {
                            val baseY = h * ridgeHeights[layer]
                            val ridgePath = Path()
                            ridgePath.moveTo(0f, h)
                            ridgePath.lineTo(0f, baseY + h * 0.02f)

                            val segments = 14 + layer * 4
                            val stepW = w / segments
                            for (s in 0 until segments) {
                                val x0 = s * stepW
                                val xMid = x0 + stepW * 0.5f
                                val x1 = x0 + stepW
                                val macroCurve = sin(s * 0.52f + layer * 2.1f) * h * (0.036f - layer * 0.006f)
                                val spire = ((s * 7 + layer * 5) % 4) * h * 0.0055f
                                val peakY = baseY + macroCurve - spire
                                val valleyY = baseY + macroCurve + h * 0.011f
                                ridgePath.cubicTo(
                                    x0 + stepW * 0.24f, valleyY,
                                    xMid - stepW * 0.18f, peakY,
                                    xMid, peakY
                                )
                                ridgePath.cubicTo(
                                    xMid + stepW * 0.18f, peakY,
                                    x1 - stepW * 0.22f, valleyY,
                                    x1, valleyY
                                )
                            }
                            ridgePath.lineTo(w, h)
                            ridgePath.close()

                            val ridgeBaseColor = if (layer == 0) palette.midColor else palette.bottomColor
                            drawPath(
                                path = ridgePath,
                                color = ridgeBaseColor.copy(alpha = ridgeAlphas[layer])
                            )

                            // Translucent drifting fog ribbon woven between ridges
                            if (layer < 2) {
                                val fogX = w * (0.5f + 0.18f * sin(elapsedSec * (0.14f + layer * 0.05f) + layer * 2.0f))
                                val fogY = baseY + h * 0.065f
                                drawOval(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            Color(0xFFF2F0EA).copy(alpha = 0.13f - layer * 0.02f),
                                            Color.Transparent
                                        ),
                                        center = Offset(fogX, fogY),
                                        radius = w * 0.85f
                                    ),
                                    topLeft = Offset(fogX - w * 0.85f, fogY - h * 0.09f),
                                    size = Size(w * 1.7f, h * 0.18f)
                                )
                            }
                        }
                    }

                    WallpaperScene.MOONLIT_RIDGE -> {
                        val moonX = w * 0.74f
                        val moonY = h * 0.19f
                        val moonR = min(w, h) * 0.052f

                        // Soft moonlight halo
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    palette.accentColor.copy(alpha = 0.26f),
                                    palette.accentColor.copy(alpha = 0.08f),
                                    Color.Transparent
                                ),
                                center = Offset(moonX, moonY),
                                radius = moonR * 4.4f
                            ),
                            center = Offset(moonX, moonY),
                            radius = moonR * 4.4f
                        )
                        // Soft crescent moon disc
                        drawCircle(
                            color = Color(0xFFF7F4EC).copy(alpha = 0.84f),
                            radius = moonR,
                            center = Offset(moonX, moonY)
                        )
                        drawCircle(
                            color = palette.topColor.copy(alpha = 0.96f),
                            radius = moonR * 0.88f,
                            center = Offset(moonX - moonR * 0.34f, moonY - moonR * 0.12f)
                        )

                        // Gentle drifting high-altitude cloud bands
                        for (band in 0..2) {
                            val cx = w * (0.5f + 0.20f * sin(elapsedSec * (0.11f + band * 0.03f) + band * 1.9f))
                            val cy = h * (0.27f + band * 0.11f)
                            drawOval(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        palette.accentColor.copy(alpha = 0.11f - band * 0.015f),
                                        Color.Transparent
                                    ),
                                    center = Offset(cx, cy),
                                    radius = w * 0.72f
                                ),
                                topLeft = Offset(cx - w * 0.72f, cy - h * 0.048f),
                                size = Size(w * 1.44f, h * 0.096f)
                            )
                        }

                        // Subtle horizon rim light behind twin ridge silhouettes
                        val rimCenter = Offset(w * 0.52f, h * 0.74f)
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    palette.accentColor.copy(alpha = 0.24f),
                                    Color.Transparent
                                ),
                                center = rimCenter,
                                radius = maxOf(w, h) * 0.52f
                            )
                        )

                        val farRidge = Path().apply {
                            moveTo(0f, h)
                            lineTo(0f, h * 0.75f)
                            cubicTo(w * 0.24f, h * 0.67f, w * 0.44f, h * 0.77f, w * 0.66f, h * 0.71f)
                            cubicTo(w * 0.82f, h * 0.67f, w * 0.92f, h * 0.72f, w, h * 0.74f)
                            lineTo(w, h)
                            close()
                        }
                        drawPath(path = farRidge, color = palette.midColor.copy(alpha = 0.58f))

                        val rimStroke = Path().apply {
                            moveTo(0f, h * 0.75f)
                            cubicTo(w * 0.24f, h * 0.67f, w * 0.44f, h * 0.77f, w * 0.66f, h * 0.71f)
                            cubicTo(w * 0.82f, h * 0.67f, w * 0.92f, h * 0.72f, w, h * 0.74f)
                        }
                        drawPath(
                            path = rimStroke,
                            color = palette.accentColor.copy(alpha = 0.24f),
                            style = Stroke(width = 1.6f)
                        )

                        val nearRidge = Path().apply {
                            moveTo(0f, h)
                            lineTo(0f, h * 0.84f)
                            cubicTo(w * 0.28f, h * 0.79f, w * 0.58f, h * 0.88f, w, h * 0.80f)
                            lineTo(w, h)
                            close()
                        }
                        drawPath(path = nearRidge, color = palette.bottomColor.copy(alpha = 0.92f))
                    }

                    else -> {
                        val glowCenter = Offset(
                            x = w * (0.5f + 0.07f * sin(elapsedSec * 0.15f)),
                            y = h * 0.62f
                        )
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    palette.accentColor.copy(alpha = 0.48f),
                                    palette.midColor.copy(alpha = 0.28f),
                                    Color.Transparent
                                ),
                                center = glowCenter,
                                radius = maxOf(w, h) * 0.65f
                            )
                        )
                    }
                }
            }

            // Atmospheric palette veil for crisp editorial verse legibility
            val effectiveScrim = when {
                palette.isBright && drawableRes != null -> (scrimIntensity * 1.32f).coerceIn(0f, 0.86f)
                palette.isBright -> (scrimIntensity * 0.30f).coerceIn(0f, 0.35f)
                else -> scrimIntensity
            }
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        palette.topColor.copy(alpha = (0.78f * effectiveScrim).coerceIn(0f, 0.92f)),
                        palette.midColor.copy(alpha = (0.58f * effectiveScrim).coerceIn(0f, 0.85f)),
                        palette.bottomColor.copy(alpha = (0.88f * effectiveScrim).coerceIn(0f, 0.95f))
                    )
                )
            )

            // Animated motion layer
            val densityScale = (w / 390f).coerceIn(0.8f, 3f)
            when (motion) {
                MotionStyle.GOLDEN_MOTES -> {
                    // Subtle volumetric light rays
                    val rayCenter = Offset(w * 0.2f, -h * 0.1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                palette.accentColor.copy(alpha = 0.18f + 0.05f * sin(elapsedSec * 0.4f)),
                                Color.Transparent
                            ),
                            center = rayCenter,
                            radius = w * 1.15f
                        ),
                        center = rayCenter,
                        radius = w * 1.15f
                    )
                    particles.forEach { p ->
                        val prog = (p.yRatio - elapsedSec * p.speed) % 1f
                        val y = (if (prog < 0f) prog + 1f else prog) * h
                        val x = (p.xRatio + 0.03f * sin(elapsedSec * 0.75f + p.phase)) * w
                        val twinkle = (0.4f + 0.6f * (sin(elapsedSec * 1.6f + p.phase) * 0.5f + 0.5f))
                        drawCircle(
                            color = palette.accentColor.copy(alpha = 0.68f * twinkle),
                            radius = p.sizeDp * densityScale,
                            center = Offset(x, y)
                        )
                    }
                }

                MotionStyle.CELESTIAL_STARS -> {
                    particles.forEach { p ->
                        val x = p.xRatio * w
                        val y = p.yRatio * h * 0.78f
                        val twinkle = 0.22f + 0.78f * (sin(elapsedSec * 2.2f + p.phase) * 0.5f + 0.5f)
                        drawCircle(
                            color = Color(0xFFFFF8EB).copy(alpha = 0.85f * twinkle),
                            radius = p.sizeDp * 0.85f * densityScale,
                            center = Offset(x, y)
                        )
                    }
                    // Periodic gentle shooting star
                    val cycle = (elapsedSec * 0.18f) % 1f
                    if (cycle < 0.22f) {
                        val t = cycle / 0.22f
                        val start = Offset(w * (0.18f + t * 0.55f), h * (0.14f + t * 0.14f))
                        val tail = Offset(start.x - w * 0.11f, start.y - h * 0.03f)
                        drawLine(
                            brush = Brush.linearGradient(
                                colors = listOf(Color.Transparent, palette.accentColor.copy(alpha = (1f - t) * 0.8f)),
                                start = tail,
                                end = start
                            ),
                            start = tail,
                            end = start,
                            strokeWidth = 2.2f * densityScale
                        )
                    }
                }

                MotionStyle.MORNING_MIST -> {
                    for (layer in 0..3) {
                        val cx = w * (0.5f + 0.24f * sin(elapsedSec * 0.22f + layer * 1.5f))
                        val cy = h * (0.28f + layer * 0.18f) + sin(elapsedSec * 0.4f + layer) * h * 0.025f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFFF6F2E8).copy(alpha = 0.15f), Color.Transparent),
                                center = Offset(cx, cy),
                                radius = w * 0.75f
                            ),
                            center = Offset(cx, cy),
                            radius = w * 0.75f
                        )
                    }
                }

                MotionStyle.STILL_WATERS -> {
                    for (ring in 0..4) {
                        val cycle = (elapsedSec * 0.17f + ring * 0.2f) % 1f
                        val radius = min(w, h) * (0.08f + cycle * 0.46f)
                        drawOval(
                            color = palette.accentColor.copy(alpha = (1f - cycle) * 0.42f),
                            topLeft = Offset(w * 0.5f - radius, h * 0.74f - radius * 0.26f),
                            size = Size(radius * 2f, radius * 0.52f),
                            style = Stroke(width = 1.6f * densityScale)
                        )
                    }
                }

                MotionStyle.LANTERN_GLOW -> {
                    particles.take(16).forEach { p ->
                        val prog = (p.yRatio - elapsedSec * p.speed * 0.65f) % 1f
                        val y = (if (prog < 0f) prog + 1f else prog) * h
                        val x = (p.xRatio + 0.04f * cos(elapsedSec * 0.55f + p.phase)) * w
                        val rad = (10f + p.sizeDp * 4f) * densityScale
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.accentColor.copy(alpha = 0.34f), Color.Transparent),
                                center = Offset(x, y),
                                radius = rad
                            ),
                            center = Offset(x, y),
                            radius = rad
                        )
                    }
                }

                MotionStyle.WIND_PETALS -> {
                    particles.take(24).forEach { p ->
                        val x = ((p.xRatio + elapsedSec * p.speed * 1.1f) % 1f) * w
                        val y = ((p.yRatio + elapsedSec * p.speed * 0.55f) % 1f) * h +
                            sin(elapsedSec * 1.2f + p.phase) * 14f * densityScale
                        val r = (p.sizeDp * 1.7f) * densityScale
                        rotate(
                            degrees = (elapsedSec * 28f + p.phase * 45f) % 360f,
                            pivot = Offset(x, y)
                        ) {
                            drawOval(
                                color = palette.accentColor.copy(alpha = 0.52f),
                                topLeft = Offset(x - r, y - r * 0.42f),
                                size = Size(r * 2f, r * 0.84f)
                            )
                        }
                    }
                }

                MotionStyle.RISING_EMBERS -> {
                    particles.take(20).forEach { p ->
                        val prog = (p.yRatio - elapsedSec * p.speed * 0.72f) % 1f
                        val yNorm = if (prog < 0f) prog + 1f else prog
                        val y = yNorm * h
                        val sway = sin(elapsedSec * 1.15f + p.phase) * 0.024f +
                            cos(elapsedSec * 0.65f + p.phase * 1.4f) * 0.012f
                        val x = (p.xRatio + sway) * w
                        val fadeOut = (yNorm / 0.85f).coerceIn(0f, 1f) * ((1f - yNorm) / 0.14f).coerceIn(0f, 1f)
                        val flicker = 0.55f + 0.45f * (sin(elapsedSec * 3.0f + p.phase) * 0.5f + 0.5f)
                        val sparkAlpha = (0.78f * fadeOut * flicker).coerceIn(0f, 0.85f)
                        val rad = (p.sizeDp * 1.15f) * densityScale
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFFFFE2A8).copy(alpha = sparkAlpha),
                                    Color(0xFFFF9B4A).copy(alpha = sparkAlpha * 0.45f),
                                    Color.Transparent
                                ),
                                center = Offset(x, y),
                                radius = rad * 2.4f
                            ),
                            center = Offset(x, y),
                            radius = rad * 2.4f
                        )
                    }
                }

                MotionStyle.GENTLE_SNOWFALL -> {
                    particles.take(36).forEachIndexed { idx, p ->
                        val depth = idx % 3 // 0 = far, 1 = mid, 2 = near
                        val speedFactor = 0.42f + depth * 0.24f
                        val yNorm = (p.yRatio + elapsedSec * p.speed * speedFactor) % 1f
                        val y = yNorm * h
                        val sway = sin(elapsedSec * (0.75f + depth * 0.2f) + p.phase) * (0.016f + depth * 0.008f)
                        val x = ((p.xRatio + sway + 1f) % 1f) * w
                        val flakeR = (1.15f + depth * 0.95f) * densityScale
                        val alpha = 0.26f + depth * 0.16f
                        drawCircle(
                            color = Color(0xFFF8FAFF).copy(alpha = alpha),
                            radius = flakeR,
                            center = Offset(x, y)
                        )
                    }
                }

                MotionStyle.RAIN_STREAKS -> {
                    particles.take(32).forEachIndexed { idx, p ->
                        val speedFactor = 4.2f + (idx % 4) * 0.9f
                        val yNorm = (p.yRatio + elapsedSec * p.speed * speedFactor) % 1f
                        val y = yNorm * h
                        val xNorm = (p.xRatio - yNorm * 0.14f + 1f) % 1f
                        val x = xNorm * w
                        val bottomFade = (1f - ((yNorm - 0.56f) / 0.44f).coerceIn(0f, 1f))
                        val topFade = (yNorm / 0.08f).coerceIn(0f, 1f)
                        val streakAlpha = (0.28f * bottomFade * topFade).coerceIn(0f, 0.34f)
                        val len = (18f + (idx % 4) * 7f) * densityScale
                        val end = Offset(x - len * 0.22f, y + len)
                        drawLine(
                            color = Color(0xFFE6EEFA).copy(alpha = streakAlpha),
                            start = Offset(x, y),
                            end = end,
                            strokeWidth = 1.05f * densityScale,
                            cap = StrokeCap.Round
                        )
                    }
                }

                MotionStyle.SUNBEAMS -> {
                    for (shaft in 0..3) {
                        val breathe = 0.055f + 0.045f * (sin(elapsedSec * 0.24f + shaft * 1.35f) * 0.5f + 0.5f)
                        val drift = sin(elapsedSec * 0.12f + shaft * 1.1f) * w * 0.03f
                        val topX = w * (0.08f + shaft * 0.24f) + drift
                        val topW = w * (0.11f + (shaft % 2) * 0.04f)
                        val bottomShift = w * 0.34f
                        val bottomW = topW * 1.75f
                        val shaftPath = Path().apply {
                            moveTo(topX, 0f)
                            lineTo(topX + topW, 0f)
                            lineTo(topX + bottomShift + bottomW, h * 0.92f)
                            lineTo(topX + bottomShift, h * 0.92f)
                            close()
                        }
                        drawPath(
                            path = shaftPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    palette.accentColor.copy(alpha = breathe),
                                    palette.accentColor.copy(alpha = breathe * 0.45f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = h * 0.92f
                            )
                        )
                    }
                }
            }
        }
    }
}
