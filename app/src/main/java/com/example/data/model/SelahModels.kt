package com.example.data.model

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.FontRes
import androidx.annotation.Keep
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.example.R
import com.example.data.local.QuietHoursPolicy
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class WallpaperScene(
    val displayName: String,
    val subtitle: String,
    @DrawableRes val drawableRes: Int?
) {
    GOLDEN_VALLEY(
        displayName = "Golden Valley",
        subtitle = "Sunlit alpine ridges & warm mist",
        drawableRes = R.drawable.img_scene_golden_valley_1797045402094
    ),
    STARLIT_SEA(
        displayName = "Starlit Sea",
        subtitle = "Milky Way sky over quiet tides",
        drawableRes = R.drawable.img_scene_starlit_sea_1797045400936
    ),
    CEDAR_DAWN(
        displayName = "Cedar Dawn",
        subtitle = "Morning shafts through ancient pines",
        drawableRes = R.drawable.img_scene_cedar_dawn_1797045402690
    ),
    OLIVE_HILLS(
        displayName = "Olive Hills",
        subtitle = "Dusk twilight over still waters",
        drawableRes = R.drawable.img_scene_olive_hills_1797045401940
    ),
    CELESTIAL_AURORA(
        displayName = "Celestial Aurora",
        subtitle = "Living ribbons of northern light",
        drawableRes = null
    ),
    SACRED_HORIZON(
        displayName = "Sacred Horizon",
        subtitle = "Radiant dawn glow & drifting skies",
        drawableRes = null
    ),
    ALPINE_DUSK(
        displayName = "Alpine Dusk",
        subtitle = "Snow-dusted peaks in soft twilight",
        drawableRes = R.drawable.bg_alpine_dusk_1797692739623
    ),
    DESERT_CANYON(
        displayName = "Desert Canyon",
        subtitle = "Sandstone ridges & amber twilight",
        drawableRes = R.drawable.bg_desert_canyon_1797692740982
    ),
    QUIET_PINES(
        displayName = "Quiet Pines",
        subtitle = "Layered evergreen ridges in mountain fog",
        drawableRes = null
    ),
    MOONLIT_RIDGE(
        displayName = "Moonlit Ridge",
        subtitle = "Crescent moon & drifting twilight clouds",
        drawableRes = null
    );

    companion object {
        fun fromRaw(raw: String?): WallpaperScene =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GOLDEN_VALLEY
    }
}

enum class MotionStyle(
    val displayName: String,
    val description: String
) {
    GOLDEN_MOTES("Golden Motes", "Rising sunlight dust & gentle rays"),
    CELESTIAL_STARS("Starlight Drift", "Twinkling constellations & shooting stars"),
    MORNING_MIST("Morning Mist", "Flowing translucent valley haze"),
    STILL_WATERS("Still Waters", "Concentric light ripples & shimmer"),
    LANTERN_GLOW("Lantern Glow", "Warm floating amber bokeh orbs"),
    WIND_PETALS("Gentle Breeze", "Drifting golden leaves & light traces"),
    RISING_EMBERS("Rising Embers", "Sparse warm sparks drifting gently upward"),
    GENTLE_SNOWFALL("Gentle Snowfall", "Multi-depth soft flakes with light sway"),
    RAIN_STREAKS("Rain Streaks", "Delicate angled evening rain streaks"),
    SUNBEAMS("Sunbeams", "Slow breathing diagonal volumetric shafts");

    companion object {
        fun fromRaw(raw: String?): MotionStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GOLDEN_MOTES
    }
}

enum class WallpaperPalette(
    val displayName: String,
    val topColorHex: Long,
    val midColorHex: Long,
    val bottomColorHex: Long,
    val accentHex: Long,
    val isBright: Boolean = false
) {
    DAWN_GOLD(
        displayName = "Dawn Gold",
        topColorHex = 0xFF1A1624,
        midColorHex = 0xFF3A281E,
        bottomColorHex = 0xFF0E121D,
        accentHex = 0xFFF2C97D
    ),
    MIDNIGHT_SAPPHIRE(
        displayName = "Midnight Sapphire",
        topColorHex = 0xFF070D1C,
        midColorHex = 0xFF112342,
        bottomColorHex = 0xFF060A14,
        accentHex = 0xFF9AC5F4
    ),
    CEDAR_SAGE(
        displayName = "Cedar Sage",
        topColorHex = 0xFF0D1B1A,
        midColorHex = 0xFF1E3730,
        bottomColorHex = 0xFF091211,
        accentHex = 0xFFA5D1B8
    ),
    DESERT_TERRACOTTA(
        displayName = "Terracotta Dusk",
        topColorHex = 0xFF1F1621,
        midColorHex = 0xFF472726,
        bottomColorHex = 0xFF120F17,
        accentHex = 0xFFE8A187
    ),
    ETHEREAL_LAVENDER(
        displayName = "Vespers Violet",
        topColorHex = 0xFF141126,
        midColorHex = 0xFF2B2347,
        bottomColorHex = 0xFF0B0A17,
        accentHex = 0xFFD4C1F5
    ),
    OBSIDIAN_BRONZE(
        displayName = "Obsidian Bronze",
        topColorHex = 0xFF0E1016,
        midColorHex = 0xFF29211B,
        bottomColorHex = 0xFF08090D,
        accentHex = 0xFFE6BE78
    ),
    MORNING_SKY(
        displayName = "Morning Sky",
        topColorHex = 0xFF9AC8EB,
        midColorHex = 0xFFE5EFF7,
        bottomColorHex = 0xFFF3E7D2,
        accentHex = 0xFF1B4978,
        isBright = true
    ),
    ROSE_DUSK(
        displayName = "Rose Dusk",
        topColorHex = 0xFF1F131E,
        midColorHex = 0xFF442537,
        bottomColorHex = 0xFF130B14,
        accentHex = 0xFFE5A4B4
    ),
    AMBER_HEARTH(
        displayName = "Amber Hearth",
        topColorHex = 0xFF1E130D,
        midColorHex = 0xFF4A2B18,
        bottomColorHex = 0xFF120B08,
        accentHex = 0xFFE09155
    ),
    SLATE_VIOLET(
        displayName = "Slate Violet",
        topColorHex = 0xFF131625,
        midColorHex = 0xFF282C46,
        bottomColorHex = 0xFF0B0D18,
        accentHex = 0xFFA5AEDB
    ),
    PEWTER_MIST(
        displayName = "Pewter Mist",
        topColorHex = 0xFF15181D,
        midColorHex = 0xFF2D323A,
        bottomColorHex = 0xFF0E1014,
        accentHex = 0xFFD9D5CC
    );

    val topColor: Color get() = Color(topColorHex)
    val midColor: Color get() = Color(midColorHex)
    val bottomColor: Color get() = Color(bottomColorHex)
    val accentColor: Color get() = Color(accentHex)

    companion object {
        fun fromRaw(raw: String?): WallpaperPalette =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DAWN_GOLD
    }
}

enum class BibleTranslation(val code: String, val fullName: String) {
    NIV("NIV", "New International Version"),
    ESV("ESV", "English Standard Version"),
    NLT("NLT", "New Living Translation"),
    KJV("KJV", "King James Version"),
    CSB("CSB", "Christian Standard Bible");

    companion object {
        fun fromRaw(raw: String?): BibleTranslation =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: NIV
    }
}

enum class CycleInterval(
    val displayName: String,
    val shortLabel: String,
    val intervalHours: Int?
) {
    DAILY("Once a day (set time)", "Daily", null),
    EVERY_1_HOUR("Every 1 hour", "Every 1h", 1),
    EVERY_3_HOURS("Every 3 hours", "Every 3h", 3),
    EVERY_6_HOURS("Every 6 hours", "Every 6h", 6),
    EVERY_12_HOURS("Every 12 hours", "Every 12h", 12),
    ON_UNLOCK("Every screen unlock", "On unlock", null);

    val intervalMillis: Long?
        get() = intervalHours?.let { it * 60L * 60L * 1000L }

    companion object {
        fun fromRaw(raw: String?): CycleInterval =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DAILY
    }
}

enum class VerseFontStyle(
    val displayName: String,
    val sampleTag: String,
    @FontRes val fontRes: Int,
    val isBold: Boolean = false
) {
    SERIF("Classic Serif", "Timeless editorial", R.font.cormorant_garamond, isBold = false),
    SANS_SERIF("Clean Sans", "Crisp modern", R.font.plus_jakarta_sans, isBold = false),
    SCRIPT("Handwritten", "Graceful script", R.font.dancing_script, isBold = false),
    MODERN_BOLD("Modern Bold", "Strong impact", R.font.montserrat, isBold = true),
    CLASSIC_DISPLAY("Classic Display", "Monumental caps", R.font.cinzel, isBold = false);

    fun toComposeFontFamily(): FontFamily = FontFamily(
        Font(fontRes, if (isBold) FontWeight.Bold else FontWeight.Normal)
    )

    companion object {
        fun fromRaw(raw: String?): VerseFontStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SERIF
    }
}

enum class VerseTextColor(
    val displayName: String,
    val colorHex: Long,
    val isDarkInk: Boolean = false
) {
    WARM_IVORY("Warm Ivory", 0xFFFAF6EE),
    PURE_WHITE("Pure White", 0xFFFFFFFF),
    SUNLIT_GOLD("Sunlit Gold", 0xFFF5D88E),
    SOFT_SKY("Soft Sky", 0xFFD9EBFF),
    SAGE_MIST("Sage Mist", 0xFFD7EFE0),
    ROSE_QUARTZ("Rose Quartz", 0xFFF9DCE2),
    DEEP_NAVY("Deep Navy", 0xFF13223D, isDarkInk = true),
    CHARCOAL_INK("Charcoal Ink", 0xFF151922, isDarkInk = true);

    val color: Color get() = Color(colorHex)

    companion object {
        fun fromRaw(raw: String?): VerseTextColor =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: WARM_IVORY
    }
}

enum class ContrastBackingStyle(
    val displayName: String,
    val subtitle: String
) {
    SHADOW("Drop Shadow", "Crisp shadow over moving scenes"),
    SOFT_SCRIM("Frosted Card", "Translucent dark glass panel"),
    PILL_HALO("Soft Vignette", "Subtle dark glow behind text"),
    LIGHT_FROST("Light Glass", "Warm parchment panel for dark ink"),
    NONE("Clean Minimal", "No extra backing");

    companion object {
        fun fromRaw(raw: String?): ContrastBackingStyle =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SHADOW
    }
}

enum class VerseVerticalAlignment(
    val displayName: String,
    val subtitle: String
) {
    TOP("Top", "Leaves lower dock & apps clear"),
    CENTER("Center", "Balanced sanctuary layout"),
    BOTTOM("Bottom", "Clears top clock & weather widgets");

    companion object {
        fun fromRaw(raw: String?): VerseVerticalAlignment =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CENTER
    }
}

@Keep
@IgnoreExtraProperties
data class UserSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val rotationHour: Long = 7L,
    val rotationMinute: Long = 0L,
    val translation: String = "NIV",
    val currentFeelings: List<String> = listOf("Hopeful", "Seeking clarity"),
    val challenges: String = "",
    val plans: String = "",
    val interests: List<String> = listOf("Peace", "Wisdom"),
    val recentInteractions: String = "",
    val calendarContextEnabled: Boolean = false,
    val autoRotateEnabled: Boolean = true,
    val showReflectionOnWallpaper: Boolean = false,
    val lastRotationDate: String = "",
    val cycleInterval: String = CycleInterval.DAILY.name,
    val fontStyle: String = VerseFontStyle.SERIF.name,
    val autoFontStyle: Boolean = true,
    val fontScale: Double = 1.0,
    val textColorId: String = VerseTextColor.WARM_IVORY.name,
    val autoTextColor: Boolean = true,
    val contrastBacking: String = ContrastBackingStyle.SHADOW.name,
    val verticalAlignment: String = VerseVerticalAlignment.CENTER.name,
    val quietHoursEnabled: Boolean = QuietHoursPolicy.DEFAULT_ENABLED,
    val quietHoursStartMinutes: Long = QuietHoursPolicy.DEFAULT_START_MINUTES.toLong(),
    val quietHoursEndMinutes: Long = QuietHoursPolicy.DEFAULT_END_MINUTES.toLong(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val cycleIntervalEnum: CycleInterval get() = CycleInterval.fromRaw(cycleInterval)
    val fontStyleEnum: VerseFontStyle get() = VerseFontStyle.fromRaw(fontStyle)
    val fontScaleClamped: Float get() = fontScale.toFloat().coerceIn(0.75f, 1.40f)
    val textColorEnum: VerseTextColor get() = VerseTextColor.fromRaw(textColorId)
    val contrastBackingEnum: ContrastBackingStyle get() = ContrastBackingStyle.fromRaw(contrastBacking)
    val verticalAlignmentEnum: VerseVerticalAlignment get() = VerseVerticalAlignment.fromRaw(verticalAlignment)
    val quietHoursStartClamped: Int get() = QuietHoursPolicy.clampMinutes(quietHoursStartMinutes.toInt())
    val quietHoursEndClamped: Int get() = QuietHoursPolicy.clampMinutes(quietHoursEndMinutes.toInt())

    fun formattedScheduleTime(): String {
        val h24 = rotationHour.toInt().coerceIn(0, 23)
        val m = rotationMinute.toInt().coerceIn(0, 59)
        val period = if (h24 >= 12) "PM" else "AM"
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return String.format(Locale.US, "%d:%02d %s", h12, m, period)
    }

    fun formattedScheduleBadge(): String {
        if (!autoRotateEnabled) return "Manual Rotation"
        return when (val interval = cycleIntervalEnum) {
            CycleInterval.DAILY -> "Daily · ${formattedScheduleTime()}"
            CycleInterval.ON_UNLOCK -> "Cycles · On Unlock"
            else -> "Cycles · ${interval.shortLabel}"
        }
    }

    fun hasPersonalSignals(): Boolean {
        return currentFeelings.isNotEmpty() ||
            challenges.isNotBlank() ||
            plans.isNotBlank() ||
            interests.isNotEmpty() ||
            recentInteractions.isNotBlank()
    }
}

@Keep
@IgnoreExtraProperties
data class DailyPairing(
    @DocumentId val id: String = "",
    val userId: String = "",
    val combinationKey: String = "",
    val verseReference: String = "",
    val verseText: String = "",
    val translation: String = "NIV",
    val tailoredNote: String = "",
    val contextSummary: String = "",
    val sceneId: String = WallpaperScene.GOLDEN_VALLEY.name,
    val motionStyle: String = MotionStyle.GOLDEN_MOTES.name,
    val paletteId: String = WallpaperPalette.DAWN_GOLD.name,
    val favorite: Boolean = false,
    val active: Boolean = true,
    val scheduledDate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val scene: WallpaperScene get() = WallpaperScene.fromRaw(sceneId)
    val motion: MotionStyle get() = MotionStyle.fromRaw(motionStyle)
    val palette: WallpaperPalette get() = WallpaperPalette.fromRaw(paletteId)
}

data class ActiveWallpaperSnapshot(
    val pairingId: String,
    val combinationKey: String,
    val verseReference: String,
    val verseText: String,
    val translation: String,
    val tailoredNote: String,
    val contextSummary: String,
    val scene: WallpaperScene,
    val motion: MotionStyle,
    val palette: WallpaperPalette,
    val showReflection: Boolean,
    val scheduleLabel: String,
    val scheduledDate: String,
    val fontStyle: VerseFontStyle = VerseFontStyle.SERIF,
    val autoFontStyle: Boolean = true,
    val fontScale: Float = 1.0f,
    val textColor: VerseTextColor = VerseTextColor.WARM_IVORY,
    val autoTextColor: Boolean = true,
    val contrastBacking: ContrastBackingStyle = ContrastBackingStyle.SHADOW,
    val verticalAlignment: VerseVerticalAlignment = VerseVerticalAlignment.CENTER
) {
    fun resolvedTypography(): ResolvedTypographyStyle = WallpaperStyleMatcher.resolve(
        scene = scene,
        motion = motion,
        palette = palette,
        autoFontStyle = autoFontStyle,
        manualFontStyle = fontStyle,
        autoTextColor = autoTextColor,
        manualTextColor = textColor,
        contrastBacking = contrastBacking
    )
}

data class ResolvedTypographyStyle(
    val fontStyle: VerseFontStyle,
    val textColor: VerseTextColor,
    val shadowColorHex: Long,
    val referenceColorHex: Long,
    val noteColorHex: Long,
    val ruleColorHex: Long,
    val isDarkInk: Boolean
) {
    val shadowColor: Color get() = Color(shadowColorHex)
    val referenceColor: Color get() = Color(referenceColorHex)
    val noteColor: Color get() = Color(noteColorHex)
    val ruleColor: Color get() = Color(ruleColorHex)
}

/**
 * Matches complementary typography and high-contrast text + drop-shadow color schemes
 * to the active wallpaper's scene mood, motion style, color palette, and contrast backing.
 */
object WallpaperStyleMatcher {

    fun recommendedFont(
        scene: WallpaperScene,
        motion: MotionStyle,
        palette: WallpaperPalette
    ): VerseFontStyle {
        return when (scene) {
            WallpaperScene.GOLDEN_VALLEY -> VerseFontStyle.SERIF
            WallpaperScene.CEDAR_DAWN -> if (motion == MotionStyle.WIND_PETALS || motion == MotionStyle.MORNING_MIST) {
                VerseFontStyle.SCRIPT
            } else {
                VerseFontStyle.SERIF
            }
            WallpaperScene.OLIVE_HILLS -> if (motion == MotionStyle.STILL_WATERS || motion == MotionStyle.WIND_PETALS) {
                VerseFontStyle.SCRIPT
            } else {
                VerseFontStyle.SERIF
            }
            WallpaperScene.STARLIT_SEA -> if (palette == WallpaperPalette.MIDNIGHT_SAPPHIRE || palette == WallpaperPalette.OBSIDIAN_BRONZE) {
                VerseFontStyle.CLASSIC_DISPLAY
            } else {
                VerseFontStyle.SERIF
            }
            WallpaperScene.CELESTIAL_AURORA -> if (motion == MotionStyle.CELESTIAL_STARS) {
                VerseFontStyle.MODERN_BOLD
            } else {
                VerseFontStyle.SANS_SERIF
            }
            WallpaperScene.SACRED_HORIZON -> if (palette.isBright || palette == WallpaperPalette.DAWN_GOLD) {
                VerseFontStyle.MODERN_BOLD
            } else {
                VerseFontStyle.SANS_SERIF
            }
            WallpaperScene.ALPINE_DUSK -> if (motion == MotionStyle.GENTLE_SNOWFALL) {
                VerseFontStyle.SANS_SERIF
            } else {
                VerseFontStyle.SERIF
            }
            WallpaperScene.DESERT_CANYON -> if (palette == WallpaperPalette.AMBER_HEARTH || palette == WallpaperPalette.DESERT_TERRACOTTA) {
                VerseFontStyle.CLASSIC_DISPLAY
            } else {
                VerseFontStyle.SERIF
            }
            WallpaperScene.QUIET_PINES -> if (motion == MotionStyle.MORNING_MIST || motion == MotionStyle.RAIN_STREAKS) {
                VerseFontStyle.SCRIPT
            } else {
                VerseFontStyle.SERIF
            }
            WallpaperScene.MOONLIT_RIDGE -> if (palette == WallpaperPalette.SLATE_VIOLET || palette == WallpaperPalette.MIDNIGHT_SAPPHIRE) {
                VerseFontStyle.CLASSIC_DISPLAY
            } else {
                VerseFontStyle.SANS_SERIF
            }
        }
    }

    fun recommendedTextColor(
        scene: WallpaperScene,
        palette: WallpaperPalette,
        contrastBacking: ContrastBackingStyle
    ): VerseTextColor {
        // Respect opaque/tinted backing cards so Auto mode always preserves crisp contrast
        if (contrastBacking == ContrastBackingStyle.LIGHT_FROST) {
            return if (palette == WallpaperPalette.MIDNIGHT_SAPPHIRE || palette == WallpaperPalette.MORNING_SKY) {
                VerseTextColor.DEEP_NAVY
            } else {
                VerseTextColor.CHARCOAL_INK
            }
        }
        val usesDarkBacking = contrastBacking == ContrastBackingStyle.SOFT_SCRIM ||
            contrastBacking == ContrastBackingStyle.PILL_HALO

        if (palette.isBright && !usesDarkBacking) {
            return when (scene) {
                WallpaperScene.SACRED_HORIZON,
                WallpaperScene.STARLIT_SEA,
                WallpaperScene.CELESTIAL_AURORA,
                WallpaperScene.ALPINE_DUSK,
                WallpaperScene.MOONLIT_RIDGE -> VerseTextColor.DEEP_NAVY
                WallpaperScene.GOLDEN_VALLEY,
                WallpaperScene.CEDAR_DAWN,
                WallpaperScene.OLIVE_HILLS,
                WallpaperScene.DESERT_CANYON,
                WallpaperScene.QUIET_PINES -> VerseTextColor.CHARCOAL_INK
            }
        }

        return when (palette) {
            WallpaperPalette.MIDNIGHT_SAPPHIRE -> when (scene) {
                WallpaperScene.CELESTIAL_AURORA -> VerseTextColor.SOFT_SKY
                WallpaperScene.STARLIT_SEA -> VerseTextColor.WARM_IVORY
                else -> VerseTextColor.SUNLIT_GOLD
            }
            WallpaperPalette.OBSIDIAN_BRONZE -> when (scene) {
                WallpaperScene.STARLIT_SEA,
                WallpaperScene.SACRED_HORIZON,
                WallpaperScene.CELESTIAL_AURORA -> VerseTextColor.SUNLIT_GOLD
                else -> VerseTextColor.WARM_IVORY
            }
            WallpaperPalette.DAWN_GOLD -> when (scene) {
                WallpaperScene.STARLIT_SEA,
                WallpaperScene.SACRED_HORIZON -> VerseTextColor.SUNLIT_GOLD
                else -> VerseTextColor.WARM_IVORY
            }
            WallpaperPalette.CEDAR_SAGE -> when (scene) {
                WallpaperScene.CELESTIAL_AURORA,
                WallpaperScene.SACRED_HORIZON -> VerseTextColor.SAGE_MIST
                else -> VerseTextColor.WARM_IVORY
            }
            WallpaperPalette.DESERT_TERRACOTTA -> when (scene) {
                WallpaperScene.CELESTIAL_AURORA,
                WallpaperScene.OLIVE_HILLS -> VerseTextColor.ROSE_QUARTZ
                else -> VerseTextColor.WARM_IVORY
            }
            WallpaperPalette.ETHEREAL_LAVENDER -> VerseTextColor.PURE_WHITE
            WallpaperPalette.MORNING_SKY -> VerseTextColor.WARM_IVORY // When placed on dark scrim/halo
            WallpaperPalette.ROSE_DUSK -> when (scene) {
                WallpaperScene.MOONLIT_RIDGE,
                WallpaperScene.ALPINE_DUSK -> VerseTextColor.ROSE_QUARTZ
                else -> VerseTextColor.WARM_IVORY
            }
            WallpaperPalette.AMBER_HEARTH -> when (scene) {
                WallpaperScene.DESERT_CANYON,
                WallpaperScene.SACRED_HORIZON -> VerseTextColor.SUNLIT_GOLD
                else -> VerseTextColor.WARM_IVORY
            }
            WallpaperPalette.SLATE_VIOLET -> when (scene) {
                WallpaperScene.MOONLIT_RIDGE,
                WallpaperScene.CELESTIAL_AURORA -> VerseTextColor.SOFT_SKY
                else -> VerseTextColor.PURE_WHITE
            }
            WallpaperPalette.PEWTER_MIST -> VerseTextColor.WARM_IVORY
        }
    }

    fun resolve(
        scene: WallpaperScene,
        motion: MotionStyle,
        palette: WallpaperPalette,
        autoFontStyle: Boolean,
        manualFontStyle: VerseFontStyle,
        autoTextColor: Boolean,
        manualTextColor: VerseTextColor,
        contrastBacking: ContrastBackingStyle
    ): ResolvedTypographyStyle {
        val resolvedFont = if (autoFontStyle) {
            recommendedFont(scene, motion, palette)
        } else {
            manualFontStyle
        }
        val resolvedColor = if (autoTextColor) {
            recommendedTextColor(scene, palette, contrastBacking)
        } else {
            manualTextColor
        }
        val darkInk = resolvedColor.isDarkInk

        val shadowHex = if (darkInk) {
            // Soft luminous sunlit halo behind crisp dark/navy text on bright daylight or parchment cards
            0xD8FFFDF8L
        } else {
            // Deep atmospheric shadow matched to the wallpaper palette tone
            when (palette) {
                WallpaperPalette.MIDNIGHT_SAPPHIRE -> 0xE6020714L
                WallpaperPalette.OBSIDIAN_BRONZE -> 0xEB04050AL
                WallpaperPalette.DAWN_GOLD -> 0xE0140A05L
                WallpaperPalette.CEDAR_SAGE -> 0xE0040E0CL
                WallpaperPalette.DESERT_TERRACOTTA -> 0xE0160809L
                WallpaperPalette.ETHEREAL_LAVENDER -> 0xE609061AL
                WallpaperPalette.MORNING_SKY -> 0xDF0B1B30L
                WallpaperPalette.ROSE_DUSK -> 0xE2160912L
                WallpaperPalette.AMBER_HEARTH -> 0xE2160A05L
                WallpaperPalette.SLATE_VIOLET -> 0xE6080A18L
                WallpaperPalette.PEWTER_MIST -> 0xE4090B0EL
            }
        }

        val referenceHex = when {
            darkInk && contrastBacking == ContrastBackingStyle.LIGHT_FROST -> 0xFF6A4C1EL
            darkInk && palette.isBright -> palette.accentHex
            darkInk -> 0xFF283D5EL
            palette.isBright -> 0xFFF5D88EL
            else -> palette.accentHex
        }

        val noteHex = when {
            darkInk -> 0xDC1F2A3AL
            else -> (0xDC000000L or (resolvedColor.colorHex and 0x00FFFFFFL))
        }

        val ruleHex = when {
            darkInk && contrastBacking == ContrastBackingStyle.LIGHT_FROST -> 0xB88A6423L
            darkInk && palette.isBright -> (0xC0000000L or (palette.accentHex and 0x00FFFFFFL))
            darkInk -> 0xB8283D5EL
            palette.isBright -> 0xCCF5D88EL
            else -> (0xCC000000L or (palette.accentHex and 0x00FFFFFFL))
        }

        return ResolvedTypographyStyle(
            fontStyle = resolvedFont,
            textColor = resolvedColor,
            shadowColorHex = shadowHex,
            referenceColorHex = referenceHex,
            noteColorHex = noteHex,
            ruleColorHex = ruleHex,
            isDarkInk = darkInk
        )
    }
}

object SelahHelpers {
    val FEELING_PRESETS = listOf(
        "Peaceful",
        "Anxious",
        "Grateful",
        "Overwhelmed",
        "Hopeful",
        "Seeking clarity",
        "Weary",
        "Joyful",
        "Restless",
        "Determined",
        "Grieving",
        "Inspired"
    )

    val INTEREST_PRESETS = listOf(
        "Peace",
        "Wisdom",
        "Courage",
        "Leadership",
        "Family",
        "Creativity",
        "Rest",
        "Healing",
        "Relationships",
        "Purpose",
        "Forgiveness",
        "Nature"
    )

    fun todayIsoDate(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return formatter.format(Date())
    }

    fun buildCombinationKey(
        verseReference: String,
        scene: WallpaperScene,
        motion: MotionStyle,
        palette: WallpaperPalette
    ): String {
        val normalizedRef = verseReference
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(64)
        return "${normalizedRef}__${scene.name.lowercase(Locale.US)}__${motion.name.lowercase(Locale.US)}__${palette.name.lowercase(Locale.US)}"
            .take(155)
    }

    fun buildGoogleSearchUrl(verseReference: String, translation: String): String {
        val query = "$verseReference $translation Bible verse full chapter context"
        return "https://www.google.com/search?q=${Uri.encode(query)}"
    }

    fun openVerseInGoogleSearch(context: Context, verseReference: String, translation: String) {
        val url = buildGoogleSearchUrl(verseReference, translation)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}
