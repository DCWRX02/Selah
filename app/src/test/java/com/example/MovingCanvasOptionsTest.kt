package com.example

import com.example.data.model.ContrastBackingStyle
import com.example.data.model.MotionStyle
import com.example.data.model.SelahHelpers
import com.example.data.model.VerseFontStyle
import com.example.data.model.VerseTextColor
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import com.example.data.model.WallpaperStyleMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovingCanvasOptionsTest {

    @Test
    fun wallpaperScenes_preserveOriginalSixAndAppendFourNewUniqueEntries() {
        val entries = WallpaperScene.entries
        assertEquals(10, entries.size)

        // Original 6 preserved in exact original order
        assertEquals(
            listOf(
                WallpaperScene.GOLDEN_VALLEY,
                WallpaperScene.STARLIT_SEA,
                WallpaperScene.CEDAR_DAWN,
                WallpaperScene.OLIVE_HILLS,
                WallpaperScene.CELESTIAL_AURORA,
                WallpaperScene.SACRED_HORIZON
            ),
            entries.take(6)
        )

        // Newly appended 4 (2 bundled JPEGs + 2 procedural Canvas)
        assertEquals(
            listOf(
                WallpaperScene.ALPINE_DUSK,
                WallpaperScene.DESERT_CANYON,
                WallpaperScene.QUIET_PINES,
                WallpaperScene.MOONLIT_RIDGE
            ),
            entries.drop(6)
        )

        assertNotNull(WallpaperScene.ALPINE_DUSK.drawableRes)
        assertNotNull(WallpaperScene.DESERT_CANYON.drawableRes)
        assertNull(WallpaperScene.QUIET_PINES.drawableRes)
        assertNull(WallpaperScene.MOONLIT_RIDGE.drawableRes)

        assertEquals(entries.size, entries.map { it.name }.toSet().size)
        assertEquals(entries.size, entries.map { it.displayName }.toSet().size)
    }

    @Test
    fun motionStyles_preserveOriginalSixAndAppendFourNewUniqueEntries() {
        val entries = MotionStyle.entries
        assertEquals(10, entries.size)

        assertEquals(
            listOf(
                MotionStyle.GOLDEN_MOTES,
                MotionStyle.CELESTIAL_STARS,
                MotionStyle.MORNING_MIST,
                MotionStyle.STILL_WATERS,
                MotionStyle.LANTERN_GLOW,
                MotionStyle.WIND_PETALS
            ),
            entries.take(6)
        )

        assertEquals(
            listOf(
                MotionStyle.RISING_EMBERS,
                MotionStyle.GENTLE_SNOWFALL,
                MotionStyle.RAIN_STREAKS,
                MotionStyle.SUNBEAMS
            ),
            entries.drop(6)
        )

        assertEquals(entries.size, entries.map { it.name }.toSet().size)
        assertEquals(entries.size, entries.map { it.displayName }.toSet().size)
    }

    @Test
    fun wallpaperPalettes_preserveOriginalSevenAndAppendFourNewUniqueEntries() {
        val entries = WallpaperPalette.entries
        assertEquals(11, entries.size)

        assertEquals(
            listOf(
                WallpaperPalette.DAWN_GOLD,
                WallpaperPalette.MIDNIGHT_SAPPHIRE,
                WallpaperPalette.CEDAR_SAGE,
                WallpaperPalette.DESERT_TERRACOTTA,
                WallpaperPalette.ETHEREAL_LAVENDER,
                WallpaperPalette.OBSIDIAN_BRONZE,
                WallpaperPalette.MORNING_SKY
            ),
            entries.take(7)
        )

        assertEquals(
            listOf(
                WallpaperPalette.ROSE_DUSK,
                WallpaperPalette.AMBER_HEARTH,
                WallpaperPalette.SLATE_VIOLET,
                WallpaperPalette.PEWTER_MIST
            ),
            entries.drop(7)
        )

        // Unique IDs, display names, and distinct swatch accent dots
        assertEquals(entries.size, entries.map { it.name }.toSet().size)
        assertEquals(entries.size, entries.map { it.displayName }.toSet().size)
        assertEquals(entries.size, entries.map { it.accentHex }.toSet().size)
    }

    @Test
    fun allExpandedCombinations_resolveTypographyAndBuildUniqueCombinationKeys() {
        val keys = HashSet<String>()
        for (scene in WallpaperScene.entries) {
            for (motion in MotionStyle.entries) {
                for (palette in WallpaperPalette.entries) {
                    val key = SelahHelpers.buildCombinationKey("Psalm 23:1", scene, motion, palette)
                    assertTrue("Duplicate combination key: $key", keys.add(key))

                    val style = WallpaperStyleMatcher.resolve(
                        scene = scene,
                        motion = motion,
                        palette = palette,
                        autoFontStyle = true,
                        manualFontStyle = VerseFontStyle.SERIF,
                        autoTextColor = true,
                        manualTextColor = VerseTextColor.WARM_IVORY,
                        contrastBacking = ContrastBackingStyle.SHADOW
                    )
                    assertNotNull(style.fontStyle)
                    assertNotNull(style.textColor)
                }
            }
        }
        assertEquals(10 * 10 * 11, keys.size)
    }
}
