package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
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
import com.example.scheduler.OfflineRotationVault
import com.google.firebase.Timestamp
import org.json.JSONArray
import org.json.JSONObject
import java.util.BitSet
import java.util.Date
import java.util.Locale

/**
 * Represents a verse + wallpaper pairing cycled in the background (via scheduled alarm or
 * screen unlock) that is persisted durably on disk until archived into Firestore.
 */
data class PendingBackgroundCycle(
    val localId: String,
    val combinationKey: String,
    val verseReference: String,
    val verseText: String,
    val translation: String,
    val tailoredNote: String,
    val contextSummary: String,
    val sceneId: String,
    val motionStyle: String,
    val paletteId: String,
    val scheduledDate: String,
    val cycledAtMillis: Long,
    val cycleIntervalName: String
) {
    fun toDailyPairing(userId: String, active: Boolean): DailyPairing {
        val ts = Timestamp(Date(cycledAtMillis))
        return DailyPairing(
            id = localId,
            userId = userId,
            combinationKey = combinationKey,
            verseReference = verseReference,
            verseText = verseText,
            translation = translation,
            tailoredNote = tailoredNote,
            contextSummary = contextSummary,
            sceneId = sceneId,
            motionStyle = motionStyle,
            paletteId = paletteId,
            favorite = false,
            active = active,
            scheduledDate = scheduledDate,
            createdAt = ts,
            updatedAt = ts
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("localId", localId)
        put("combinationKey", combinationKey)
        put("verseReference", verseReference)
        put("verseText", verseText)
        put("translation", translation)
        put("tailoredNote", tailoredNote)
        put("contextSummary", contextSummary)
        put("sceneId", sceneId)
        put("motionStyle", motionStyle)
        put("paletteId", paletteId)
        put("scheduledDate", scheduledDate)
        put("cycledAtMillis", cycledAtMillis)
        put("cycleIntervalName", cycleIntervalName)
    }

    companion object {
        fun fromJson(obj: JSONObject): PendingBackgroundCycle? {
            val key = obj.optString("combinationKey", "")
            val ref = obj.optString("verseReference", "")
            val text = obj.optString("verseText", "")
            if (key.isBlank() || ref.isBlank() || text.isBlank()) return null
            return PendingBackgroundCycle(
                localId = obj.optString("localId", "pending_${System.currentTimeMillis()}"),
                combinationKey = key,
                verseReference = ref,
                verseText = text,
                translation = obj.optString("translation", "KJV").ifBlank { "KJV" },
                tailoredNote = obj.optString("tailoredNote", ""),
                contextSummary = obj.optString("contextSummary", "Auto Cycle"),
                sceneId = WallpaperScene.fromRaw(obj.optString("sceneId", null)).name,
                motionStyle = MotionStyle.fromRaw(obj.optString("motionStyle", null)).name,
                paletteId = WallpaperPalette.fromRaw(obj.optString("paletteId", null)).name,
                scheduledDate = obj.optString("scheduledDate", SelahHelpers.todayIsoDate()),
                cycledAtMillis = obj.optLong("cycledAtMillis", System.currentTimeMillis()),
                cycleIntervalName = obj.optString("cycleIntervalName", CycleInterval.DAILY.name)
            )
        }
    }
}

/**
 * Thread-safe, durable local persistence for the active verse, moving wallpaper configuration,
 * typography, layout, cycling schedule, strict non-repeating shown-verse history across all
 * 31,102 Bible verses, and background-cycled archive queue.
 *
 * All state-mutating operations synchronize on [STORE_LOCK] and flush via synchronous `.commit()`
 * so background receivers, the live wallpaper service, home widgets, and the foreground UI never
 * race or overwrite each other's verse state.
 */
class ActiveWallpaperStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun saveActivePairing(
        pairing: DailyPairing,
        settings: UserSettings?,
        markRotationNow: Boolean = false
    ) {
        synchronized(STORE_LOCK) {
            val scheduleLabel = settings?.formattedScheduleBadge() ?: getScheduleLabel()
            val showReflection = settings?.showReflectionOnWallpaper ?: getShowReflection()
            val updatedSeen = getSeenCombinationKeys().toMutableSet().apply {
                if (pairing.combinationKey.isNotBlank()) add(pairing.combinationKey)
            }

            // Record this verse in the persistent non-repeating shown-verse history
            val bitSet = readShownBitSetLocked()
            val extraRefs = readShownExtraRefsLocked().toMutableSet()
            val activeVerseId = markReferenceIntoHistoryLocked(
                reference = pairing.verseReference,
                bitSet = bitSet,
                extraRefs = extraRefs
            )

            val now = System.currentTimeMillis()
            val editor = prefs.edit()
                .putString(KEY_PAIRING_ID, pairing.id)
                .putString(KEY_COMBINATION_KEY, pairing.combinationKey)
                .putString(KEY_ACTIVE_VERSE_ID, activeVerseId)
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
                .putString(KEY_SHOWN_VERSE_BITSET, encodeBitSet(bitSet))
                .putStringSet(KEY_SHOWN_EXTRA_REFS, extraRefs)
                .putInt(KEY_SHOWN_VERSE_COUNT, bitSet.cardinality())
                .putBoolean(KEY_LOCAL_ACTIVE_UNSYNCED, false)
                .putLong(KEY_REVISION, now)
            if (markRotationNow) {
                editor.putLong(KEY_LAST_ROTATION_MILLIS, now)
            }
            editor.commit()
        }
    }

    /**
     * Atomically selects a fresh, non-repeating verse from the complete 66-book Bible dataset
     * (all 31,102 verses) together with a fresh moving wallpaper background, updates the
     * persistent shown-verse history (resetting ONLY if all 31,102 verses were exhausted),
     * logs the cycle with its exact timestamp into the archive queue, and commits everything
     * synchronously in a single [SharedPreferences.Editor.commit] transaction.
     */
    fun executeAtomicBackgroundCycle(
        interval: CycleInterval,
        cycleContextPrefix: String,
        cycledAtMillis: Long = System.currentTimeMillis()
    ): ActiveWallpaperSnapshot {
        synchronized(STORE_LOCK) {
            val previous = getActiveSnapshot()
            val bitSet = readShownBitSetLocked()
            val extraRefs = readShownExtraRefsLocked().toMutableSet()

            // Guarantee the currently displayed verse is always marked shown before selecting the next one
            val prevVerseId = prefs.getString(KEY_ACTIVE_VERSE_ID, null)?.takeIf { it.isNotBlank() }
                ?: FullBibleCatalog.parseReferenceToVerseIds(previous.verseReference).firstOrNull()
            if (hasSavedPairing()) {
                markReferenceIntoHistoryLocked(previous.verseReference, bitSet, extraRefs)
            }

            // Also ensure any previously archived local pending cycles are marked shown
            getPendingBackgroundCycles().forEach { pending ->
                markReferenceIntoHistoryLocked(pending.verseReference, bitSet, extraRefs)
            }

            val selection = OfflineRotationVault.nextUniqueFullBibleSnapshot(
                context = appContext,
                shownBitSet = bitSet,
                seenCombinationKeys = getSeenCombinationKeys(),
                currentVerseId = prevVerseId,
                scheduleLabel = getScheduleLabel(),
                showReflection = getShowReflection(),
                previousScene = previous.scene,
                previousMotion = previous.motion,
                previousPalette = previous.palette,
                cycleContextPrefix = cycleContextPrefix,
                cycledAtMillis = cycledAtMillis
            )

            // Only reset the shown-verse history once every single verse in the 66-book Bible has been shown
            if (selection.historyWasReset) {
                bitSet.clear()
                extraRefs.clear()
            }
            bitSet.set(selection.verseIndex)

            val snapshot = selection.snapshot
            val updatedSeen = getSeenCombinationKeys().toMutableSet().apply {
                if (snapshot.combinationKey.isNotBlank()) add(snapshot.combinationKey)
            }

            val pendingEntry = PendingBackgroundCycle(
                localId = snapshot.pairingId.ifBlank { "bg_${cycledAtMillis}" },
                combinationKey = snapshot.combinationKey,
                verseReference = snapshot.verseReference,
                verseText = snapshot.verseText,
                translation = snapshot.translation,
                tailoredNote = snapshot.tailoredNote,
                contextSummary = snapshot.contextSummary,
                sceneId = snapshot.scene.name,
                motionStyle = snapshot.motion.name,
                paletteId = snapshot.palette.name,
                scheduledDate = snapshot.scheduledDate,
                cycledAtMillis = cycledAtMillis,
                cycleIntervalName = interval.name
            )

            val queue = getPendingBackgroundCycles().toMutableList()
            if (queue.none { it.combinationKey == pendingEntry.combinationKey }) {
                queue.add(pendingEntry)
            }
            val boundedQueue = if (queue.size > MAX_PENDING_ARCHIVE_QUEUE) {
                queue.takeLast(MAX_PENDING_ARCHIVE_QUEUE)
            } else {
                queue
            }

            val editor = prefs.edit()
                .putString(KEY_PAIRING_ID, pendingEntry.localId)
                .putString(KEY_COMBINATION_KEY, snapshot.combinationKey)
                .putString(KEY_ACTIVE_VERSE_ID, selection.verseId)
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
                .putString(KEY_SHOWN_VERSE_BITSET, encodeBitSet(bitSet))
                .putStringSet(KEY_SHOWN_EXTRA_REFS, extraRefs)
                .putInt(KEY_SHOWN_VERSE_COUNT, bitSet.cardinality())
                .putString(KEY_PENDING_BACKGROUND_CYCLES, serializePendingQueue(boundedQueue))
                .putBoolean(KEY_LOCAL_ACTIVE_UNSYNCED, true)
                .putLong(KEY_LAST_ROTATION_MILLIS, cycledAtMillis)
                .putLong(KEY_REVISION, cycledAtMillis)
            if (selection.historyWasReset) {
                editor.putLong(KEY_LAST_HISTORY_RESET_MILLIS, cycledAtMillis)
            }
            editor.commit()

            return getActiveSnapshot()
        }
    }

    /**
     * Synchronizes all previously displayed verses from the user's cloud/local Archive into the
     * persistent shown-verse BitSet so verses shown on previous days are strictly excluded until
     * the entire 66-book Bible dataset has been exhausted.
     */
    fun syncShownVersesFromArchive(pairings: Collection<DailyPairing>) {
        if (pairings.isEmpty()) return
        synchronized(STORE_LOCK) {
            val resetCutoffMs = prefs.getLong(KEY_LAST_HISTORY_RESET_MILLIS, 0L)
            val bitSet = readShownBitSetLocked()
            val extraRefs = readShownExtraRefsLocked().toMutableSet()
            val beforeCard = bitSet.cardinality()
            val beforeExtraSize = extraRefs.size

            for (pairing in pairings) {
                val createdMs = pairing.createdAt?.toDate()?.time
                if (resetCutoffMs > 0L && createdMs != null && createdMs < resetCutoffMs) {
                    continue
                }
                if (pairing.verseReference.isNotBlank()) {
                    markReferenceIntoHistoryLocked(pairing.verseReference, bitSet, extraRefs)
                }
            }

            if (bitSet.cardinality() != beforeCard || extraRefs.size != beforeExtraSize) {
                prefs.edit()
                    .putString(KEY_SHOWN_VERSE_BITSET, encodeBitSet(bitSet))
                    .putStringSet(KEY_SHOWN_EXTRA_REFS, extraRefs)
                    .putInt(KEY_SHOWN_VERSE_COUNT, bitSet.cardinality())
                    .commit()
            }
        }
    }

    /**
     * Checks whether any verse in [reference] (single verse or range) has already been displayed
     * in the current full-Bible non-repeating cycle.
     */
    fun isReferenceAlreadyShown(reference: String): Boolean {
        synchronized(STORE_LOCK) {
            val bitSet = readShownBitSetLocked()
            val indices = FullBibleCatalog.resolveReferenceToIndices(appContext, reference)
            if (indices.isNotEmpty()) {
                return indices.any { bitSet.get(it) }
            }
            val normalized = normalizeExtraRef(reference)
            return normalized.isNotBlank() && normalized in readShownExtraRefsLocked()
        }
    }

    fun getShownVerseBitSetCopy(): BitSet {
        synchronized(STORE_LOCK) {
            return readShownBitSetLocked().clone() as BitSet
        }
    }

    fun getShownVerseCount(): Int {
        synchronized(STORE_LOCK) {
            val stored = prefs.getInt(KEY_SHOWN_VERSE_COUNT, -1)
            if (stored >= 0) return stored
            return readShownBitSetLocked().cardinality()
        }
    }

    fun getActiveVerseId(): String = prefs.getString(KEY_ACTIVE_VERSE_ID, "") ?: ""

    /**
     * If all 31,102 verses have been shown, clears the shown-verse history so a fresh pass
     * through the complete Bible begins cleanly.
     */
    fun resetShownHistoryIfExhausted(nowMillis: Long = System.currentTimeMillis()): Boolean {
        synchronized(STORE_LOCK) {
            val total = FullBibleCatalog.getTotalVerseCount(appContext)
            val bitSet = readShownBitSetLocked()
            if (bitSet.cardinality() < total) return false
            bitSet.clear()
            prefs.edit()
                .putString(KEY_SHOWN_VERSE_BITSET, "")
                .putStringSet(KEY_SHOWN_EXTRA_REFS, emptySet())
                .putInt(KEY_SHOWN_VERSE_COUNT, 0)
                .putLong(KEY_LAST_HISTORY_RESET_MILLIS, nowMillis)
                .commit()
            return true
        }
    }

    fun getPendingBackgroundCycles(): List<PendingBackgroundCycle> {
        val raw = prefs.getString(KEY_PENDING_BACKGROUND_CYCLES, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    PendingBackgroundCycle.fromJson(obj)?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun hasPendingBackgroundCycles(): Boolean = getPendingBackgroundCycles().isNotEmpty()

    fun hasUnsyncedLocalActive(): Boolean = prefs.getBoolean(KEY_LOCAL_ACTIVE_UNSYNCED, false)

    fun hasSavedPairing(): Boolean {
        val ref = prefs.getString(KEY_VERSE_REFERENCE, null)
        val text = prefs.getString(KEY_VERSE_TEXT, null)
        return !ref.isNullOrBlank() && !text.isNullOrBlank()
    }

    fun getActivePairingId(): String = prefs.getString(KEY_PAIRING_ID, "") ?: ""

    fun getRevision(): Long = prefs.getLong(KEY_REVISION, 0L)

    /**
     * Removes a single pending background cycle once archived to Firestore, and if it matches
     * the currently active local pairing, binds its persisted Firestore document ID.
     */
    fun markPendingCycleArchived(
        combinationKey: String,
        firestoreDocId: String?
    ) {
        synchronized(STORE_LOCK) {
            val remaining = getPendingBackgroundCycles().filterNot { it.combinationKey == combinationKey }
            val currentCombo = prefs.getString(KEY_COMBINATION_KEY, "") ?: ""
            val editor = prefs.edit()
                .putString(KEY_PENDING_BACKGROUND_CYCLES, serializePendingQueue(remaining))
            if (!firestoreDocId.isNullOrBlank() && currentCombo == combinationKey) {
                editor.putString(KEY_PAIRING_ID, firestoreDocId)
            }
            if (remaining.isEmpty()) {
                editor.putBoolean(KEY_LOCAL_ACTIVE_UNSYNCED, false)
            }
            editor.commit()
        }
    }

    fun markRotationTimestamp(timeMillis: Long = System.currentTimeMillis()) {
        synchronized(STORE_LOCK) {
            prefs.edit().putLong(KEY_LAST_ROTATION_MILLIS, timeMillis).commit()
        }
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
        synchronized(STORE_LOCK) {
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
                .commit()
        }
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
        synchronized(STORE_LOCK) {
            prefs.edit()
                .putString(KEY_FONT_STYLE, fontStyle.name)
                .putBoolean(KEY_AUTO_FONT_STYLE, autoFontStyle)
                .putFloat(KEY_FONT_SCALE, fontScale.coerceIn(0.75f, 1.40f))
                .putString(KEY_TEXT_COLOR, textColor.name)
                .putBoolean(KEY_AUTO_TEXT_COLOR, autoTextColor)
                .putString(KEY_CONTRAST_BACKING, contrastBacking.name)
                .putString(KEY_VERTICAL_ALIGNMENT, verticalAlignment.name)
                .putLong(KEY_REVISION, System.currentTimeMillis())
                .commit()
        }
    }

    fun syncSeenKeys(keys: Collection<String>) {
        if (keys.isEmpty()) return
        synchronized(STORE_LOCK) {
            val current = getSeenCombinationKeys()
            val merged = current.toMutableSet().apply {
                addAll(keys.filter { it.isNotBlank() })
            }
            if (merged.size != current.size) {
                prefs.edit().putStringSet(KEY_SEEN_COMBINATIONS, merged).commit()
            }
        }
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
        synchronized(STORE_LOCK) {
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
    }

    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun readShownBitSetLocked(): BitSet {
        val encoded = prefs.getString(KEY_SHOWN_VERSE_BITSET, null)
        val bitSet = if (encoded.isNullOrBlank()) {
            BitSet(FullBibleCatalog.EXPECTED_TOTAL_VERSES)
        } else {
            runCatching {
                val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                BitSet.valueOf(bytes)
            }.getOrElse {
                BitSet(FullBibleCatalog.EXPECTED_TOTAL_VERSES)
            }
        }

        // One-time migration for existing installs: seed shown history from legacy seen_combinations
        // and any saved active verse so verses from previous days are excluded immediately.
        if (!prefs.getBoolean(KEY_SHOWN_HISTORY_MIGRATED, false)) {
            val beforeCard = bitSet.cardinality()
            getSeenCombinationKeys().forEach { comboKey ->
                FullBibleCatalog.resolveCombinationKeyToIndices(appContext, comboKey)
                    .forEach { bitSet.set(it) }
            }
            val currentRef = prefs.getString(KEY_VERSE_REFERENCE, null)
            if (!currentRef.isNullOrBlank()) {
                FullBibleCatalog.resolveReferenceToIndices(appContext, currentRef)
                    .forEach { bitSet.set(it) }
            }
            val editor = prefs.edit().putBoolean(KEY_SHOWN_HISTORY_MIGRATED, true)
            if (bitSet.cardinality() != beforeCard) {
                editor
                    .putString(KEY_SHOWN_VERSE_BITSET, encodeBitSet(bitSet))
                    .putInt(KEY_SHOWN_VERSE_COUNT, bitSet.cardinality())
            }
            editor.commit()
        }
        return bitSet
    }

    private fun encodeBitSet(bitSet: BitSet): String {
        val bytes = bitSet.toByteArray()
        if (bytes.isEmpty()) return ""
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun readShownExtraRefsLocked(): Set<String> {
        return prefs.getStringSet(KEY_SHOWN_EXTRA_REFS, emptySet())?.toSet() ?: emptySet()
    }

    private fun markReferenceIntoHistoryLocked(
        reference: String,
        bitSet: BitSet,
        extraRefs: MutableSet<String>
    ): String {
        val indices = FullBibleCatalog.resolveReferenceToIndices(appContext, reference)
        if (indices.isNotEmpty()) {
            indices.forEach { bitSet.set(it) }
            val firstEntry = FullBibleCatalog.getVerseByIndex(appContext, indices.first())
            return firstEntry?.verseId ?: ""
        }
        val normalized = normalizeExtraRef(reference)
        if (normalized.isNotBlank()) {
            extraRefs.add(normalized)
        }
        return normalized
    }

    private fun normalizeExtraRef(reference: String): String {
        return reference.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9:]+"), " ")
            .trim()
    }

    private fun serializePendingQueue(items: List<PendingBackgroundCycle>): String {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        return array.toString()
    }

    companion object {
        private val STORE_LOCK = Any()

        const val PREFS_NAME = "selah_active_wallpaper_store"
        private const val MAX_PENDING_ARCHIVE_QUEUE = 100

        const val KEY_PAIRING_ID = "pairing_id"
        const val KEY_COMBINATION_KEY = "combination_key"
        const val KEY_ACTIVE_VERSE_ID = "active_verse_id"
        const val KEY_VERSE_REFERENCE = "verse_reference"
        const val KEY_LAST_ROTATION_MILLIS = "last_rotation_millis"
        const val KEY_PENDING_BACKGROUND_CYCLES = "pending_background_cycles"
        const val KEY_LOCAL_ACTIVE_UNSYNCED = "local_active_unsynced"
        const val KEY_SHOWN_VERSE_COUNT = "shown_verse_count"

        private const val KEY_SHOWN_VERSE_BITSET = "shown_verse_bitset_b64"
        private const val KEY_SHOWN_EXTRA_REFS = "shown_extra_refs"
        private const val KEY_LAST_HISTORY_RESET_MILLIS = "last_history_reset_millis"
        private const val KEY_SHOWN_HISTORY_MIGRATED = "shown_history_migrated_v1"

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

        val CYCLE_CHANGE_KEYS: Set<String> = setOf(
            KEY_PAIRING_ID,
            KEY_COMBINATION_KEY,
            KEY_ACTIVE_VERSE_ID,
            KEY_VERSE_REFERENCE,
            KEY_LAST_ROTATION_MILLIS,
            KEY_PENDING_BACKGROUND_CYCLES,
            KEY_LOCAL_ACTIVE_UNSYNCED,
            KEY_SHOWN_VERSE_COUNT
        )
    }
}
