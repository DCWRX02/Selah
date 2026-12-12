package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.ContrastBackingStyle
import com.example.data.model.CycleInterval
import com.example.data.model.DailyPairing
import com.example.data.model.MotionStyle
import com.example.data.model.SelahHelpers
import com.example.data.model.UserSettings
import com.example.data.model.VerseFontStyle
import com.example.data.model.VerseTextColor
import com.example.data.model.VerseVerticalAlignment
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import java.util.Locale

/**
 * Lightweight local mirror of the active verse + moving wallpaper configuration, typography,
 * layout, and cycling schedule. Read synchronously by SelahWallpaperService (Live Wallpaper),
 * SelahWidgetProvider (Home Widget), and DailyRotationReceiver (scheduled background rotation).
 */
class ActiveWallpaperStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun saveActivePairing(pairing: DailyPairing, settings: UserSettings?) {
        val scheduleLabel = settings?.formattedScheduleBadge() ?: getScheduleLabel()
        val showReflection = settings?.showReflectionOnWallpaper ?: getShowReflection()
        val updatedSeen = getSeenCombinationKeys().toMutableSet().apply {
            if (pairing.combinationKey.isNotBlank()) add(pairing.combinationKey)
        }
        prefs.edit()
            .putString(KEY_PAIRING_ID, pairing.id)
            .putString(KEY_COMBINATION_KEY, pairing.combinationKey)
            .putString(KEY_VERSE_REFERENCE, pairing.verseReference)
            .putString(KEY_VERSE_TEXT, pairing.verseText)
            .putString(KEY_TRANSLATION, pairing.translation)
            .putString(KEY_TAILORED_NOTE, pairing.tailoredNote)
            .putString(KEY_CONTEXT_SUMMARY, pairing.contextSummary)
            .putString(KEY_SCENE_ID, pairing.sceneId)
            .putString(KEY_MOTION_STYLE, pairing.motionStyle)
            .putString(KEY_PALETTE_ID, pairing.paletteId)
            .putBoolean(KEY_SHOW_REFLECTION, showReflection)
            .putString(KEY_SCHEDULE_LABEL, scheduleLabel)
            .putString(KEY_SCHEDULED_DATE, pairing.scheduledDate)
            .putStringSet(KEY_SEEN_COMBINATIONS, updatedSeen)
            .putLong(KEY_REVISION, System.currentTimeMillis())
            .apply()
    }

    fun saveSnapshot(snapshot: ActiveWallpaperSnapshot, markRotationNow: Boolean = true) {
        val updatedSeen = getSeenCombinationKeys().toMutableSet().apply {
            if (snapshot.combinationKey.isNotBlank()) add(snapshot.combinationKey)
        }
        val now = System.currentTimeMillis()
        val editor = prefs.edit()
            .putString(KEY_PAIRING_ID, snapshot.pairingId)
            .putString(KEY_COMBINATION_KEY, snapshot.combinationKey)
            .putString(KEY_VERSE_REFERENCE, snapshot.verseReference)
            .putString(KEY_VERSE_TEXT, snapshot.verseText)
            .putString(KEY_TRANSLATION, snapshot.translation)
            .putString(KEY_TAILORED_NOTE, snapshot.tailoredNote)
            .putString(KEY_CONTEXT_SUMMARY, snapshot.contextSummary)
            .putString(KEY_SCENE_ID, snapshot.scene.name)
            .putString(KEY_MOTION_STYLE, snapshot.motion.name)
            .putString(KEY_PALETTE_ID, snapshot.palette.name)
            .putBoolean(KEY_SHOW_REFLECTION, snapshot.showReflection)
            .putString(KEY_SCHEDULE_LABEL, snapshot.scheduleLabel)
            .putString(KEY_SCHEDULED_DATE, snapshot.scheduledDate)
            .putStringSet(KEY_SEEN_COMBINATIONS, updatedSeen)
            .putLong(KEY_REVISION, now)
        if (markRotationNow) {
            editor.putLong(KEY_LAST_ROTATION_MILLIS, now)
        }
        editor.apply()
    }

    fun markRotationTimestamp(timeMillis: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_ROTATION_MILLIS, timeMillis).apply()
    }

    fun saveScheduleConfig(
        hour: Int,
        minute: Int,
        autoRotateEnabled: Boolean,
        cycleInterval: CycleInterval,
        translation: String,
        showReflection: Boolean,
        feelings: List<String>,
        interests: List<String>,
        fontStyle: VerseFontStyle,
        autoFontStyle: Boolean,
        fontScale: Float,
        textColor: VerseTextColor,
        autoTextColor: Boolean,
        contrastBacking: ContrastBackingStyle,
        verticalAlignment: VerseVerticalAlignment
    ) {
        val period = if (hour >= 12) "PM" else "AM"
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        val dailyTimeLabel = String.format(Locale.US, "%d:%02d %s", h12, minute, period)
        val label = if (!autoRotateEnabled) {
            "Manual"
        } else when (cycleInterval) {
            CycleInterval.DAILY -> "Daily · $dailyTimeLabel"
            CycleInterval.ON_UNLOCK -> "On Unlock"
            else -> cycleInterval.shortLabel
        }
        prefs.edit()
            .putInt(KEY_ROTATION_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_ROTATION_MINUTE, minute.coerceIn(0, 59))
            .putBoolean(KEY_AUTO_ROTATE, autoRotateEnabled)
            .putString(KEY_CYCLE_INTERVAL, cycleInterval.name)
            .putString(KEY_PREFERRED_TRANSLATION, translation)
            .putBoolean(KEY_SHOW_REFLECTION, showReflection)
            .putString(KEY_SCHEDULE_LABEL, label)
            .putStringSet(KEY_CACHED_FEELINGS, feelings.toSet())
            .putStringSet(KEY_CACHED_INTERESTS, interests.toSet())
            .putString(KEY_FONT_STYLE, fontStyle.name)
            .putBoolean(KEY_AUTO_FONT_STYLE, autoFontStyle)
            .putFloat(KEY_FONT_SCALE, fontScale.coerceIn(0.75f, 1.40f))
            .putString(KEY_TEXT_COLOR, textColor.name)
            .putBoolean(KEY_AUTO_TEXT_COLOR, autoTextColor)
            .putString(KEY_CONTRAST_BACKING, contrastBacking.name)
            .putString(KEY_VERTICAL_ALIGNMENT, verticalAlignment.name)
            .putLong(KEY_REVISION, System.currentTimeMillis())
            .apply()
    }

    fun saveTypographyConfig(
        fontStyle: VerseFontStyle,
        autoFontStyle: Boolean,
        fontScale: Float,
        textColor: VerseTextColor,
        autoTextColor: Boolean,
        contrastBacking: ContrastBackingStyle,
        verticalAlignment: VerseVerticalAlignment
    ) {
        prefs.edit()
            .putString(KEY_FONT_STYLE, fontStyle.name)
            .putBoolean(KEY_AUTO_FONT_STYLE, autoFontStyle)
            .putFloat(KEY_FONT_SCALE, fontScale.coerceIn(0.75f, 1.40f))
            .putString(KEY_TEXT_COLOR, textColor.name)
            .putBoolean(KEY_AUTO_TEXT_COLOR, autoTextColor)
            .putString(KEY_CONTRAST_BACKING, contrastBacking.name)
            .putString(KEY_VERTICAL_ALIGNMENT, verticalAlignment.name)
            .putLong(KEY_REVISION, System.currentTimeMillis())
            .apply()
    }

    fun syncSeenKeys(keys: Collection<String>) {
        val merged = getSeenCombinationKeys().toMutableSet().apply {
            addAll(keys.filter { it.isNotBlank() })
        }
        prefs.edit().putStringSet(KEY_SEEN_COMBINATIONS, merged).apply()
    }

    fun getSeenCombinationKeys(): Set<String> {
        return prefs.getStringSet(KEY_SEEN_COMBINATIONS, emptySet())?.toSet() ?: emptySet()
    }

    fun getRotationHour(): Int = prefs.getInt(KEY_ROTATION_HOUR, 7)
    fun getRotationMinute(): Int = prefs.getInt(KEY_ROTATION_MINUTE, 0)
    fun isAutoRotateEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_ROTATE, true)
    fun getCycleInterval(): CycleInterval = CycleInterval.fromRaw(prefs.getString(KEY_CYCLE_INTERVAL, null))
    fun getLastRotationMillis(): Long = prefs.getLong(KEY_LAST_ROTATION_MILLIS, 0L)
    fun getPreferredTranslation(): String = prefs.getString(KEY_PREFERRED_TRANSLATION, "NIV") ?: "NIV"
    fun getShowReflection(): Boolean = prefs.getBoolean(KEY_SHOW_REFLECTION, false)
    fun getScheduleLabel(): String = prefs.getString(KEY_SCHEDULE_LABEL, "Daily · 7:00 AM") ?: "Daily · 7:00 AM"
    fun getCachedFeelings(): Set<String> = prefs.getStringSet(KEY_CACHED_FEELINGS, emptySet())?.toSet() ?: emptySet()
    fun getCachedInterests(): Set<String> = prefs.getStringSet(KEY_CACHED_INTERESTS, emptySet())?.toSet() ?: emptySet()

    fun getFontStyle(): VerseFontStyle = VerseFontStyle.fromRaw(prefs.getString(KEY_FONT_STYLE, null))
    fun isAutoFontStyle(): Boolean = prefs.getBoolean(KEY_AUTO_FONT_STYLE, true)
    fun getFontScale(): Float = prefs.getFloat(KEY_FONT_SCALE, 1.0f).coerceIn(0.75f, 1.40f)
    fun getTextColor(): VerseTextColor = VerseTextColor.fromRaw(prefs.getString(KEY_TEXT_COLOR, null))
    fun isAutoTextColor(): Boolean = prefs.getBoolean(KEY_AUTO_TEXT_COLOR, true)
    fun getContrastBacking(): ContrastBackingStyle = ContrastBackingStyle.fromRaw(prefs.getString(KEY_CONTRAST_BACKING, null))
    fun getVerticalAlignment(): VerseVerticalAlignment = VerseVerticalAlignment.fromRaw(prefs.getString(KEY_VERTICAL_ALIGNMENT, null))

    fun getActiveSnapshot(): ActiveWallpaperSnapshot {
        val ref = prefs.getString(KEY_VERSE_REFERENCE, null)
        val text = prefs.getString(KEY_VERSE_TEXT, null)
        val fontStyle = getFontStyle()
        val autoFontStyle = isAutoFontStyle()
        val fontScale = getFontScale()
        val textColor = getTextColor()
        val autoTextColor = isAutoTextColor()
        val contrastBacking = getContrastBacking()
        val verticalAlignment = getVerticalAlignment()

        if (ref.isNullOrBlank() || text.isNullOrBlank()) {
            return ActiveWallpaperSnapshot(
                pairingId = "default_seed",
                combinationKey = SelahHelpers.buildCombinationKey(
                    "Psalm 46:10",
                    WallpaperScene.GOLDEN_VALLEY,
                    MotionStyle.GOLDEN_MOTES,
                    WallpaperPalette.DAWN_GOLD
                ),
                verseReference = "Psalm 46:10",
                verseText = "Be still, and know that I am God; I will be exalted among the nations, I will be exalted in the earth.",
                translation = getPreferredTranslation(),
                tailoredNote = "A quiet anchor before the day begins—pause and breathe in stillness.",
                contextSummary = "Daily Sanctuary",
                scene = WallpaperScene.GOLDEN_VALLEY,
                motion = MotionStyle.GOLDEN_MOTES,
                palette = WallpaperPalette.DAWN_GOLD,
                showReflection = getShowReflection(),
                scheduleLabel = getScheduleLabel(),
                scheduledDate = SelahHelpers.todayIsoDate(),
                fontStyle = fontStyle,
                autoFontStyle = autoFontStyle,
                fontScale = fontScale,
                textColor = textColor,
                autoTextColor = autoTextColor,
                contrastBacking = contrastBacking,
                verticalAlignment = verticalAlignment
            )
        }
        return ActiveWallpaperSnapshot(
            pairingId = prefs.getString(KEY_PAIRING_ID, "") ?: "",
            combinationKey = prefs.getString(KEY_COMBINATION_KEY, "") ?: "",
            verseReference = ref,
            verseText = text,
            translation = prefs.getString(KEY_TRANSLATION, "NIV") ?: "NIV",
            tailoredNote = prefs.getString(KEY_TAILORED_NOTE, "") ?: "",
            contextSummary = prefs.getString(KEY_CONTEXT_SUMMARY, "") ?: "",
            scene = WallpaperScene.fromRaw(prefs.getString(KEY_SCENE_ID, null)),
            motion = MotionStyle.fromRaw(prefs.getString(KEY_MOTION_STYLE, null)),
            palette = WallpaperPalette.fromRaw(prefs.getString(KEY_PALETTE_ID, null)),
            showReflection = prefs.getBoolean(KEY_SHOW_REFLECTION, false),
            scheduleLabel = prefs.getString(KEY_SCHEDULE_LABEL, "Daily · 7:00 AM") ?: "Daily · 7:00 AM",
            scheduledDate = prefs.getString(KEY_SCHEDULED_DATE, SelahHelpers.todayIsoDate()) ?: SelahHelpers.todayIsoDate(),
            fontStyle = fontStyle,
            autoFontStyle = autoFontStyle,
            fontScale = fontScale,
            textColor = textColor,
            autoTextColor = autoTextColor,
            contrastBacking = contrastBacking,
            verticalAlignment = verticalAlignment
        )
    }

    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val PREFS_NAME = "selah_active_wallpaper_store"
        private const val KEY_PAIRING_ID = "pairing_id"
        private const val KEY_COMBINATION_KEY = "combination_key"
        private const val KEY_VERSE_REFERENCE = "verse_reference"
        private const val KEY_VERSE_TEXT = "verse_text"
        private const val KEY_TRANSLATION = "translation"
        private const val KEY_TAILORED_NOTE = "tailored_note"
        private const val KEY_CONTEXT_SUMMARY = "context_summary"
        private const val KEY_SCENE_ID = "scene_id"
        private const val KEY_MOTION_STYLE = "motion_style"
        private const val KEY_PALETTE_ID = "palette_id"
        private const val KEY_SHOW_REFLECTION = "show_reflection"
        private const val KEY_SCHEDULE_LABEL = "schedule_label"
        private const val KEY_SCHEDULED_DATE = "scheduled_date"
        private const val KEY_ROTATION_HOUR = "rotation_hour"
        private const val KEY_ROTATION_MINUTE = "rotation_minute"
        private const val KEY_AUTO_ROTATE = "auto_rotate"
        private const val KEY_CYCLE_INTERVAL = "cycle_interval"
        private const val KEY_LAST_ROTATION_MILLIS = "last_rotation_millis"
        private const val KEY_PREFERRED_TRANSLATION = "preferred_translation"
        private const val KEY_SEEN_COMBINATIONS = "seen_combinations"
        private const val KEY_CACHED_FEELINGS = "cached_feelings"
        private const val KEY_CACHED_INTERESTS = "cached_interests"
        private const val KEY_FONT_STYLE = "font_style"
        private const val KEY_AUTO_FONT_STYLE = "auto_font_style"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_TEXT_COLOR = "text_color"
        private const val KEY_AUTO_TEXT_COLOR = "auto_text_color"
        private const val KEY_CONTRAST_BACKING = "contrast_backing"
        private const val KEY_VERTICAL_ALIGNMENT = "vertical_alignment"
        private const val KEY_REVISION = "revision"
    }
}
