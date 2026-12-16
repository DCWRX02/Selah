package com.example

import com.example.share.AnimatedGifEncoder
import com.example.share.ArchiveGifShareHelper
import com.example.share.GifAspectRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO

class AnimatedGifEncoderTest {

    @Test
    fun animatedGifEncoder_producesSpecValidLoopingMultiFrameGifDecodableByImageIO() {
        val width = 96
        val height = 160
        val frameCount = ArchiveGifShareHelper.FRAME_COUNT
        val delayCs = ArchiveGifShareHelper.FRAME_DELAY_CS

        assertTrue("Frame count should be 24..26 for smooth calm loop", frameCount in 24..26)
        assertTrue("Frame delay should be 16..18 cs above app delay clamps", delayCs in 16..18)
        val totalDurationCs = frameCount * delayCs
        assertTrue(
            "Total loop duration ($totalDurationCs cs) should be 4.0..4.5 seconds",
            totalDurationCs in 400..450
        )

        val frames = List(frameCount) { f ->
            IntArray(width * height) { idx ->
                val x = idx % width
                val y = idx / width
                val r = ((x * 255) / width + f * 7) and 0xFF
                val g = ((y * 255) / height + f * 5) and 0xFF
                val b = (((x + y) * 127) / (width + height) + f * 11) and 0xFF
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val out = ByteArrayOutputStream()
        val reported = AtomicInteger(0)
        AnimatedGifEncoder(
            width = width,
            height = height,
            delayCentiseconds = delayCs
        ).encode(
            frames = frames,
            output = out,
            onFrameEncoded = { encoded, total ->
                assertEquals(frameCount, total)
                reported.set(encoded)
            }
        )

        val bytes = out.toByteArray()
        assertEquals(frameCount, reported.get())
        assertTrue("Encoded GIF should be non-empty", bytes.size > 1024)

        val header = String(bytes, 0, 6, Charsets.US_ASCII)
        assertEquals("GIF89a", header)
        assertEquals(0x3B.toByte(), bytes.last())

        val ascii = String(bytes, Charsets.ISO_8859_1)
        assertTrue("NETSCAPE2.0 loop extension missing", ascii.contains("NETSCAPE2.0"))

        val readers = ImageIO.getImageReadersByFormatName("gif")
        assertTrue("JDK GIF ImageReader should be available", readers.hasNext())
        val reader = readers.next()
        try {
            ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { iis ->
                reader.input = iis
                val decodedCount = reader.getNumImages(true)
                assertEquals("All $frameCount frames must decode cleanly", frameCount, decodedCount)

                for (f in 0 until frameCount) {
                    val img = reader.read(f)
                    assertEquals(width, img.width)
                    assertEquals(height, img.height)

                    val meta = reader.getImageMetadata(f)
                    val root = meta.getAsTree("javax_imageio_gif_image_1.0")
                    var frameDelayAttr: String? = null
                    val children = root.childNodes
                    for (c in 0 until children.length) {
                        val node = children.item(c)
                        if (node.nodeName == "GraphicControlExtension") {
                            frameDelayAttr = node.attributes.getNamedItem("delayTime")?.nodeValue
                        }
                    }
                    assertEquals(
                        "Frame $f GCE delayTime must equal $delayCs centiseconds",
                        delayCs.toString(),
                        frameDelayAttr
                    )
                }
            }
        } finally {
            reader.dispose()
        }
    }

    @Test
    fun animatedGifEncoder_squareAspectRatioEncodesAndDecodesCleanly() {
        assertEquals(540, GifAspectRatio.STORY_9_16.width)
        assertEquals(960, GifAspectRatio.STORY_9_16.height)
        assertEquals(640, GifAspectRatio.SQUARE_1_1.width)
        assertEquals(640, GifAspectRatio.SQUARE_1_1.height)

        val size = 128
        val frameCount = 10
        val frames = List(frameCount) { f ->
            IntArray(size * size) { idx ->
                val x = idx % size
                val y = idx / size
                val r = ((x * 2 + f * 13) and 0xFF)
                val g = ((y * 2 + f * 9) and 0xFF)
                val b = 0x88
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val out = ByteArrayOutputStream()
        AnimatedGifEncoder(
            width = size,
            height = size,
            delayCentiseconds = ArchiveGifShareHelper.FRAME_DELAY_CS
        ).encode(frames, out)
        val bytes = out.toByteArray()

        val reader = ImageIO.getImageReadersByFormatName("gif").next()
        try {
            ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { iis ->
                reader.input = iis
                assertEquals(frameCount, reader.getNumImages(true))
                val first = reader.read(0)
                assertEquals(size, first.width)
                assertEquals(size, first.height)
            }
        } finally {
            reader.dispose()
        }
    }

    @Test
    fun clearSharedGifsCache_removesAllPreviousGifAndTempFiles() {
        val tempDir = Files.createTempDirectory("rheme_gif_cache_test").toFile()
        try {
            val oldGif = File(tempDir, "rheme-verse.gif").apply { writeText("old-gif") }
            val oldTmp1 = File(tempDir, "rheme-verse-tmp-111.gif").apply { writeText("tmp1") }
            val oldTmp2 = File(tempDir, "rheme-verse-tmp-222.gif").apply { writeText("tmp2") }

            assertTrue(oldGif.exists() && oldTmp1.exists() && oldTmp2.exists())

            ArchiveGifShareHelper.clearSharedGifsCache(tempDir)

            assertFalse(oldGif.exists())
            assertFalse(oldTmp1.exists())
            assertFalse(oldTmp2.exists())
            assertEquals(0, tempDir.listFiles()?.size ?: 0)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun dynamicFitScale_preservesShortVersesAndShrinksLongVersesIntoSafeZone() {
        val safeHeight = 420f

        // Short/medium verse (240px at 1.0f) stays at exact 1.0f
        val shortScale = ArchiveGifShareHelper.computeDynamicFitScale(safeHeight) { scale ->
            240f * scale * scale
        }
        assertEquals(1.0f, shortScale, 0.0001f)

        // Long verse (780px at 1.0f) dynamically scales down until it fits <= 420px
        val longScale = ArchiveGifShareHelper.computeDynamicFitScale(safeHeight) { scale ->
            780f * scale * scale
        }
        assertTrue("Long verse must shrink below 1.0f", longScale < 1.0f)
        assertTrue("Long verse must remain above MIN_FIT_SCALE", longScale >= ArchiveGifShareHelper.MIN_FIT_SCALE)
        assertTrue(
            "Scaled height must fit cleanly inside safe zone",
            780f * longScale * longScale <= safeHeight
        )
    }

    @Test
    fun previewProgressAndAspectRatios_matchStoryAndSquareDimensions() {
        val storyRatio = GifAspectRatio.STORY_9_16.width.toFloat() / GifAspectRatio.STORY_9_16.height.toFloat()
        val squareRatio = GifAspectRatio.SQUARE_1_1.width.toFloat() / GifAspectRatio.SQUARE_1_1.height.toFloat()

        assertEquals(9f / 16f, storyRatio, 0.0001f)
        assertEquals(1f, squareRatio, 0.0001f)

        val initialProgress = com.example.share.GifRenderProgress(
            fraction = 0.02f,
            stageLabel = "Preparing 9:16 Story..."
        )
        assertEquals(null, initialProgress.previewBitmap)
    }

    @Test
    fun animatedGifEncoder_stopsPromptlyWhenCancelled() {
        val width = 32
        val height = 32
        val frames = List(12) { f ->
            IntArray(width * height) { (0xFF shl 24) or ((f * 20) shl 16) or 0x4080 }
        }
        val out = ByteArrayOutputStream()
        var encodedFrames = 0

        AnimatedGifEncoder(width = width, height = height).encode(
            frames = frames,
            output = out,
            isCancelled = { encodedFrames >= 3 },
            onFrameEncoded = { count, _ -> encodedFrames = count }
        )

        assertEquals(3, encodedFrames)
    }

    @Test
    fun buildTimestampedExportFileName_formatsCleanUniqueGifNames() {
        val utc = TimeZone.getTimeZone("UTC")
        val cal1 = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 15, 19, 20, 5)
            set(Calendar.MILLISECOND, 0)
        }
        val cal2 = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 15, 19, 20, 6)
            set(Calendar.MILLISECOND, 0)
        }

        val name1 = ArchiveGifShareHelper.buildTimestampedExportFileName(
            timeMillis = cal1.timeInMillis,
            timeZone = utc
        )
        val name2 = ArchiveGifShareHelper.buildTimestampedExportFileName(
            timeMillis = cal2.timeInMillis,
            timeZone = utc
        )

        assertEquals("rheme-verse-20261215-192005.gif", name1)
        assertEquals("rheme-verse-20261215-192006.gif", name2)
        assertNotEquals(name1, name2)
        assertTrue(Regex("^rheme-verse-\\d{8}-\\d{6}\\.gif$").matches(name1))
    }
}
