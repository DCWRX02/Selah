package com.example.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.firebase.SelahAiService
import com.example.data.firebase.configureAppCheck
import com.example.data.local.ActiveWallpaperStore
import com.example.data.local.CalendarContextReader
import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.ContrastBackingStyle
import com.example.data.model.CycleInterval
import com.example.data.model.MotionStyle
import com.example.data.model.UserSettings
import com.example.data.model.VerseFontStyle
import com.example.data.model.VerseTextColor
import com.example.data.model.VerseVerticalAlignment
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import com.example.scheduler.BackgroundCycleArchiver
import com.example.scheduler.DailyRotationScheduler
import com.example.widget.SelahWidgetProvider
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Native Android Live Wallpaper Service rendering HD moving landscapes,
 * animated atmospheric particles/aurora/mist/water ripples, and the tailored Bible verse
 * with customizable typography, color, contrast backing, vertical alignment, and optional
 * unlock-triggered background/verse cycling.
 * Touch events are intentionally disabled so homescreen and app drawer gestures work normally.
 */
class SelahWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = SelahLiveEngine()

    private inner class SelahLiveEngine : Engine() {

        private val handler = Handler(Looper.getMainLooper())
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val store by lazy { ActiveWallpaperStore(applicationContext) }
        @Volatile
        private var snapshot: ActiveWallpaperSnapshot = store.getActiveSnapshot()
        private var visible = false
        private var startTimeMs = System.currentTimeMillis()
        private var cachedScene: WallpaperScene? = null
        private var cachedBitmap: Bitmap? = null
        private var lastUnlockCycleMs = 0L
        private var unlockReceiverRegistered = false
        private val catchUpInFlight = AtomicBoolean(false)

        private val typefaceCache = mutableMapOf<VerseFontStyle, Typeface>()

        private val sansTypeface: Typeface by lazy {
            ResourcesCompat.getFont(applicationContext, R.font.plus_jakarta_sans) ?: Typeface.SANS_SERIF
        }

        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val backingPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val backingBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }

        private val versePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val refPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansTypeface
            letterSpacing = 0.14f
            textAlign = Paint.Align.CENTER
        }
        private val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansTypeface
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
            handler.post {
                val fresh = store.getActiveSnapshot()
                snapshot = fresh
                ensureBitmapLoaded(fresh.scene)
                if (visible) {
                    drawFrame()
                }
            }
        }

        private val unlockReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_USER_PRESENT) return
                if (isPreview) return
                if (!store.isAutoRotateEnabled()) return

                val interval = store.getCycleInterval()
                val now = System.currentTimeMillis()

                // 1. Quiet Hours gate: never burn a verse, call AI, or write to Archive during sleep
                if (store.isCurrentlyInQuietHours(now)) {
                    if (interval == CycleInterval.ON_UNLOCK) {
                        store.markMissedCycleDuringQuietHours()
                    }
                    SelahWidgetProvider.refreshAllWidgets(applicationContext)
                    return
                }

                // 2. Outside Quiet Hours: run either for ON_UNLOCK mode OR for a single Morning
                //    Wake-Up catch-up when a cycle was paused during Quiet Hours.
                val isMorningCatchUp = store.hasMissedCycleDuringQuietHours()
                if (interval != CycleInterval.ON_UNLOCK && !isMorningCatchUp) return

                if (now - lastUnlockCycleMs < UNLOCK_DEBOUNCE_MS) return
                if (store.shouldSkipBackgroundTrigger(interval, now)) return
                lastUnlockCycleMs = now

                val calendarEvents = if (
                    store.isCalendarContextEnabled() &&
                    CalendarContextReader.hasCalendarPermission(applicationContext)
                ) {
                    CalendarContextReader.readUpcomingEvents(applicationContext)
                } else {
                    emptyList()
                }
                val tailorProfile = store.getCachedTailorProfile(
                    calendarSignals = calendarEvents.map { it.title }
                )

                // Morning wake-up catch-up for a scheduled interval: attempt Tailor-prioritized AI
                // crafting first (offline fallback to Tailor-scored deck) and reset interval timer.
                if (isMorningCatchUp && interval != CycleInterval.ON_UNLOCK) {
                    if (!catchUpInFlight.compareAndSet(false, true)) return
                    engineScope.launch {
                        try {
                            var fresh: ActiveWallpaperSnapshot? = withTimeoutOrNull(12_000L) {
                                runCatching {
                                    configureAppCheck(applicationContext, null)
                                    val userId = runCatching { Firebase.auth.currentUser?.uid }.getOrNull().orEmpty()
                                    val previous = store.getActiveSnapshotOrNull()
                                    val settings = UserSettings(
                                        userId = userId,
                                        translation = tailorProfile.translation,
                                        currentFeelings = tailorProfile.feelings,
                                        challenges = tailorProfile.challenges,
                                        plans = tailorProfile.plans,
                                        interests = tailorProfile.interests,
                                        recentInteractions = tailorProfile.recentInteractions,
                                        calendarContextEnabled = tailorProfile.calendarContextEnabled
                                    )
                                    val crafted = SelahAiService().craftTailoredPairing(
                                        userId = userId,
                                        settings = settings,
                                        upcomingCalendar = calendarEvents,
                                        seenCombinationKeys = store.getSeenCombinationKeys(),
                                        seenReferences = store.getRecentShownReferences(limit = 120),
                                        previousScene = previous?.scene,
                                        previousMotion = previous?.motion,
                                        previousPalette = previous?.palette,
                                        suggestedUnseenReferences = store.peekUpcomingUnseenReferences(8, tailorProfile)
                                    )
                                    store.commitAiBackgroundPairing(
                                        pairing = crafted,
                                        interval = interval,
                                        cycledAtMillis = now
                                    )
                                }.getOrNull()
                            }

                            if (fresh == null && store.hasMissedCycleDuringQuietHours()) {
                                fresh = store.executeAtomicBackgroundCycle(
                                    interval = interval,
                                    cycleContextPrefix = "Morning Wake-Up",
                                    cycledAtMillis = now,
                                    tailorProfile = tailorProfile
                                )
                            }

                            val committed = fresh ?: return@launch
                            handler.post {
                                snapshot = committed
                                ensureBitmapLoaded(committed.scene)
                                if (visible) {
                                    drawFrame()
                                }
                            }
                            // Reset the interval timer from this morning wake-up moment
                            DailyRotationScheduler.scheduleRotation(
                                context = applicationContext,
                                hourOfDay = store.getRotationHour(),
                                minute = store.getRotationMinute(),
                                enabled = true,
                                cycleInterval = interval,
                                lastRotationMillis = now,
                                quietHoursEnabled = store.isQuietHoursEnabled(),
                                quietHoursStartMinutes = store.getQuietHoursStartMinutes(),
                                quietHoursEndMinutes = store.getQuietHoursEndMinutes(),
                                hasMissedCycleDuringQuietHours = false
                            )
                            SelahWidgetProvider.refreshAllWidgets(applicationContext)
                            BackgroundCycleArchiver.syncPendingCyclesToFirestore(applicationContext)
                        } finally {
                            catchUpInFlight.set(false)
                        }
                    }
                    return
                }

                // Instant Tailor-prioritized unlock rotation (also handles ON_UNLOCK morning catch-up)
                val fresh = store.executeAtomicBackgroundCycle(
                    interval = CycleInterval.ON_UNLOCK,
                    cycleContextPrefix = if (isMorningCatchUp) "Morning Wake-Up" else "Screen Unlock",
                    cycledAtMillis = now,
                    tailorProfile = tailorProfile
                ) ?: return
                handler.post {
                    snapshot = fresh
                    ensureBitmapLoaded(fresh.scene)
                    if (visible) {
                        drawFrame()
                    }
                }
                SelahWidgetProvider.refreshAllWidgets(applicationContext)

                engineScope.launch {
                    BackgroundCycleArchiver.syncPendingCyclesToFirestore(applicationContext)
                }
            }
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

            if (!isPreview) {
                runCatching {
                    ContextCompat.registerReceiver(
                        applicationContext,
                        unlockReceiver,
                        IntentFilter(Intent.ACTION_USER_PRESENT),
                        ContextCompat.RECEIVER_EXPORTED
                    )
                    unlockReceiverRegistered = true
                }
            }
        }

        override fun onDestroy() {
            super.onDestroy()
            handler.removeCallbacks(drawRunnable)
            engineScope.cancel()
            store.unregisterChangeListener(prefsListener)
            if (unlockReceiverRegistered) {
                runCatching { applicationContext.unregisterReceiver(unlockReceiver) }
                unlockReceiverRegistered = false
            }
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

        private fun resolveTypeface(style: VerseFontStyle): Typeface {
            return typefaceCache.getOrPut(style) {
                val base = ResourcesCompat.getFont(applicationContext, style.fontRes)
                    ?: when (style) {
                        VerseFontStyle.SANS_SERIF, VerseFontStyle.MODERN_BOLD -> Typeface.SANS_SERIF
                        else -> Typeface.SERIF
                    }
                if (style.isBold) Typeface.create(base, Typeface.BOLD) else base
            }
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
                val scrimAlpha = if (palette.isBright) 0.72f else 0.56f
                drawPaletteScrim(canvas, w, h, palette, alphaFactor = scrimAlpha)
            } else {
                drawProceduralBackdrop(canvas, w, h, data.scene, palette, timeSec)
                val scrimAlpha = if (palette.isBright) 0.16f else 0.25f
                drawPaletteScrim(canvas, w, h, palette, alphaFactor = scrimAlpha)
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
            when (scene) {
                WallpaperScene.CELESTIAL_AURORA -> {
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
                }

                WallpaperScene.QUIET_PINES -> {
                    val glowX = w * (0.5f + 0.05f * sin(timeSec * 0.10f))
                    val glowY = h * 0.58f
                    fxPaint.style = Paint.Style.FILL
                    fxPaint.shader = RadialGradient(
                        glowX, glowY, max(w, h) * 0.58f,
                        intArrayOf(
                            Color.argb(66, Color.red(accent), Color.green(accent), Color.blue(accent)),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(0f, 0f, w, h, fxPaint)
                    fxPaint.shader = null

                    val ridgeHeights = floatArrayOf(0.64f, 0.74f, 0.85f)
                    val ridgeAlphas = intArrayOf(118, 174, 230)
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

                        val baseColor = if (layer == 0) palette.midColorHex.toInt() else palette.bottomColorHex.toInt()
                        fxPaint.style = Paint.Style.FILL
                        fxPaint.shader = null
                        fxPaint.color = applyAlpha(baseColor, ridgeAlphas[layer])
                        canvas.drawPath(ridgePath, fxPaint)

                        if (layer < 2) {
                            val fogX = w * (0.5f + 0.18f * sin(timeSec * (0.14f + layer * 0.05f) + layer * 2.0f))
                            val fogY = baseY + h * 0.065f
                            fxPaint.shader = RadialGradient(
                                fogX, fogY, w * 0.85f,
                                Color.argb(34 - layer * 6, 242, 240, 234),
                                Color.TRANSPARENT,
                                Shader.TileMode.CLAMP
                            )
                            canvas.drawOval(
                                fogX - w * 0.85f,
                                fogY - h * 0.09f,
                                fogX + w * 0.85f,
                                fogY + h * 0.09f,
                                fxPaint
                            )
                            fxPaint.shader = null
                        }
                    }
                }

                WallpaperScene.MOONLIT_RIDGE -> {
                    val moonX = w * 0.74f
                    val moonY = h * 0.19f
                    val moonR = min(w, h) * 0.052f

                    fxPaint.style = Paint.Style.FILL
                    fxPaint.shader = RadialGradient(
                        moonX, moonY, moonR * 4.4f,
                        intArrayOf(
                            Color.argb(68, Color.red(accent), Color.green(accent), Color.blue(accent)),
                            Color.argb(20, Color.red(accent), Color.green(accent), Color.blue(accent)),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(moonX, moonY, moonR * 4.4f, fxPaint)
                    fxPaint.shader = null

                    fxPaint.color = Color.argb(214, 247, 244, 236)
                    canvas.drawCircle(moonX, moonY, moonR, fxPaint)
                    fxPaint.color = applyAlpha(palette.topColorHex.toInt(), 245)
                    canvas.drawCircle(moonX - moonR * 0.34f, moonY - moonR * 0.12f, moonR * 0.88f, fxPaint)

                    for (band in 0..2) {
                        val cx = w * (0.5f + 0.20f * sin(timeSec * (0.11f + band * 0.03f) + band * 1.9f))
                        val cy = h * (0.27f + band * 0.11f)
                        fxPaint.shader = RadialGradient(
                            cx, cy, w * 0.72f,
                            Color.argb(28 - band * 4, Color.red(accent), Color.green(accent), Color.blue(accent)),
                            Color.TRANSPARENT,
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawOval(
                            cx - w * 0.72f,
                            cy - h * 0.048f,
                            cx + w * 0.72f,
                            cy + h * 0.048f,
                            fxPaint
                        )
                    }
                    fxPaint.shader = null

                    fxPaint.shader = RadialGradient(
                        w * 0.52f, h * 0.74f, max(w, h) * 0.52f,
                        Color.argb(62, Color.red(accent), Color.green(accent), Color.blue(accent)),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(0f, 0f, w, h, fxPaint)
                    fxPaint.shader = null

                    val farRidge = Path().apply {
                        moveTo(0f, h)
                        lineTo(0f, h * 0.75f)
                        cubicTo(w * 0.24f, h * 0.67f, w * 0.44f, h * 0.77f, w * 0.66f, h * 0.71f)
                        cubicTo(w * 0.82f, h * 0.67f, w * 0.92f, h * 0.72f, w, h * 0.74f)
                        lineTo(w, h)
                        close()
                    }
                    fxPaint.color = applyAlpha(palette.midColorHex.toInt(), 148)
                    canvas.drawPath(farRidge, fxPaint)

                    val rimStroke = Path().apply {
                        moveTo(0f, h * 0.75f)
                        cubicTo(w * 0.24f, h * 0.67f, w * 0.44f, h * 0.77f, w * 0.66f, h * 0.71f)
                        cubicTo(w * 0.82f, h * 0.67f, w * 0.92f, h * 0.72f, w, h * 0.74f)
                    }
                    fxPaint.style = Paint.Style.STROKE
                    fxPaint.strokeWidth = 2.0f
                    fxPaint.color = Color.argb(62, Color.red(accent), Color.green(accent), Color.blue(accent))
                    canvas.drawPath(rimStroke, fxPaint)

                    val nearRidge = Path().apply {
                        moveTo(0f, h)
                        lineTo(0f, h * 0.84f)
                        cubicTo(w * 0.28f, h * 0.79f, w * 0.58f, h * 0.88f, w, h * 0.80f)
                        lineTo(w, h)
                        close()
                    }
                    fxPaint.style = Paint.Style.FILL
                    fxPaint.color = applyAlpha(palette.bottomColorHex.toInt(), 235)
                    canvas.drawPath(nearRidge, fxPaint)
                }

                else -> {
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

                MotionStyle.RISING_EMBERS -> {
                    fxPaint.style = Paint.Style.FILL
                    particles.take(20).forEach { p ->
                        val progress = (p.yRatio - timeSec * p.speed * 0.72f) % 1f
                        val yNorm = if (progress < 0f) progress + 1f else progress
                        val y = yNorm * h
                        val sway = sin(timeSec * 1.15f + p.phase) * 0.024f +
                            cos(timeSec * 0.65f + p.phase * 1.4f) * 0.012f
                        val x = (p.xRatio + sway) * w
                        val fadeOut = (yNorm / 0.85f).coerceIn(0f, 1f) * ((1f - yNorm) / 0.14f).coerceIn(0f, 1f)
                        val flicker = 0.55f + 0.45f * (sin(timeSec * 3.0f + p.phase) * 0.5f + 0.5f)
                        val coreAlpha = (200f * fadeOut * flicker).toInt().coerceIn(0, 220)
                        val glowAlpha = (92f * fadeOut * flicker).toInt().coerceIn(0, 120)
                        val rad = (4.6f * p.radiusFactor) * (w / 400f)
                        fxPaint.shader = RadialGradient(
                            x, y, rad,
                            intArrayOf(
                                Color.argb(coreAlpha, 255, 226, 168),
                                Color.argb(glowAlpha, 255, 155, 74),
                                Color.TRANSPARENT
                            ),
                            floatArrayOf(0f, 0.45f, 1f),
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(x, y, rad, fxPaint)
                    }
                    fxPaint.shader = null
                }

                MotionStyle.GENTLE_SNOWFALL -> {
                    fxPaint.style = Paint.Style.FILL
                    particles.take(36).forEachIndexed { idx, p ->
                        val depth = idx % 3
                        val speedFactor = 0.42f + depth * 0.24f
                        val yNorm = (p.yRatio + timeSec * p.speed * speedFactor) % 1f
                        val y = yNorm * h
                        val sway = sin(timeSec * (0.75f + depth * 0.2f) + p.phase) * (0.016f + depth * 0.008f)
                        val x = ((p.xRatio + sway + 1f) % 1f) * w
                        val flakeR = (1.3f + depth * 1.05f) * (w / 400f)
                        val alpha = 66 + depth * 42
                        fxPaint.color = Color.argb(alpha, 248, 250, 255)
                        canvas.drawCircle(x, y, flakeR, fxPaint)
                    }
                }

                MotionStyle.RAIN_STREAKS -> {
                    fxPaint.style = Paint.Style.STROKE
                    fxPaint.strokeCap = Paint.Cap.ROUND
                    fxPaint.strokeWidth = 1.2f * (w / 400f)
                    particles.take(32).forEachIndexed { idx, p ->
                        val speedFactor = 4.2f + (idx % 4) * 0.9f
                        val yNorm = (p.yRatio + timeSec * p.speed * speedFactor) % 1f
                        val y = yNorm * h
                        val xNorm = (p.xRatio - yNorm * 0.14f + 1f) % 1f
                        val x = xNorm * w
                        val bottomFade = (1f - ((yNorm - 0.56f) / 0.44f).coerceIn(0f, 1f))
                        val topFade = (yNorm / 0.08f).coerceIn(0f, 1f)
                        val alpha = (72f * bottomFade * topFade).toInt().coerceIn(0, 90)
                        val len = (20f + (idx % 4) * 7f) * (w / 400f)
                        fxPaint.color = Color.argb(alpha, 230, 238, 250)
                        canvas.drawLine(x, y, x - len * 0.22f, y + len, fxPaint)
                    }
                    fxPaint.style = Paint.Style.FILL
                }

                MotionStyle.SUNBEAMS -> {
                    fxPaint.style = Paint.Style.FILL
                    for (shaft in 0..3) {
                        val breathe = 0.055f + 0.045f * (sin(timeSec * 0.24f + shaft * 1.35f) * 0.5f + 0.5f)
                        val drift = sin(timeSec * 0.12f + shaft * 1.1f) * w * 0.03f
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
                        fxPaint.shader = LinearGradient(
                            0f, 0f, 0f, h * 0.92f,
                            intArrayOf(
                                Color.argb((breathe * 255f).toInt(), r, g, b),
                                Color.argb((breathe * 115f).toInt(), r, g, b),
                                Color.TRANSPARENT
                            ),
                            floatArrayOf(0f, 0.5f, 1f),
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawPath(shaftPath, fxPaint)
                    }
                    fxPaint.shader = null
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
            // Do not draw any placeholder/index-0 verse before a persisted verse is loaded
            if (data.verseText.isBlank() || data.verseReference.isBlank()) return

            val horizontalPad = w * 0.11f
            val contentWidth = (w - horizontalPad * 2f).toInt().coerceAtLeast(120)
            val scale = data.fontScale.coerceIn(0.75f, 1.40f)
            val resolved = data.resolvedTypography()

            val fontFactor = when (resolved.fontStyle) {
                VerseFontStyle.SCRIPT -> 1.06f
                VerseFontStyle.SANS_SERIF, VerseFontStyle.MODERN_BOLD -> 0.86f
                VerseFontStyle.CLASSIC_DISPLAY -> 0.84f
                VerseFontStyle.SERIF -> 1.0f
            }

            val baseTextSize = (w * 0.062f).coerceIn(34f, 74f) * fontFactor * scale
            versePaint.typeface = resolveTypeface(resolved.fontStyle)
            versePaint.color = resolved.textColor.colorHex.toInt()
            versePaint.textSize = if (data.verseText.length > 160) baseTextSize * 0.84f else baseTextSize

            val accent = palette.accentHex.toInt()
            refPaint.color = resolved.referenceColorHex.toInt()
            notePaint.color = resolved.noteColorHex.toInt()

            // Apply high-contrast shadow matched to ink luminance and wallpaper palette
            val matchedShadow = resolved.shadowColorHex.toInt()
            when (data.contrastBacking) {
                ContrastBackingStyle.SHADOW -> {
                    versePaint.setShadowLayer(14f, 0f, 4f, matchedShadow)
                    refPaint.setShadowLayer(10f, 0f, 3f, matchedShadow)
                    notePaint.setShadowLayer(9f, 0f, 2f, matchedShadow)
                }
                ContrastBackingStyle.SOFT_SCRIM, ContrastBackingStyle.PILL_HALO -> {
                    val softShadow = applyAlpha(matchedShadow, 150)
                    versePaint.setShadowLayer(8f, 0f, 2f, softShadow)
                    refPaint.setShadowLayer(6f, 0f, 2f, softShadow)
                    notePaint.setShadowLayer(6f, 0f, 2f, softShadow)
                }
                ContrastBackingStyle.LIGHT_FROST, ContrastBackingStyle.NONE -> {
                    versePaint.clearShadowLayer()
                    refPaint.clearShadowLayer()
                    notePaint.clearShadowLayer()
                }
            }

            val quoted = "\u201C${data.verseText}\u201D"
            val verseLayout = StaticLayout.Builder
                .obtain(quoted, 0, quoted.length, versePaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.22f)
                .setIncludePad(false)
                .build()

            refPaint.textSize = (w * 0.030f).coerceIn(20f, 36f) * (0.88f + (scale - 1f) * 0.35f)
            notePaint.textSize = (w * 0.029f).coerceIn(19f, 34f) * (0.90f + (scale - 1f) * 0.35f)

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

            val ruleGap = 34f
            val totalHeight = ruleGap + verseLayout.height + 58f + refPaint.textSize + (noteLayout?.height?.plus(30f) ?: 0f)
            val safeTop = h * 0.15f
            val safeBottom = h * 0.14f
            val maxTopY = (h - totalHeight - safeBottom).coerceAtLeast(safeTop)

            val blockTopY = when (data.verticalAlignment) {
                VerseVerticalAlignment.TOP -> safeTop
                VerseVerticalAlignment.CENTER -> ((h - totalHeight) * 0.46f).coerceIn(safeTop, maxTopY)
                VerseVerticalAlignment.BOTTOM -> maxTopY
            }
            val verseTopY = blockTopY + ruleGap

            // Optional contrast backing panel or halo behind text block
            val padX = w * 0.055f
            val padY = 44f
            val cardRect = RectF(
                (horizontalPad - padX).coerceAtLeast(w * 0.04f),
                blockTopY - padY,
                (w - horizontalPad + padX).coerceAtMost(w * 0.96f),
                blockTopY + totalHeight + padY * 0.85f
            )
            when (data.contrastBacking) {
                ContrastBackingStyle.SOFT_SCRIM -> {
                    backingPaint.shader = null
                    backingPaint.style = Paint.Style.FILL
                    backingPaint.color = Color.argb(148, 8, 12, 24)
                    canvas.drawRoundRect(cardRect, 42f, 42f, backingPaint)
                    backingBorderPaint.color = applyAlpha(accent, 95)
                    canvas.drawRoundRect(cardRect, 42f, 42f, backingBorderPaint)
                }
                ContrastBackingStyle.LIGHT_FROST -> {
                    backingPaint.shader = null
                    backingPaint.style = Paint.Style.FILL
                    backingPaint.color = Color.argb(215, 247, 242, 232)
                    canvas.drawRoundRect(cardRect, 42f, 42f, backingPaint)
                    backingBorderPaint.color = Color.argb(115, 160, 128, 72)
                    canvas.drawRoundRect(cardRect, 42f, 42f, backingBorderPaint)
                }
                ContrastBackingStyle.PILL_HALO -> {
                    val cx = cardRect.centerX()
                    val cy = cardRect.centerY()
                    val rad = max(cardRect.width(), cardRect.height()) * 0.72f
                    backingPaint.style = Paint.Style.FILL
                    backingPaint.shader = RadialGradient(
                        cx, cy, rad,
                        intArrayOf(
                            Color.argb(165, 6, 10, 20),
                            Color.argb(95, 6, 10, 20),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.58f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(cx, cy, rad, backingPaint)
                    backingPaint.shader = null
                }
                ContrastBackingStyle.SHADOW, ContrastBackingStyle.NONE -> Unit
            }

            // Subtle ornamental rule above verse matched to wallpaper & ink contrast
            linePaint.color = resolved.ruleColorHex.toInt()
            linePaint.strokeWidth = 2.5f
            val ruleHalf = w * 0.08f
            canvas.drawLine(w * 0.5f - ruleHalf, blockTopY, w * 0.5f + ruleHalf, blockTopY, linePaint)

            canvas.save()
            canvas.translate(horizontalPad, verseTopY)
            verseLayout.draw(canvas)
            canvas.restore()

            val refY = verseTopY + verseLayout.height + 52f
            canvas.drawText(
                "${data.verseReference.uppercase()}  ·  ${data.translation}",
                w * 0.5f,
                refY,
                refPaint
            )

            if (noteLayout != null) {
                canvas.save()
                canvas.translate(horizontalPad, refY + 26f)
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
        private const val UNLOCK_DEBOUNCE_MS = 2_000L
    }
}
