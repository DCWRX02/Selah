package com.example.data.model

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.Keep
import androidx.compose.ui.graphics.Color
import com.example.R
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
    WIND_PETALS("Gentle Breeze", "Drifting golden leaves & light traces");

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
    val accentHex: Long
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
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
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
    val scheduledDate: String
)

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
