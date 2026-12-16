package com.example.share

import java.io.BufferedOutputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin, zero-dependency GIF89a animated GIF encoder designed for off-screen
 * Rheme moving-wallpaper export on background threads.
 *
 * Features:
 * - Adaptive 256-color Global Color Table built via Median Cut across sampled frames
 *   (prevents inter-frame palette flicker and keeps file sizes compact for messaging apps)
 * - O(1) 15-bit RGB lookup table for fast frame quantization
 * - Standard CompuServe GIF89a LZW compressor with exact 9..12-bit code width transitions
 *   and NETSCAPE2.0 infinite-loop extension
 * - Cooperative cancellation hook checked on every frame
 */
class AnimatedGifEncoder(
    private val width: Int,
    private val height: Int,
    private val delayCentiseconds: Int = 17 // 170 ms/frame (~5.9 fps; 25 frames = 4.25s calm seamless loop)
) {

    init {
        require(width in 1..65535) { "GIF width must be in 1..65535" }
        require(height in 1..65535) { "GIF height must be in 1..65535" }
    }

    /**
     * Encodes [frames] (each an ARGB_8888 `IntArray` of length `width * height`) into [output]
     * as an infinitely looping GIF89a animation.
     */
    fun encode(
        frames: List<IntArray>,
        output: OutputStream,
        isCancelled: () -> Boolean = { false },
        onFrameEncoded: (encodedCount: Int, totalCount: Int) -> Unit = { _, _ -> }
    ) {
        require(frames.isNotEmpty()) { "At least one frame is required to encode a GIF." }
        val expectedPixels = width * height
        frames.forEachIndexed { idx, frame ->
            require(frame.size == expectedPixels) {
                "Frame $idx has ${frame.size} pixels; expected $expectedPixels ($width x $height)."
            }
        }

        val palette = buildGlobalPalette(frames, isCancelled)
        if (isCancelled()) return

        val lut = ShortArray(32768) { -1 }
        val indexedBuffer = ByteArray(expectedPixels)
        val out = BufferedOutputStream(output, 32 * 1024)

        // 1. GIF89a Header
        out.write(GIF89A_HEADER)

        // 2. Logical Screen Descriptor (256-color Global Color Table)
        writeShortLE(out, width)
        writeShortLE(out, height)
        out.write(0xF7) // Global Color Table = 1, Color Res = 7 (8-bit), Sort = 0, Size = 7 (256 colors)
        out.write(0x00) // Background color index
        out.write(0x00) // Pixel aspect ratio

        // 3. Global Color Table (256 * 3 = 768 bytes)
        out.write(palette.rgbBytes)

        // 4. NETSCAPE2.0 Application Extension (infinite loop)
        out.write(NETSCAPE_LOOP_EXTENSION)

        // 5. Frames (Graphic Control Extension + Image Descriptor + LZW Data)
        val lzw = GifLzwEncoder(out)
        val delay = delayCentiseconds.coerceIn(2, 65535)

        for (i in frames.indices) {
            if (isCancelled()) return

            quantizeFrame(frames[i], indexedBuffer, palette, lut)

            // Graphic Control Extension
            out.write(0x21)
            out.write(0xF9)
            out.write(0x04)
            out.write(0x04) // Disposal method 1 (do not dispose); no transparency
            writeShortLE(out, delay)
            out.write(0x00) // Transparent color index (unused)
            out.write(0x00) // Block terminator

            // Image Descriptor
            out.write(0x2C)
            writeShortLE(out, 0) // Left
            writeShortLE(out, 0) // Top
            writeShortLE(out, width)
            writeShortLE(out, height)
            out.write(0x00) // Use Global Color Table, non-interlaced

            // LZW Compressed Image Data
            lzw.encode(indexedBuffer)
            onFrameEncoded(i + 1, frames.size)
        }

        if (isCancelled()) return

        // 6. GIF Trailer
        out.write(0x3B)
        out.flush()
    }

    private fun quantizeFrame(
        argb: IntArray,
        dest: ByteArray,
        palette: Palette256,
        lut: ShortArray
    ) {
        val rPal = palette.r
        val gPal = palette.g
        val bPal = palette.b
        val colorCount = palette.count

        for (i in argb.indices) {
            val px = argb[i]
            val r5 = (px ushr 19) and 0x1F
            val g5 = (px ushr 11) and 0x1F
            val b5 = (px ushr 3) and 0x1F
            val key = (r5 shl 10) or (g5 shl 5) or b5

            var cached = lut[key].toInt()
            if (cached < 0) {
                val r8 = (r5 shl 3) or (r5 ushr 2)
                val g8 = (g5 shl 3) or (g5 ushr 2)
                val b8 = (b5 shl 3) or (b5 ushr 2)
                var bestIdx = 0
                var bestDist = Int.MAX_VALUE
                for (c in 0 until colorCount) {
                    val dr = r8 - rPal[c]
                    val dg = g8 - gPal[c]
                    val db = b8 - bPal[c]
                    // Perceptual RGB weighting (green > red > blue) for crisp typography & skies
                    val dist = dr * dr * 3 + dg * dg * 6 + db * db * 2
                    if (dist < bestDist) {
                        bestDist = dist
                        bestIdx = c
                        if (dist == 0) break
                    }
                }
                cached = bestIdx
                lut[key] = bestIdx.toShort()
            }
            dest[i] = cached.toByte()
        }
    }

    private fun buildGlobalPalette(
        frames: List<IntArray>,
        isCancelled: () -> Boolean
    ): Palette256 {
        val histogram = IntArray(32768)
        val sampleFrameIndices = linkedSetOf(
            0,
            frames.size / 3,
            (frames.size * 2) / 3,
            frames.lastIndex
        )
        for (frameIdx in sampleFrameIndices) {
            if (isCancelled()) return Palette256.empty()
            val pixels = frames[frameIdx]
            var i = 0
            while (i < pixels.size) {
                val px = pixels[i]
                val key = (((px ushr 19) and 0x1F) shl 10) or
                    (((px ushr 11) and 0x1F) shl 5) or
                    ((px ushr 3) and 0x1F)
                histogram[key]++
                i += 2 // 50% spatial stride across 4 temporal frames gives fast, accurate coverage
            }
        }

        val entries = ArrayList<HistColor>(2048)
        for (key in histogram.indices) {
            val count = histogram[key]
            if (count > 0) {
                entries.add(
                    HistColor(
                        r = (key ushr 10) and 0x1F,
                        g = (key ushr 5) and 0x1F,
                        b = key and 0x1F,
                        count = count
                    )
                )
            }
        }
        if (entries.isEmpty()) {
            return Palette256.empty()
        }

        val boxes = ArrayList<ColorBox>(256)
        boxes.add(ColorBox(entries, 0, entries.size))

        while (boxes.size < 256) {
            var bestBoxIdx = -1
            var bestScore = -1L
            for (idx in boxes.indices) {
                val box = boxes[idx]
                if (box.length <= 1) continue
                val score = box.splitScore
                if (score > bestScore) {
                    bestScore = score
                    bestBoxIdx = idx
                }
            }
            if (bestBoxIdx < 0 || bestScore <= 0L) break

            val target = boxes.removeAt(bestBoxIdx)
            val split = target.split(entries)
            if (split != null) {
                boxes.add(split.first)
                boxes.add(split.second)
            } else {
                boxes.add(target)
                break
            }
        }

        val rgbBytes = ByteArray(256 * 3)
        val rArr = IntArray(256)
        val gArr = IntArray(256)
        val bArr = IntArray(256)
        val count = min(boxes.size, 256)

        for (i in 0 until count) {
            val (r8, g8, b8) = boxes[i].averageRgb8(entries)
            rArr[i] = r8
            gArr[i] = g8
            bArr[i] = b8
            rgbBytes[i * 3] = r8.toByte()
            rgbBytes[i * 3 + 1] = g8.toByte()
            rgbBytes[i * 3 + 2] = b8.toByte()
        }

        return Palette256(rgbBytes = rgbBytes, r = rArr, g = gArr, b = bArr, count = count)
    }

    private fun writeShortLE(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    private data class HistColor(
        val r: Int,
        val g: Int,
        val b: Int,
        val count: Int
    )

    private class ColorBox(
        entries: List<HistColor>,
        val start: Int,
        val end: Int
    ) {
        val length: Int = end - start
        private var minR = 31
        private var maxR = 0
        private var minG = 31
        private var maxG = 0
        private var minB = 31
        private var maxB = 0
        private var totalPopulation = 0L

        val splitScore: Long

        init {
            for (i in start until end) {
                val c = entries[i]
                if (c.r < minR) minR = c.r
                if (c.r > maxR) maxR = c.r
                if (c.g < minG) minG = c.g
                if (c.g > maxG) maxG = c.g
                if (c.b < minB) minB = c.b
                if (c.b > maxB) maxB = c.b
                totalPopulation += c.count
            }
            val spanR = (maxR - minR) * 3
            val spanG = (maxG - minG) * 6
            val spanB = (maxB - minB) * 2
            val maxSpan = max(spanR, max(spanG, spanB)).toLong()
            splitScore = if (length <= 1 || maxSpan == 0L) {
                0L
            } else {
                // Favor wide color ranges while still respecting populous regions
                maxSpan * maxSpan * max(1L, totalPopulation / 64L)
            }
        }

        fun split(entries: MutableList<HistColor>): Pair<ColorBox, ColorBox>? {
            if (length <= 1) return null
            val spanR = (maxR - minR) * 3
            val spanG = (maxG - minG) * 6
            val spanB = (maxB - minB) * 2

            val sub = entries.subList(start, end)
            when {
                spanG >= spanR && spanG >= spanB -> sub.sortBy { it.g }
                spanR >= spanB -> sub.sortBy { it.r }
                else -> sub.sortBy { it.b }
            }

            val halfPop = totalPopulation / 2L
            var acc = 0L
            var splitIdx = start + 1
            for (i in start until end - 1) {
                acc += entries[i].count
                splitIdx = i + 1
                if (acc >= halfPop) break
            }
            if (splitIdx <= start || splitIdx >= end) {
                splitIdx = start + length / 2
            }
            return ColorBox(entries, start, splitIdx) to ColorBox(entries, splitIdx, end)
        }

        fun averageRgb8(entries: List<HistColor>): Triple<Int, Int, Int> {
            var sumR = 0L
            var sumG = 0L
            var sumB = 0L
            var pop = 0L
            for (i in start until end) {
                val c = entries[i]
                val w = c.count.toLong()
                sumR += c.r * w
                sumG += c.g * w
                sumB += c.b * w
                pop += w
            }
            if (pop <= 0L) return Triple(0, 0, 0)
            val r5 = (sumR / pop).toInt().coerceIn(0, 31)
            val g5 = (sumG / pop).toInt().coerceIn(0, 31)
            val b5 = (sumB / pop).toInt().coerceIn(0, 31)
            val r8 = (r5 shl 3) or (r5 ushr 2)
            val g8 = (g5 shl 3) or (g5 ushr 2)
            val b8 = (b5 shl 3) or (b5 ushr 2)
            return Triple(r8, g8, b8)
        }
    }

    private class Palette256(
        val rgbBytes: ByteArray,
        val r: IntArray,
        val g: IntArray,
        val b: IntArray,
        val count: Int
    ) {
        companion object {
            fun empty(): Palette256 = Palette256(
                rgbBytes = ByteArray(256 * 3),
                r = IntArray(256),
                g = IntArray(256),
                b = IntArray(256),
                count = 1
            )
        }
    }

    /**
     * Reusable GIF89a LZW encoder for 8-bit indexed pixel frames (min code size = 8).
     * Zero per-pixel heap allocations using a fixed open-addressed hash table (size 5003).
     */
    private class GifLzwEncoder(private val out: OutputStream) {
        private val hashKeys = IntArray(HASH_SIZE)
        private val hashCodes = IntArray(HASH_SIZE)
        private val subBlock = ByteArray(255)
        private var subBlockLen = 0
        private var bitAccum = 0
        private var bitCount = 0

        fun encode(indexedPixels: ByteArray) {
            out.write(MIN_CODE_SIZE)

            subBlockLen = 0
            bitAccum = 0
            bitCount = 0
            clearHashTable()

            var codeSize = MIN_CODE_SIZE + 1 // 9
            var maxCode = (1 shl codeSize) - 1 // 511
            var nextCode = FIRST_FREE_CODE // 258

            emitCode(CLEAR_CODE, codeSize)

            if (indexedPixels.isEmpty()) {
                emitCode(EOI_CODE, codeSize)
                flushBitsAndSubBlock()
                out.write(0x00)
                return
            }

            var prefix = indexedPixels[0].toInt() and 0xFF

            for (i in 1 until indexedPixels.size) {
                val pixel = indexedPixels[i].toInt() and 0xFF
                val key = (prefix shl 8) or pixel
                var slot = ((pixel shl 4) xor prefix) % HASH_SIZE
                if (slot < 0) slot += HASH_SIZE
                val step = if (slot == 0) 1 else HASH_SIZE - slot

                var foundCode = -1
                while (true) {
                    val existingKey = hashKeys[slot]
                    if (existingKey == key) {
                        foundCode = hashCodes[slot]
                        break
                    } else if (existingKey == -1) {
                        break
                    }
                    slot -= step
                    if (slot < 0) slot += HASH_SIZE
                }

                if (foundCode >= 0) {
                    prefix = foundCode
                } else {
                    emitCode(prefix, codeSize)

                    if (nextCode < MAX_TABLE_SIZE) {
                        hashKeys[slot] = key
                        hashCodes[slot] = nextCode
                        if (nextCode > maxCode && codeSize < MAX_CODE_SIZE) {
                            codeSize++
                            maxCode = (1 shl codeSize) - 1
                        }
                        nextCode++
                    } else {
                        emitCode(CLEAR_CODE, codeSize)
                        clearHashTable()
                        codeSize = MIN_CODE_SIZE + 1
                        maxCode = (1 shl codeSize) - 1
                        nextCode = FIRST_FREE_CODE
                    }
                    prefix = pixel
                }
            }

            emitCode(prefix, codeSize)
            emitCode(EOI_CODE, codeSize)
            flushBitsAndSubBlock()
            out.write(0x00) // Block terminator
        }

        private fun clearHashTable() {
            hashKeys.fill(-1)
        }

        private fun emitCode(code: Int, bits: Int) {
            bitAccum = bitAccum or (code shl bitCount)
            bitCount += bits
            while (bitCount >= 8) {
                subBlock[subBlockLen++] = (bitAccum and 0xFF).toByte()
                bitAccum = bitAccum ushr 8
                bitCount -= 8
                if (subBlockLen == 255) {
                    out.write(255)
                    out.write(subBlock, 0, 255)
                    subBlockLen = 0
                }
            }
        }

        private fun flushBitsAndSubBlock() {
            if (bitCount > 0) {
                subBlock[subBlockLen++] = (bitAccum and 0xFF).toByte()
                bitAccum = 0
                bitCount = 0
            }
            if (subBlockLen > 0) {
                out.write(subBlockLen)
                out.write(subBlock, 0, subBlockLen)
                subBlockLen = 0
            }
        }

        companion object {
            private const val MIN_CODE_SIZE = 8
            private const val MAX_CODE_SIZE = 12
            private const val MAX_TABLE_SIZE = 4096
            private const val CLEAR_CODE = 256
            private const val EOI_CODE = 257
            private const val FIRST_FREE_CODE = 258
            private const val HASH_SIZE = 5003
        }
    }

    companion object {
        private val GIF89A_HEADER = byteArrayOf(
            'G'.code.toByte(),
            'I'.code.toByte(),
            'F'.code.toByte(),
            '8'.code.toByte(),
            '9'.code.toByte(),
            'a'.code.toByte()
        )

        private val NETSCAPE_LOOP_EXTENSION = byteArrayOf(
            0x21, 0xFF.toByte(), 0x0B,
            'N'.code.toByte(), 'E'.code.toByte(), 'T'.code.toByte(), 'S'.code.toByte(),
            'C'.code.toByte(), 'A'.code.toByte(), 'P'.code.toByte(), 'E'.code.toByte(),
            '2'.code.toByte(), '.'.code.toByte(), '0'.code.toByte(),
            0x03, 0x01, 0x00, 0x00, 0x00
        )
    }
}
