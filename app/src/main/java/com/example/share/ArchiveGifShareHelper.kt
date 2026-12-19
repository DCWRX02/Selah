package com.example.share

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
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
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.ContrastBackingStyle
import com.example.data.model.DailyPairing
import com.example.data.model.MotionStyle
import com.example.data.model.UserSettings
import com.example.data.model.VerseFontStyle
import com.example.data.model.VerseVerticalAlignment
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class GifAspectRatio(
    val width: Int,
    val height: Int,
    val shortLabel: String,
    val dimensionsLabel: String
) {
    STORY_9_16(540, 960, "9:16 Story", "540×960"),
    SQUARE_1_1(640, 640, "1:1 Square", "640×640")
}

sealed interface ShareGifOutcome {
    data object SharedViaSheet : ShareGifOutcome
    data class SavedFallback(val fileName: String) : ShareGifOutcome
}

data class GifRenderProgress(
    val fraction: Float,
    val stageLabel: String,
    val previewBitmap: Bitmap? = null
)

/**
 * Self-contained off-screen canvas renderer and native Android GIF share helper for Rheme Archive
 * pairings. Renders a calm, meditative ~4.25-second seamless looping animated GIF (25 frames at
 * 170 ms/frame, ~5.9 fps) matching Rheme's moving wallpaper visuals, readability scrim, and user
 * typography settings, with dynamic long-verse auto-fit scaling, automatic cache cleanup,
 * 9:16 Story / 1:1 Square support, and a subtle "RHEME" watermark along the bottom edge.
 */
object ArchiveGifShareHelper {

    internal const val FRAME_COUNT = 25
    internal const val FRAME_DELAY_CS = 17 // 170 ms/frame (~5.9 fps) -> 4.25s calm seamless loop
    private const val SHARED_GIFS_DIR = "shared_gifs"
    private const val EXPORT_FILE_NAME = "rheme-verse.gif"

    internal const val MIN_FIT_SCALE = 0.42f
    internal const val FIT_SCALE_STEP = 0.04f

    private val particles: List<ParticleSeed> = List(42) { idx ->
        val seed = (idx + 1) * 37.13f
        ParticleSeed(
            xRatio = ((sin(seed) * 0.5f + 0.5f) * 0.94f + 0.03f),
            yRatio = ((cos(seed * 1.7f) * 0.5f + 0.5f)),
            phaseOffset = (idx.toFloat() / 42f),
            radiusFactor = 0.55f + (idx % 5) * 0.25f,
            phase = seed * 0.9f
        )
    }

    /**
     * Deletes any previous GIF or temporary files inside [shareDir] so repeated shares never
     * accumulate stale files in app cache.
     */
    internal fun clearSharedGifsCache(shareDir: File) {
        if (!shareDir.exists()) return
        shareDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                file.delete()
            }
        }
    }

    /**
     * Pure step-down helper used to scale long verses proportionally until [measureTotalHeight]
     * fits within [maxAllowedHeight]. Returns `1.0f` unchanged for short and medium verses that
     * already fit comfortably.
     */
    internal fun computeDynamicFitScale(
        maxAllowedHeight: Float,
        measureTotalHeight: (fitScale: Float) -> Float
    ): Float {
        var fitScale = 1.0f
        while (fitScale > MIN_FIT_SCALE && measureTotalHeight(fitScale) > maxAllowedHeight) {
            fitScale = (fitScale - FIT_SCALE_STEP).coerceAtLeast(MIN_FIT_SCALE)
        }
        return fitScale
    }

    /**
     * Renders a single static preview frame (identical to frame 0 of the exported GIF, using the
     * exact same Canvas compositing, center-crop logic, dynamic long-verse text scaling, contrast
     * backing, and bottom "RHEME" watermark) on [Dispatchers.Default] for the chosen [aspectRatio].
     */
    suspend fun renderPreviewBitmap(
        context: Context,
        pairing: DailyPairing,
        settings: UserSettings,
        aspectRatio: GifAspectRatio = GifAspectRatio.STORY_9_16
    ): Bitmap = withContext(Dispatchers.Default) {
        val appContext = context.applicationContext
        val snapshot = pairing.toSnapshot(settings)
        val gifWidth = aspectRatio.width
        val gifHeight = aspectRatio.height

        val sceneBitmap = loadScaledSceneBitmap(appContext, snapshot.scene, gifWidth, gifHeight)
        val previewBitmap = Bitmap.createBitmap(gifWidth, gifHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(previewBitmap)
            val renderer = OffscreenWallpaperFrameRenderer(appContext, sceneBitmap)
            currentCoroutineContext().ensureActive()
            renderer.renderFrame(canvas, loopProgress = 0f, data = snapshot)
            previewBitmap
        } catch (e: Exception) {
            previewBitmap.recycle()
            throw e
        } finally {
            sceneBitmap?.recycle()
        }
    }

    /**
     * Generates an animated GIF for [pairing] styled with [settings] at [aspectRatio] on
     * [Dispatchers.Default]. Clears stale cache files before writing, emits a live frame-0 preview
     * bitmap right away, supports cooperative cancellation, and deletes any partial file if cancelled.
     */
    suspend fun generateAnimatedGifFile(
        context: Context,
        pairing: DailyPairing,
        settings: UserSettings,
        aspectRatio: GifAspectRatio = GifAspectRatio.STORY_9_16,
        onProgress: (GifRenderProgress) -> Unit = {}
    ): File = withContext(Dispatchers.Default) {
        val appContext = context.applicationContext
        val snapshot = pairing.toSnapshot(settings)
        val gifWidth = aspectRatio.width
        val gifHeight = aspectRatio.height

        val shareDir = File(appContext.cacheDir, SHARED_GIFS_DIR).apply { mkdirs() }
        // Automatic cache cleanup: clear previous GIF/temp files before generating the new export
        clearSharedGifsCache(shareDir)

        val outputFile = File(shareDir, EXPORT_FILE_NAME)
        val tempFile = File(shareDir, "rheme-verse-tmp-${System.currentTimeMillis()}.gif")

        val sceneBitmap = loadScaledSceneBitmap(appContext, snapshot.scene, gifWidth, gifHeight)
        val frameBitmap = Bitmap.createBitmap(gifWidth, gifHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frameBitmap)
        val renderer = OffscreenWallpaperFrameRenderer(appContext, sceneBitmap)
        var previewSnapshot: Bitmap? = null

        try {
            val frames = ArrayList<IntArray>(FRAME_COUNT)
            for (frameIdx in 0 until FRAME_COUNT) {
                currentCoroutineContext().ensureActive()
                val loopProgress = frameIdx.toFloat() / FRAME_COUNT.toFloat()
                renderer.renderFrame(canvas, loopProgress, snapshot)

                if (frameIdx == 0) {
                    previewSnapshot = frameBitmap.copy(Bitmap.Config.ARGB_8888, false)
                }

                val pixels = IntArray(gifWidth * gifHeight)
                frameBitmap.getPixels(pixels, 0, gifWidth, 0, 0, gifWidth, gifHeight)
                frames.add(pixels)

                onProgress(
                    GifRenderProgress(
                        fraction = ((frameIdx + 1).toFloat() / FRAME_COUNT.toFloat()) * 0.55f,
                        stageLabel = "Rendering frame ${frameIdx + 1} of $FRAME_COUNT...",
                        previewBitmap = previewSnapshot
                    )
                )
            }

            currentCoroutineContext().ensureActive()
            onProgress(
                GifRenderProgress(
                    fraction = 0.58f,
                    stageLabel = "Encoding animated GIF...",
                    previewBitmap = previewSnapshot
                )
            )

            val coroutineCtx = currentCoroutineContext()
            FileOutputStream(tempFile).use { fos ->
                AnimatedGifEncoder(
                    width = gifWidth,
                    height = gifHeight,
                    delayCentiseconds = FRAME_DELAY_CS
                ).encode(
                    frames = frames,
                    output = fos,
                    isCancelled = { !coroutineCtx.isActive },
                    onFrameEncoded = { encoded, total ->
                        val frac = 0.58f + (encoded.toFloat() / total.toFloat()) * 0.42f
                        onProgress(
                            GifRenderProgress(
                                fraction = frac.coerceIn(0f, 1f),
                                stageLabel = "Encoding frame $encoded of $total...",
                                previewBitmap = previewSnapshot
                            )
                        )
                    }
                )
            }

            currentCoroutineContext().ensureActive()

            if (outputFile.exists()) {
                outputFile.delete()
            }
            if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            }
            outputFile
        } catch (e: CancellationException) {
            tempFile.delete()
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        } finally {
            frameBitmap.recycle()
            sceneBitmap?.recycle()
        }
    }

    /**
     * Opens Android's native Share Sheet for [gifFile] via FileProvider (`image/gif`).
     * If no share handler is available on the device, falls back gracefully to saving
     * `rheme-verse.gif` into Downloads so the user still gets their animated GIF.
     */
    fun shareOrSaveFallback(
        context: Context,
        gifFile: File,
        pairing: DailyPairing
    ): ShareGifOutcome {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, gifFile)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/gif"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, "Rheme · ${pairing.verseReference}")
            putExtra(
                Intent.EXTRA_TEXT,
                "\u201C${pairing.verseText}\u201D \u2014 ${pairing.verseReference} (${pairing.translation}) · Rheme"
            )
            clipData = ClipData.newUri(context.contentResolver, "Rheme Moving Verse", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val canShare = shareIntent.resolveActivity(context.packageManager) != null
        if (canShare) {
            try {
                val chooser = Intent.createChooser(shareIntent, "Share Rheme Moving Verse").apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                context.startActivity(chooser)
                return ShareGifOutcome.SharedViaSheet
            } catch (_: ActivityNotFoundException) {
                // Fall through cleanly to local save fallback
            }
        }

        val savedName = saveGifFallbackToDevice(context, gifFile)
        return ShareGifOutcome.SavedFallback(savedName)
    }

    /**
     * Builds a clean, collision-free timestamped filename such as `rheme-verse-20261215-192005.gif`
     * so saving multiple verses to Gallery/Downloads never overwrites previously saved GIFs.
     */
    fun buildTimestampedExportFileName(
        timeMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val formatter = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply {
            this.timeZone = timeZone
        }
        return "rheme-verse-${formatter.format(Date(timeMillis))}.gif"
    }

    /**
     * Copies an already-rendered cached animated GIF [cachedGifFile] into public device storage
     * on [Dispatchers.IO] without requiring any storage permissions:
     * - API 29+ (Android 10+): Inserts into `MediaStore.Images.Media` (`Pictures/Rheme`) with
     *   `IS_PENDING` so it appears immediately in Gallery/Photos, falling back to
     *   `MediaStore.Downloads` (`Downloads/Rheme`) if needed.
     * - API < 29: Copies cleanly into app-scoped Downloads directory.
     *
     * Returns the saved display filename (e.g., `rheme-verse-20261215-192005.gif`).
     */
    suspend fun saveGifToDownloads(
        context: Context,
        cachedGifFile: File,
        displayName: String = buildTimestampedExportFileName()
    ): String = withContext(Dispatchers.IO) {
        saveGifToPublicStorageBlocking(context.applicationContext, cachedGifFile, displayName)
    }

    private fun saveGifFallbackToDevice(context: Context, gifFile: File): String {
        return saveGifToPublicStorageBlocking(
            context = context.applicationContext,
            gifFile = gifFile,
            displayName = buildTimestampedExportFileName()
        )
    }

    private fun saveGifToPublicStorageBlocking(
        context: Context,
        gifFile: File,
        displayName: String
    ): String {
        require(gifFile.exists() && gifFile.length() > 0L) {
            "Rendered GIF file is unavailable to save."
        }
        val safeName = if (displayName.endsWith(".gif", ignoreCase = true)) {
            displayName
        } else {
            "$displayName.gif"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver

            // Primary on API 29+: MediaStore.Images.Media in Pictures/Rheme so GIF appears immediately in Gallery/Photos
            val imageValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/gif")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Rheme")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val imageUri = runCatching {
                resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, imageValues)
            }.getOrNull()
            if (imageUri != null) {
                try {
                    resolver.openOutputStream(imageUri)?.use { out ->
                        gifFile.inputStream().use { input -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Unable to open MediaStore output stream.")
                    imageValues.clear()
                    imageValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(imageUri, imageValues, null, null)
                    return safeName
                } catch (e: Exception) {
                    runCatching { resolver.delete(imageUri, null, null) }
                    // Fall through to Downloads below
                }
            }

            // Secondary on API 29+: MediaStore.Downloads in Downloads/Rheme
            val downloadValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/gif")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Rheme")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val downloadUri = runCatching {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, downloadValues)
            }.getOrNull()
            if (downloadUri != null) {
                try {
                    resolver.openOutputStream(downloadUri)?.use { out ->
                        gifFile.inputStream().use { input -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Unable to open Downloads output stream.")
                    downloadValues.clear()
                    downloadValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(downloadUri, downloadValues, null, null)
                    return safeName
                } catch (e: Exception) {
                    runCatching { resolver.delete(downloadUri, null, null) }
                }
            }
        }

        // API < 29 (or fallback): app-scoped Downloads directory (zero storage permissions required)
        val fallbackDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        fallbackDir.mkdirs()
        val dest = File(fallbackDir, safeName)
        gifFile.copyTo(dest, overwrite = true)
        return dest.name
    }

    private fun DailyPairing.toSnapshot(settings: UserSettings): ActiveWallpaperSnapshot {
        return ActiveWallpaperSnapshot(
            pairingId = id,
            combinationKey = combinationKey,
            verseReference = verseReference,
            verseText = verseText,
            translation = translation,
            tailoredNote = tailoredNote,
            contextSummary = contextSummary,
            scene = scene,
            motion = motion,
            palette = palette,
            showReflection = settings.showReflectionOnWallpaper,
            scheduleLabel = settings.formattedScheduleBadge(),
            scheduledDate = scheduledDate,
            fontStyle = settings.fontStyleEnum,
            autoFontStyle = settings.autoFontStyle,
            fontScale = settings.fontScaleClamped,
            textColor = settings.textColorEnum,
            autoTextColor = settings.autoTextColor,
            contrastBacking = settings.contrastBackingEnum,
            verticalAlignment = settings.verticalAlignmentEnum
        )
    }

    private fun loadScaledSceneBitmap(
        context: Context,
        scene: WallpaperScene,
        targetWidth: Int,
        targetHeight: Int
    ): Bitmap? {
        val resId = scene.drawableRes ?: return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, resId, bounds)
            var sampleSize = 1
            while ((bounds.outWidth / sampleSize) > targetWidth * 2 || (bounds.outHeight / sampleSize) > targetHeight * 2) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(context.resources, resId, opts)
        }.getOrNull()
    }

    private class OffscreenWallpaperFrameRenderer(
        private val context: Context,
        private val sceneBitmap: Bitmap?
    ) {
        private val typefaceCache = mutableMapOf<VerseFontStyle, Typeface>()
        private val sansTypeface: Typeface by lazy {
            ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.SANS_SERIF
        }

        private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val backingPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val backingBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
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
        private val watermarkPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(sansTypeface, Typeface.BOLD)
            letterSpacing = 0.28f
            textAlign = Paint.Align.CENTER
        }

        private fun resolveTypeface(style: VerseFontStyle): Typeface {
            return typefaceCache.getOrPut(style) {
                val base = ResourcesCompat.getFont(context, style.fontRes)
                    ?: when (style) {
                        VerseFontStyle.SANS_SERIF, VerseFontStyle.MODERN_BOLD -> Typeface.SANS_SERIF
                        else -> Typeface.SERIF
                    }
                if (style.isBold) Typeface.create(base, Typeface.BOLD) else base
            }
        }

        fun renderFrame(canvas: Canvas, loopProgress: Float, data: ActiveWallpaperSnapshot) {
            val w = canvas.width.toFloat()
            val h = canvas.height.toFloat()
            if (w <= 0f || h <= 0f) return

            val theta = (loopProgress * 2.0 * PI).toFloat()
            val palette = data.palette
            val bmp = sceneBitmap

            if (bmp != null && !bmp.isRecycled) {
                drawSeamlessKenBurnsBitmap(canvas, bmp, w, h, theta)
                val scrimAlpha = if (palette.isBright) 0.72f else 0.56f
                drawPaletteScrim(canvas, w, h, palette, alphaFactor = scrimAlpha)
            } else {
                drawProceduralBackdrop(canvas, w, h, data.scene, palette, theta)
                val scrimAlpha = if (palette.isBright) 0.16f else 0.25f
                drawPaletteScrim(canvas, w, h, palette, alphaFactor = scrimAlpha)
            }

            drawSeamlessMotionLayer(canvas, w, h, data.motion, palette, loopProgress, theta)
            drawVerseTypography(canvas, w, h, data, palette)
            drawSubtleWatermark(canvas, w, h, data)
        }

        private fun drawSeamlessKenBurnsBitmap(
            canvas: Canvas,
            bmp: Bitmap,
            w: Float,
            h: Float,
            theta: Float
        ) {
            // Center-crop scale covers both 9:16 portrait and 1:1 square cleanly without distortion.
            // Subtle breathing zoom & capped drift keep the 4.25s loop calm and meditative.
            val scaleBase = max(w / bmp.width.toFloat(), h / bmp.height.toFloat())
            val zoom = 1.055f + 0.016f * sin(theta)
            val drawW = bmp.width * scaleBase * zoom
            val drawH = bmp.height * scaleBase * zoom
            val maxShiftX = min((drawW - w) * 0.18f, w * 0.024f)
            val maxShiftY = min((drawH - h) * 0.18f, h * 0.024f)
            val dx = (w - drawW) / 2f + sin(theta) * maxShiftX
            val dy = (h - drawH) / 2f + cos(theta) * maxShiftY
            canvas.drawBitmap(bmp, null, RectF(dx, dy, dx + drawW, dy + drawH), bitmapPaint)
        }

        private fun drawProceduralBackdrop(
            canvas: Canvas,
            w: Float,
            h: Float,
            scene: WallpaperScene,
            palette: WallpaperPalette,
            theta: Float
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
                            val wave = sin(theta + i * 0.55f + band * 1.4f) * h * 0.032f
                            path.lineTo(x, baseY + wave)
                        }
                        path.lineTo(w, baseY + h * 0.16f)
                        path.lineTo(0f, baseY + h * 0.16f)
                        path.close()
                        fxPaint.style = Paint.Style.FILL
                        fxPaint.color = Color.argb(48 - band * 9, Color.red(accent), Color.green(accent), Color.blue(accent))
                        canvas.drawPath(path, fxPaint)
                    }
                }

                WallpaperScene.QUIET_PINES -> {
                    val glowX = w * (0.5f + 0.03f * sin(theta))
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
                            val fogX = w * (0.5f + 0.09f * sin(theta + layer * 2.0f))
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
                        val cx = w * (0.5f + 0.09f * sin(theta + band * 1.9f))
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
                    fxPaint.strokeWidth = 1.6f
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
                    val sunX = w * (0.5f + 0.028f * sin(theta))
                    val sunY = h * (0.62f + 0.012f * cos(theta))
                    fxPaint.style = Paint.Style.FILL
                    fxPaint.shader = RadialGradient(
                        sunX, sunY, max(w, h) * 0.68f,
                        intArrayOf(
                            Color.argb(122, Color.red(accent), Color.green(accent), Color.blue(accent)),
                            Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent)),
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

        private fun drawSeamlessMotionLayer(
            canvas: Canvas,
            w: Float,
            h: Float,
            motion: MotionStyle,
            palette: WallpaperPalette,
            loopProgress: Float,
            theta: Float
        ) {
            val accent = palette.accentHex.toInt()
            val r = Color.red(accent)
            val g = Color.green(accent)
            val b = Color.blue(accent)
            val minDim = min(w, h)

            fxPaint.shader = null
            when (motion) {
                MotionStyle.GOLDEN_MOTES -> {
                    fxPaint.style = Paint.Style.FILL
                    particles.forEach { p ->
                        val phaseLoop = (loopProgress + p.phaseOffset) % 1f
                        val envelope = sin(phaseLoop * PI).toFloat().coerceIn(0f, 1f)
                        val y = ((p.yRatio - phaseLoop * 0.24f + 1f) % 1f) * h
                        val x = (p.xRatio + 0.015f * sin(theta + p.phase)) * w
                        val twinkle = (0.55f + 0.45f * sin(theta + p.phase)).coerceIn(0.25f, 1f)
                        fxPaint.color = Color.argb((150 * twinkle * envelope).toInt(), r, g, b)
                        canvas.drawCircle(x, y, (2.6f * p.radiusFactor) * (minDim / 400f), fxPaint)
                    }
                }

                MotionStyle.CELESTIAL_STARS -> {
                    fxPaint.style = Paint.Style.FILL
                    particles.forEach { p ->
                        val x = p.xRatio * w
                        val y = p.yRatio * h * 0.76f
                        val twinkle = (0.35f + 0.65f * (sin(theta + p.phase) * 0.5f + 0.5f))
                        fxPaint.color = Color.argb((210 * twinkle).toInt(), 255, 248, 234)
                        canvas.drawCircle(x, y, (2.0f * p.radiusFactor) * (minDim / 400f), fxPaint)
                    }
                }

                MotionStyle.MORNING_MIST -> {
                    fxPaint.style = Paint.Style.FILL
                    for (layer in 0..3) {
                        val cy = h * (0.28f + layer * 0.18f) + sin(theta + layer) * h * 0.014f
                        val cx = w * (0.5f + 0.09f * sin(theta + layer * 1.6f))
                        fxPaint.shader = RadialGradient(
                            cx, cy, minDim * 0.72f,
                            Color.argb(46, 248, 244, 236),
                            Color.TRANSPARENT,
                            Shader.TileMode.CLAMP
                        )
                        canvas.drawCircle(cx, cy, minDim * 0.72f, fxPaint)
                    }
                    fxPaint.shader = null
                }

                MotionStyle.STILL_WATERS -> {
                    fxPaint.style = Paint.Style.STROKE
                    fxPaint.strokeWidth = 2.2f * (minDim / 400f)
                    for (ring in 0..4) {
                        val cycle = ((loopProgress + ring * 0.2f) % 1f)
                        val radius = minDim * (0.08f + cycle * 0.34f)
                        val alpha = ((1f - cycle) * 98f).toInt().coerceIn(0, 255)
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
                        val phaseLoop = (loopProgress + p.phaseOffset) % 1f
                        val envelope = sin(phaseLoop * PI).toFloat().coerceIn(0f, 1f)
                        val y = ((p.yRatio - phaseLoop * 0.22f + 1f) % 1f) * h
                        val x = (p.xRatio + 0.018f * cos(theta + p.phase)) * w
                        val rad = (14f * p.radiusFactor) * (minDim / 400f)
                        fxPaint.shader = RadialGradient(
                            x, y, rad,
                            Color.argb((105 * envelope).toInt(), r, g, b),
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
                        val phaseLoop = (loopProgress + p.phaseOffset) % 1f
                        val envelope = sin(phaseLoop * PI).toFloat().coerceIn(0f, 1f)
                        val x = ((p.xRatio + phaseLoop * 0.30f) % 1f) * w
                        val y = ((p.yRatio + phaseLoop * 0.24f) % 1f) * h + sin(theta + p.phase) * 7f
                        val size = (4.5f * p.radiusFactor) * (minDim / 400f)
                        fxPaint.color = Color.argb((135 * envelope).toInt(), r, g, b)
                        canvas.save()
                        canvas.translate(x, y)
                        canvas.rotate(sin(theta + p.phase) * 35f + p.phase * 18f)
                        canvas.drawOval(-size, -size * 0.45f, size, size * 0.45f, fxPaint)
                        canvas.restore()
                    }
                }

                MotionStyle.RISING_EMBERS -> {
                    fxPaint.style = Paint.Style.FILL
                    particles.take(20).forEach { p ->
                        val phaseLoop = (loopProgress + p.phaseOffset) % 1f
                        val envelope = sin(phaseLoop * PI).toFloat().coerceIn(0f, 1f)
                        val y = ((p.yRatio - phaseLoop * 0.26f + 1f) % 1f) * h
                        val x = (p.xRatio + 0.016f * sin(theta + p.phase)) * w
                        val flicker = 0.60f + 0.40f * (sin(theta * 2f + p.phase) * 0.5f + 0.5f)
                        val coreAlpha = (205f * envelope * flicker).toInt().coerceIn(0, 220)
                        val glowAlpha = (95f * envelope * flicker).toInt().coerceIn(0, 120)
                        val rad = (4.8f * p.radiusFactor) * (minDim / 400f)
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
                        val phaseLoop = (loopProgress + p.phaseOffset) % 1f
                        val envelope = sin(phaseLoop * PI).toFloat().coerceIn(0f, 1f)
                        val travel = 0.18f + depth * 0.08f
                        val y = ((p.yRatio + phaseLoop * travel) % 1f) * h
                        val sway = sin(theta + p.phase) * (0.012f + depth * 0.006f)
                        val x = ((p.xRatio + sway + 1f) % 1f) * w
                        val flakeR = (1.35f + depth * 1.0f) * (minDim / 400f)
                        val alpha = ((74 + depth * 40) * envelope).toInt().coerceIn(0, 210)
                        fxPaint.color = Color.argb(alpha, 248, 250, 255)
                        canvas.drawCircle(x, y, flakeR, fxPaint)
                    }
                }

                MotionStyle.RAIN_STREAKS -> {
                    fxPaint.style = Paint.Style.STROKE
                    fxPaint.strokeCap = Paint.Cap.ROUND
                    fxPaint.strokeWidth = 1.15f * (minDim / 400f)
                    particles.take(32).forEachIndexed { idx, p ->
                        val phaseLoop = (loopProgress + p.phaseOffset) % 1f
                        val yNorm = ((p.yRatio + phaseLoop * 0.55f) % 1f)
                        val y = yNorm * h
                        val xNorm = (p.xRatio - phaseLoop * 0.12f + 1f) % 1f
                        val x = xNorm * w
                        val envelope = sin(phaseLoop * PI).toFloat().coerceIn(0f, 1f)
                        val bottomFade = (1f - ((yNorm - 0.56f) / 0.44f).coerceIn(0f, 1f))
                        val alpha = (78f * envelope * bottomFade).toInt().coerceIn(0, 95)
                        val len = (18f + (idx % 4) * 6f) * (minDim / 400f)
                        fxPaint.color = Color.argb(alpha, 230, 238, 250)
                        canvas.drawLine(x, y, x - len * 0.22f, y + len, fxPaint)
                    }
                    fxPaint.style = Paint.Style.FILL
                }

                MotionStyle.SUNBEAMS -> {
                    fxPaint.style = Paint.Style.FILL
                    for (shaft in 0..3) {
                        val breathe = 0.055f + 0.042f * (sin(theta + shaft * 1.35f) * 0.5f + 0.5f)
                        val drift = sin(theta + shaft * 1.1f) * w * 0.022f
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

        private data class MeasuredTextBlock(
            val verseLayout: StaticLayout,
            val noteLayout: StaticLayout?,
            val ruleGap: Float,
            val refGap: Float,
            val noteGap: Float,
            val totalHeight: Float
        )

        private fun drawVerseTypography(
            canvas: Canvas,
            w: Float,
            h: Float,
            data: ActiveWallpaperSnapshot,
            palette: WallpaperPalette
        ) {
            if (data.verseText.isBlank() || data.verseReference.isBlank()) return

            val isSquare = w >= h * 0.9f
            val minDim = min(w, h)
            val horizontalPad = w * if (isSquare) 0.10f else 0.11f
            val contentWidth = (w - horizontalPad * 2f).toInt().coerceAtLeast(120)
            val userScale = data.fontScale.coerceIn(0.75f, 1.40f)
            val resolved = data.resolvedTypography()

            val fontFactor = when (resolved.fontStyle) {
                VerseFontStyle.SCRIPT -> 1.06f
                VerseFontStyle.SANS_SERIF, VerseFontStyle.MODERN_BOLD -> 0.86f
                VerseFontStyle.CLASSIC_DISPLAY -> 0.84f
                VerseFontStyle.SERIF -> 1.0f
            }

            val baseMultiplier = if (isSquare) 0.056f else 0.062f
            val baseTextSize = (minDim * baseMultiplier).coerceIn(22f, 52f) * fontFactor * userScale
            val initialVerseSize = if (data.verseText.length > 160) baseTextSize * 0.84f else baseTextSize
            val initialRefSize = (minDim * 0.029f).coerceIn(13f, 25f) * (0.88f + (userScale - 1f) * 0.35f)
            val initialNoteSize = (minDim * 0.028f).coerceIn(12f, 23f) * (0.90f + (userScale - 1f) * 0.35f)

            versePaint.typeface = resolveTypeface(resolved.fontStyle)
            versePaint.color = resolved.textColor.colorHex.toInt()
            refPaint.color = resolved.referenceColorHex.toInt()
            notePaint.color = resolved.noteColorHex.toInt()

            val accent = palette.accentHex.toInt()
            val matchedShadow = resolved.shadowColorHex.toInt()
            when (data.contrastBacking) {
                ContrastBackingStyle.SHADOW -> {
                    versePaint.setShadowLayer(10f, 0f, 3f, matchedShadow)
                    refPaint.setShadowLayer(8f, 0f, 2f, matchedShadow)
                    notePaint.setShadowLayer(7f, 0f, 2f, matchedShadow)
                }
                ContrastBackingStyle.SOFT_SCRIM, ContrastBackingStyle.PILL_HALO -> {
                    val softShadow = applyAlpha(matchedShadow, 150)
                    versePaint.setShadowLayer(6f, 0f, 2f, softShadow)
                    refPaint.setShadowLayer(5f, 0f, 2f, softShadow)
                    notePaint.setShadowLayer(5f, 0f, 2f, softShadow)
                }
                ContrastBackingStyle.LIGHT_FROST, ContrastBackingStyle.NONE -> {
                    versePaint.clearShadowLayer()
                    refPaint.clearShadowLayer()
                    notePaint.clearShadowLayer()
                }
            }

            // Safe vertical zone: comfortable top padding + 17% clear margin above bottom watermark
            val safeTop = h * if (isSquare) 0.10f else 0.13f
            val safeBottom = h * 0.17f
            val padY = h * 0.026f
            val hasBackingCard = data.contrastBacking == ContrastBackingStyle.SOFT_SCRIM ||
                data.contrastBacking == ContrastBackingStyle.LIGHT_FROST
            val verticalCardPadding = if (hasBackingCard) padY * 1.85f else 0f
            val maxAllowedBlockHeight = (h - safeTop - safeBottom - verticalCardPadding)
                .coerceAtLeast(h * 0.35f)

            val quoted = "\u201C${data.verseText}\u201D"

            fun measureAtScale(fitScale: Float): MeasuredTextBlock {
                val lineSpacingMult = (1.12f + 0.10f * fitScale).coerceIn(1.10f, 1.22f)
                versePaint.textSize = (initialVerseSize * fitScale).coerceAtLeast(13f)
                refPaint.textSize = (initialRefSize * (0.65f + 0.35f * fitScale)).coerceAtLeast(10f)
                notePaint.textSize = (initialNoteSize * (0.60f + 0.40f * fitScale)).coerceAtLeast(10f)

                val vLayout = StaticLayout.Builder
                    .obtain(quoted, 0, quoted.length, versePaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(0f, lineSpacingMult)
                    .setIncludePad(false)
                    .build()

                val nLayout = if (data.showReflection && data.tailoredNote.isNotBlank()) {
                    StaticLayout.Builder
                        .obtain(data.tailoredNote, 0, data.tailoredNote.length, notePaint, contentWidth)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setLineSpacing(0f, lineSpacingMult)
                        .setIncludePad(false)
                        .build()
                } else {
                    null
                }

                val rGap = h * 0.022f * fitScale.coerceAtLeast(0.65f)
                val rfGap = h * 0.036f * fitScale.coerceAtLeast(0.65f)
                val ntGap = h * 0.020f * fitScale.coerceAtLeast(0.65f)
                val totalH = rGap + vLayout.height + rfGap + refPaint.textSize +
                    (nLayout?.height?.plus(ntGap) ?: 0f)
                return MeasuredTextBlock(
                    verseLayout = vLayout,
                    noteLayout = nLayout,
                    ruleGap = rGap,
                    refGap = rfGap,
                    noteGap = ntGap,
                    totalHeight = totalH
                )
            }

            // Dynamic long-verse auto-fit: keeps short/medium verses at 1.0f, steps down smoothly for long verses
            var measured = measureAtScale(1.0f)
            if (measured.totalHeight > maxAllowedBlockHeight) {
                val chosenScale = computeDynamicFitScale(maxAllowedBlockHeight) { candidateScale ->
                    measureAtScale(candidateScale).totalHeight
                }
                measured = measureAtScale(chosenScale)
            }

            val topBound = safeTop + if (hasBackingCard) padY else 0f
            val bottomBound = h - safeBottom - if (hasBackingCard) padY * 0.85f else 0f
            val maxTopY = (bottomBound - measured.totalHeight).coerceAtLeast(topBound)

            val blockTopY = when {
                isSquare -> ((topBound + maxTopY) * 0.5f).coerceIn(topBound, maxTopY)
                data.verticalAlignment == VerseVerticalAlignment.TOP -> topBound
                data.verticalAlignment == VerseVerticalAlignment.CENTER ->
                    ((h - measured.totalHeight) * 0.46f).coerceIn(topBound, maxTopY)
                else -> maxTopY
            }
            val verseTopY = blockTopY + measured.ruleGap

            val padX = w * 0.055f
            val cardRect = RectF(
                (horizontalPad - padX).coerceAtLeast(w * 0.04f),
                blockTopY - padY,
                (w - horizontalPad + padX).coerceAtMost(w * 0.96f),
                blockTopY + measured.totalHeight + padY * 0.85f
            )
            when (data.contrastBacking) {
                ContrastBackingStyle.SOFT_SCRIM -> {
                    backingPaint.shader = null
                    backingPaint.style = Paint.Style.FILL
                    backingPaint.color = Color.argb(148, 8, 12, 24)
                    canvas.drawRoundRect(cardRect, 28f, 28f, backingPaint)
                    backingBorderPaint.color = applyAlpha(accent, 95)
                    canvas.drawRoundRect(cardRect, 28f, 28f, backingBorderPaint)
                }
                ContrastBackingStyle.LIGHT_FROST -> {
                    backingPaint.shader = null
                    backingPaint.style = Paint.Style.FILL
                    backingPaint.color = Color.argb(215, 247, 242, 232)
                    canvas.drawRoundRect(cardRect, 28f, 28f, backingPaint)
                    backingBorderPaint.color = Color.argb(115, 160, 128, 72)
                    canvas.drawRoundRect(cardRect, 28f, 28f, backingBorderPaint)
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

            linePaint.color = resolved.ruleColorHex.toInt()
            linePaint.strokeWidth = 2f
            val ruleHalf = w * 0.08f
            canvas.drawLine(w * 0.5f - ruleHalf, blockTopY, w * 0.5f + ruleHalf, blockTopY, linePaint)

            canvas.save()
            canvas.translate(horizontalPad, verseTopY)
            measured.verseLayout.draw(canvas)
            canvas.restore()

            val refY = verseTopY + measured.verseLayout.height + measured.refGap
            canvas.drawText(
                "${data.verseReference.uppercase()}  ·  ${data.translation}",
                w * 0.5f,
                refY,
                refPaint
            )

            val noteLayout = measured.noteLayout
            if (noteLayout != null) {
                canvas.save()
                canvas.translate(horizontalPad, refY + measured.noteGap * 0.85f)
                noteLayout.draw(canvas)
                canvas.restore()
            }
        }

        private fun drawSubtleWatermark(
            canvas: Canvas,
            w: Float,
            h: Float,
            data: ActiveWallpaperSnapshot
        ) {
            val isBrightScene = data.palette.isBright
            watermarkPaint.textSize = (min(w, h) * 0.024f).coerceIn(11f, 16f)
            watermarkPaint.color = if (isBrightScene) {
                Color.argb(155, 24, 32, 48)
            } else {
                Color.argb(165, 248, 244, 236)
            }
            val shadow = if (isBrightScene) Color.argb(90, 255, 255, 255) else Color.argb(140, 0, 0, 0)
            watermarkPaint.setShadowLayer(6f, 0f, 2f, shadow)
            canvas.drawText("RHEME", w * 0.5f, h - h * 0.048f, watermarkPaint)
        }

        private fun applyAlpha(color: Int, alpha: Int): Int {
            return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        }
    }

    private data class ParticleSeed(
        val xRatio: Float,
        val yRatio: Float,
        val phaseOffset: Float,
        val radiusFactor: Float,
        val phase: Float
    )
}
