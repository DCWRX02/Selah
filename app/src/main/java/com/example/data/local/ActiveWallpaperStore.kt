package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.DailyPairing
import com.example.data.model.MotionStyle
import com.example.data.model.SelahHelpers
import com.example.data.model.UserSettings
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import java.util.Locale

/**
 * Lightweight local mirror of the active verse + moving wallpaper configuration and schedule.
 * Read synchronously by SelahWallpaperService (Live Wallpaper), SelahWidgetProvider (Home Widget),
 * and DailyRotationReceiver (scheduled background rotation).
 */
class ActiveWallpaperStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun saveActivePairing(pairing: DailyPairing, settings: UserSettings?) {
        val scheduleLabel = settings?.formattedScheduleTime() ?: getScheduleLabel()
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

    fun saveSnapshot(snapshot: ActiveWallpaperSnapshot) {
        val updatedSeen = getSeenCombinationKeys().toMutableSet().apply {
            if (snapshot.combinationKey.isNotBlank()) add(snapshot.combinationKey)
        }
        prefs.edit()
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
            .putLong(KEY_REVISION, System.currentTimeMillis())
            .apply()
    }

    fun saveScheduleConfig(
        hour: Int,
        minute: Int,
        autoRotateEnabled: Boolean,
        translation: String,
        showReflection: Boolean,
        feelings: List<String>,
        interests: List<String>
    ) {
        val period = if (hour >= 12) "PM" else "AM"
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        val label = String.format(Locale.US, "%d:%02d %s", h12, minute, period)
        prefs.edit()
            .putInt(KEY_ROTATION_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_ROTATION_MINUTE, minute.coerceIn(0, 59))
            .putBoolean(KEY_AUTO_ROTATE, autoRotateEnabled)
            .putString(KEY_PREFERRED_TRANSLATION, translation)
            .putBoolean(KEY_SHOW_REFLECTION, showReflection)
            .putString(KEY_SCHEDULE_LABEL, label)
            .putStringSet(KEY_CACHED_FEELINGS, feelings.toSet())
            .putStringSet(KEY_CACHED_INTERESTS, interests.toSet())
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
    fun getPreferredTranslation(): String = prefs.getString(KEY_PREFERRED_TRANSLATION, "NIV") ?: "NIV"
    fun getShowReflection(): Boolean = prefs.getBoolean(KEY_SHOW_REFLECTION, false)
    fun getScheduleLabel(): String = prefs.getString(KEY_SCHEDULE_LABEL, "7:00 AM") ?: "7:00 AM"
    fun getCachedFeelings(): Set<String> = prefs.getStringSet(KEY_CACHED_FEELINGS, emptySet())?.toSet() ?: emptySet()
    fun getCachedInterests(): Set<String> = prefs.getStringSet(KEY_CACHED_INTERESTS, emptySet())?.toSet() ?: emptySet()

    fun getActiveSnapshot(): ActiveWallpaperSnapshot {
        val ref = prefs.getString(KEY_VERSE_REFERENCE, null)
        val text = prefs.getString(KEY_VERSE_TEXT, null)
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
                scheduledDate = SelahHelpers.todayIsoDate()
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
            scheduleLabel = prefs.getString(KEY_SCHEDULE_LABEL, "7:00 AM") ?: "7:00 AM",
            scheduledDate = prefs.getString(KEY_SCHEDULED_DATE, SelahHelpers.todayIsoDate()) ?: SelahHelpers.todayIsoDate()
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
        private const val KEY_PREFERRED_TRANSLATION = "preferred_translation"
        private const val KEY_SEEN_COMBINATIONS = "seen_combinations"
        private const val KEY_CACHED_FEELINGS = "cached_feelings"
        private const val KEY_CACHED_INTERESTS = "cached_interests"
        private const val KEY_REVISION = "revision"
    }
}
