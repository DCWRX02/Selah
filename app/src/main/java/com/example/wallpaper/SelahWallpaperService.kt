package com.example.wallpaper

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.SurfaceHolder
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.local.ActiveWallpaperStore
import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.MotionStyle
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Native Android Live Wallpaper Service rendering HD moving landscapes,
 * animated atmospheric particles/aurora/mist/water ripples, and the daily tailored Bible verse.
 * Touch events are intentionally disabled so homescreen and app drawer gestures (including
 * long-pressing app icons to move, uninstall, or open shortcuts) work without interference.
 */
class SelahWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = SelahLiveEngine()

    private inner class SelahLiveEngine : Engine() {

        private val handler = Handler(Looper.getMainLooper())
        private val store by lazy { ActiveWallpaperStore(applicationContext) }
        private var snapshot: ActiveWallpaperSnapshot = store.getActiveSnapshot()
        private var visible = false
        private var startTimeMs = System.currentTimeMillis()
        private var cachedScene: WallpaperScene? = null
        private var cachedBitmap: Bitmap? = null

        private val serifTypeface: Typeface by lazy {
            ResourcesCompat.getFont(applicationContext, R.font.cormorant_garamond) ?: Typeface.SERIF
        }
        private val sansTypeface: Typeface by lazy {
            ResourcesCompat.getFont(applicationContext, R.font.plus_jakarta_sans) ?: Typeface.SANS_SERIF
        }

        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)

        private val versePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FAF6EE")
            typeface = serifTypeface
            setShadowLayer(12f, 0f, 3f, Color.argb(190, 6, 10, 20))
        }
        private val refPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F4D490")
            typeface = sansTypeface
            letterSpacing = 0.14f
            textAlign = Paint.Align.CENTER
            setShadowLayer(8f, 0f, 2f, Color.argb(180, 6, 10, 20))
        }
        private val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 236, 229, 214)
            typeface = sansTypeface
            setShadowLayer(8f, 0f, 2f, Color.argb(170, 6, 10, 20))
        }

        private val particles = List(42) { idx ->
            val seed = (idx + 1) * 37.13f
            ParticleSeed(
                xRatio = ((sin(seed) * 0.5f + 0.5f) * 0.94f + 0.03f),
                yRatio = ((cos(seed * 1.7f) * 0.5f + 0.5f)),
                speed = 0.015f + (idx % 7) * 0.005f,
                radiusFactor = 0.55f + (idx % 5) * 0.25f,
                phase = seed * 0.9f
            )
        }

        private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            snapshot = store.getActiveSnapshot()
            ensureBitmapLoaded(snapshot.scene)
        }

        private val drawRunnable = object : Runnable {
            override fun run() {
                drawFrame()
                if (visible) {
                    handler.postDelayed(this, FRAME_DELAY_MS)
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            // Keep touch events disabled so the live wallpaper never interferes with
            // launcher or app-drawer long-press gestures for moving/editing apps.
            setTouchEventsEnabled(false)
            snapshot = store.getActiveSnapshot()
            ensureBitmapLoaded(snapshot.scene)
            store.registerChangeListener(prefsListener)
        }

        override fun onDestroy() {
            super.onDestroy()
            handler.removeCallbacks(drawRunnable)
            store.unregisterChangeListener(prefsListener)
            cachedBitmap?.recycle()
            cachedBitmap = null
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            handler.removeCallbacks(drawRunnable)
            if (visible) {
                snapshot = store.getActiveSnapshot()
                ensureBitmapLoaded(snapshot.scene)
                handler.post(drawRunnable)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder?) {
            super.onSurfaceDestroyed(holder)
            visible = false
            handler.removeCallbacks(drawRunnable)
        }

        private fun ensureBitmapLoaded(scene: WallpaperScene) {
            if (cachedScene == scene) return
            cachedBitmap?.recycle()
            cachedBitmap = null
            cachedScene = scene
            val resId = scene.drawableRes ?: return
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            cachedBitmap = runCatching {
                BitmapFactory.decodeResource(resources, resId, opts)
            }.getOrNull()
        }

        private fun drawFrame() {
            val holder = surfaceHolder ?: return
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas()
                if (canvas != null) {
                    val elapsedSec = (System.currentTimeMillis() - startTimeMs) / 1000f
                    renderWallpaper(canvas, elapsedSec, snapshot)
                }
            } catch (_: Exception) {
                // Surface temporarily unavailable during transitions
            } finally {
                if (canvas != null) {
                    runCatching { holder.unlockCanvasAndPost(canvas) }
                }
            }
        }

        private fun renderWallpaper(canvas: Canvas, timeSec: Float, data: ActiveWallpaperSnapshot) {
            val w = canvas.width.toFloat()
            val h = canvas.height.toFloat()
            if (w <= 0f || h <= 0f) return

            val palette = data.palette
            val bmp = cachedBitmap

            if (bmp != null && !bmp.isRecycled) {
                drawKenBurnsBitmap(canvas, bmp, w, h, timeSec)
                drawPaletteScrim(canvas, w, h, palette, alphaFactor = 0.56f)
            } else {
                drawProceduralBackdrop(canvas, w, h, data.scene, palette, timeSec)
                drawPaletteScrim(canvas, w, h, palette, alphaFactor = 0.25f)
            }

            drawMotionLayer(canvas, w, h, data.motion, palette, timeSec)
            drawVerseTypography(canvas, w, h, data, palette)
        }

        private fun drawKenBurnsBitmap(canvas: Canvas, bmp: Bitmap, w: Float, h: Float, timeSec: Float) {
            val scaleBase = max(w / bmp.width.toFloat(), h / bmp.height.toFloat())
            val zoom = 1.07f + 0.045f * sin(timeSec * 0.14f)
            val drawW = bmp.width * scaleBase * zoom
            val drawH = bmp.height * scaleBase * zoom
            val maxShiftX = (drawW - w) * 0.45f
            val maxShiftY = (drawH - h) * 0.45f
            val dx = (w - drawW) / 2f + sin(timeSec * 0.11f) * maxShiftX
            val dy = (h - drawH) / 2f + cos(timeSec * 0.08f) * maxShiftY
            canvas.drawBitmap(bmp, null, RectF(dx, dy, dx + drawW, dy + drawH), bitmapPaint)
        }

        private fun drawProceduralBackdrop(
            canvas: Canvas,
            w: Float,
            h: Float,
            scene: WallpaperScene,
            palette: WallpaperPalette,
            timeSec: Float
        ) {
            scrimPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(palette.topColorHex.toInt(), palette.midColorHex.toInt(), palette.bottomColorHex.toInt()),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, scrimPaint)
            scrimPaint.shader = null

            val accent = palette.accentHex.toInt()
            if (scene == WallpaperScene.CELESTIAL_AURORA) {
                for (band in 0..2) {
                    val path = Path()
                    val baseY = h * (0.24f + band * 0.12f)
                    path.moveTo(0f, baseY)
                    val steps = 16
                    for (i in 0..steps) {
                        val x = w * i / steps
                        val wave = sin(timeSec * (0.45f + band * 0.15f) + i * 0.55f + band * 1.4f) * h * 0.055f
                        path.lineTo(x, baseY + wave)
                    }
                    path.lineTo(w, baseY + h * 0.16f)
                    path.lineTo(0f, baseY + h * 0.16f)
                    path.close()
                    fxPaint.style = Paint.Style.FILL
                    fxPaint.color = Color.argb(46 - band * 9, Color.red(accent), Color.green(accent), Color.blue(accent))
                    canvas.drawPath(path, fxPaint)
                }
            } else {
                val sunX = w * (0.5f + 0.06f * sin(timeSec * 0.12f))
                val sunY = h * 0.62f
                fxPaint.style = Paint.Style.FILL
                fxPaint.shader = RadialGradient(
                    sunX, sunY, max(w, h) * 0.68f,
                    intArrayOf(
                        Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)),
                        Color.argb(35, Color.red(accent), Color.green(accent), Color.blue(accent)),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.42f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, fxPaint)
                fxPaint.shader = null
            }
        }

        private fun drawPaletteScrim(
            canvas: Canvas,
            w: Float,
            h: Float,
            palette: WallpaperPalette,
            alphaFactor: Float
        ) {
            val top = applyAlpha(palette.topColorHex.toInt(), (210 * alphaFactor).toInt())
            val mid = applyAlpha(palette.midColorHex.toInt(), (165 * alphaFactor).toInt())
            val bot = applyAlpha(palette.bottomColorHex.toInt(), (235 * alphaFactor).toInt())
            scrimPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(top, mid, bot),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, scrimPaint)
            scrimPaint.shader = null
        }

        private fun drawMotionLayer(
            canvas: Canvas,
            w: Float,
            h: Float,
            motion: MotionStyle,
            palette: WallpaperPalette,
            timeSec: Float
        ) {
            val accent = palette.accentHex.toInt()
            val r = Color.red(accent)
            val g = Color.green(accent)
            val b = Color.blue(accent)

            fxPaint.shader = null
            when (motion) {
                MotionStyle.GOLDEN_MOTES -> {
                    fxPaint.style = Paint.Style.FILL
                    particles.forEach { p ->
                        val progress = (p.yRatio - timeSec * p.speed) % 1f
                        val y = (if (progress < 0f) progress + 1f else progress) * h
                        val x = (p.xRatio + 0.03f * sin(timeSec * 0.7f + p.phase)) * w
                        val twinkle = (0.45f + 0.55f * sin(timeSec * 1.5f + p.phase)).coerceIn(0.15f, 1f)
                        fxPaint.color = Color.argb((145 * twinkle).toInt(), r, g, b)
                        canvas.drawCircle(x, y, (2.4f * p.radiusFactor) * (w / 400f), fxPaint)
                    }
                }

                MotionStyle.CELESTIAL_STARS -> {
                    fxPaint.style = Paint.Style.FILL
                    particles.forEach { p ->
                        val x = p.xRatio * w
                        val y = p.yRatio * h * 0.76f
                        val twinkle = (0.25f + 0.75f * (sin(timeSec * 2.1f + p.phase) * 0.5f + 0.5f))
                        fxPaint.color = Color.argb((210 * twinkle).toInt(), 255, 248, 234)
                        canvas.drawCircle(x, y, (1.9f * p.radiusFactor) * (w / 400f), fxPaint)
                    }
                }

                MotionStyle.MORNING_MIST -> {
                    fxPaint.style = Paint.Style.FILL
                    for (layer in 0..3) {
                        val cy = h * (0.28f + layer * 0.18f) + sin(timeSec * 0.35f + layer) * h * 0.025f
                        val cx = w * (0.5f + 0.22f * sin(timeSec * 0.2f + layer * 1.6f))
                        fxPaint.shader = RadialGradient(
                            cx, cy, w * 0.72f,
                            Color.argb(42, 248, 244, 236),
                            Color.TRANSPARENT,
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(cx, cy, w * 0.72f, fxPaint)
                    }
                    fxPaint.shader = null
                }

                MotionStyle.STILL_WATERS -> {
                    fxPaint.style = Paint.Style.STROKE
                    fxPaint.strokeWidth = 2.2f * (w / 400f)
                    for (ring in 0..4) {
                        val cycle = ((timeSec * 0.16f + ring * 0.2f) % 1f)
                        val radius = min(w, h) * (0.08f + cycle * 0.44f)
                        val alpha = ((1f - cycle) * 95f).toInt().coerceIn(0, 255)
                        fxPaint.color = Color.argb(alpha, r, g, b)
                        canvas.drawOval(
                            w * 0.5f - radius,
                            h * 0.73f - radius * 0.28f,
                            w * 0.5f + radius,
                            h * 0.73f + radius * 0.28f,
                            fxPaint
                        )
                    }
                }

                MotionStyle.LANTERN_GLOW -> {
                    fxPaint.style = Paint.Style.FILL
                    particles.take(16).forEach { p ->
                        val progress = (p.yRatio - timeSec * p.speed * 0.65f) % 1f
                        val y = (if (progress < 0f) progress + 1f else progress) * h
                        val x = (p.xRatio + 0.04f * cos(timeSec * 0.5f + p.phase)) * w
                        val rad = (14f * p.radiusFactor) * (w / 400f)
                        fxPaint.shader = RadialGradient(
                            x, y, rad,
                            Color.argb(95, r, g, b),
                            Color.TRANSPARENT,
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(x, y, rad, fxPaint)
                    }
                    fxPaint.shader = null
                }

                MotionStyle.WIND_PETALS -> {
                    fxPaint.style = Paint.Style.FILL
                    particles.take(24).forEach { p ->
                        val xProg = (p.xRatio + timeSec * p.speed * 1.1f) % 1f
                        val yProg = (p.yRatio + timeSec * p.speed * 0.55f) % 1f
                        val x = xProg * w
                        val y = yProg * h + sin(timeSec * 1.2f + p.phase) * 18f
                        val size = (4.5f * p.radiusFactor) * (w / 400f)
                        fxPaint.color = Color.argb(125, r, g, b)
                        canvas.save()
                        canvas.translate(x, y)
                        canvas.rotate((timeSec * 25f + p.phase * 40f) % 360f)
                        canvas.drawOval(-size, -size * 0.45f, size, size * 0.45f, fxPaint)
                        canvas.restore()
                    }
                }
            }
        }

        private fun drawVerseTypography(
            canvas: Canvas,
            w: Float,
            h: Float,
            data: ActiveWallpaperSnapshot,
            palette: WallpaperPalette
        ) {
            val horizontalPad = w * 0.11f
            val contentWidth = (w - horizontalPad * 2f).toInt().coerceAtLeast(120)
            val baseTextSize = (w * 0.064f).coerceIn(36f, 76f)
            versePaint.textSize = if (data.verseText.length > 160) baseTextSize * 0.84f else baseTextSize

            val quoted = "\u201C${data.verseText}\u201D"
            val verseLayout = StaticLayout.Builder
                .obtain(quoted, 0, quoted.length, versePaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.22f)
                .setIncludePad(false)
                .build()

            refPaint.textSize = (w * 0.032f).coerceIn(22f, 38f)
            notePaint.textSize = (w * 0.030f).coerceIn(20f, 34f)

            val noteLayout = if (data.showReflection && data.tailoredNote.isNotBlank()) {
                StaticLayout.Builder
                    .obtain(data.tailoredNote, 0, data.tailoredNote.length, notePaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(0f, 1.2f)
                    .setIncludePad(false)
                    .build()
            } else {
                null
            }

            val totalHeight = verseLayout.height + 64f + refPaint.textSize + (noteLayout?.height?.plus(32f) ?: 0f)
            val topY = (h - totalHeight) * 0.46f

            // Subtle antique gold ornamental rule above verse
            val accent = palette.accentHex.toInt()
            linePaint.color = applyAlpha(accent, 195)
            linePaint.strokeWidth = 2.5f
            val ruleHalf = w * 0.08f
            canvas.drawLine(w * 0.5f - ruleHalf, topY - 34f, w * 0.5f + ruleHalf, topY - 34f, linePaint)

            canvas.save()
            canvas.translate(horizontalPad, topY)
            verseLayout.draw(canvas)
            canvas.restore()

            val refY = topY + verseLayout.height + 54f
            canvas.drawText(
                "${data.verseReference.uppercase()}  ·  ${data.translation}",
                w * 0.5f,
                refY,
                refPaint
            )

            if (noteLayout != null) {
                canvas.save()
                canvas.translate(horizontalPad, refY + 28f)
                noteLayout.draw(canvas)
                canvas.restore()
            }
        }

        private fun applyAlpha(color: Int, alpha: Int): Int {
            return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        }
    }

    private data class ParticleSeed(
        val xRatio: Float,
        val yRatio: Float,
        val speed: Float,
        val radiusFactor: Float,
        val phase: Float
    )

    companion object {
        private const val FRAME_DELAY_MS = 33L // Smooth ~30fps low-power live wallpaper animation
    }
}
