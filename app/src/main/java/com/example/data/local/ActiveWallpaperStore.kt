package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.util.Log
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
import java.text.SimpleDateFormat
import java.util.BitSet
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val TAG = "ActiveWallpaperStore"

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
                sceneId = WallpaperScene.fromRaw(obj.optString("sceneId", "")).name,
                motionStyle = MotionStyle.fromRaw(obj.optString("motionStyle", "")).name,
                paletteId = WallpaperPalette.fromRaw(obj.optString("paletteId", "")).name,
                scheduledDate = obj.optString("scheduledDate", SelahHelpers.todayIsoDate()),
                cycledAtMillis = obj.optLong("cycledAtMillis", System.currentTimeMillis()),
                cycleIntervalName = obj.optString("cycleIntervalName", CycleInterval.DAILY.name)
            )
        }
    }
}

/**
 * Thread-safe, single-source-of-truth durable store for:
 * - Active verse & moving wallpaper snapshot
 * - Persistent `shownVerseIds` and Fisher-Yates shuffled unseen verse deck via [VerseDeckStore]
 * - Cycle deduplication guards preventing double-triggers across alarms, unlocks, and app resume
 * - Durable background archive queue synced to Firestore
 *
 * All read-modify-write operations synchronize on [STORE_LOCK] and flush synchronously via
 * atomic file replacement + [SharedPreferences.Editor.commit].
 */
class ActiveWallpaperStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val deckStore = VerseDeckStore(appContext.filesDir)

    fun saveActivePairing(
        pairing: DailyPairing,
        settings: UserSettings?,
        markRotationNow: Boolean = false,
        unsyncedLocalActive: Boolean = false
    ) {
        synchronized(STORE_LOCK) {
            val catalog = FullBibleCatalog.loadCatalogOrNull(appContext)
            ensureDeckHistoryMigratedLocked(catalog)

            val scheduleLabel = settings?.formattedScheduleBadge() ?: getScheduleLabel()
            val showReflection = settings?.showReflectionOnWallpaper ?: getShowReflection()
            val updatedSeen = getSeenCombinationKeys().toMutableSet().apply {
                if (pairing.combinationKey.isNotBlank()) add(pairing.combinationKey)
            }

            val canonicalIds = resolveReferenceToStorageIdsLocked(pairing.verseReference)
            val newShownCount = deckStore.addShownVerseIds(canonicalIds)
            val activeVerseId = canonicalIds.firstOrNull() ?: ""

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
                .putInt(KEY_SHOWN_VERSE_COUNT, newShownCount)
                .putBoolean(KEY_LOCAL_ACTIVE_UNSYNCED, unsyncedLocalActive)
                .putLong(KEY_REVISION, now)
            if (markRotationNow) {
                val interval = settings?.cycleIntervalEnum ?: getCycleInterval()
                val hour = settings?.rotationHour?.toInt() ?: getRotationHour()
                val minute = settings?.rotationMinute?.toInt() ?: getRotationMinute()
                editor
                    .putLong(KEY_LAST_ROTATION_MILLIS, now)
                    .putString(KEY_LAST_CYCLE_BUCKET, computeCycleBucketKey(interval, hour, minute, now))
                    .putBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, false)
            }
            editor.commit()
        }
    }

    /**
     * Thread-safe pre-check so background alarms can skip duplicate triggers before invoking AI.
     */
    fun shouldSkipBackgroundTrigger(
        interval: CycleInterval,
        cycledAtMillis: Long = System.currentTimeMillis()
    ): Boolean {
        synchronized(STORE_LOCK) {
            val hour = getRotationHour()
            val minute = getRotationMinute()
            val bucketKey = computeCycleBucketKey(interval, hour, minute, cycledAtMillis)
            val lastRotationMs = prefs.getLong(KEY_LAST_ROTATION_MILLIS, 0L)
            val lastBucket = prefs.getString(KEY_LAST_CYCLE_BUCKET, "") ?: ""
            return isDuplicateTriggerLocked(interval, bucketKey, lastBucket, lastRotationMs, cycledAtMillis)
        }
    }

    /**
     * Synchronous offline Quiet Hours check used by [DailyRotationReceiver], [SelahWallpaperService],
     * [SelahWidgetProvider], and [SelahViewModel].
     */
    fun isCurrentlyInQuietHours(nowMillis: Long = System.currentTimeMillis()): Boolean {
        return QuietHoursPolicy.isWithinQuietHoursAt(
            enabled = isQuietHoursEnabled(),
            startMinutes = getQuietHoursStartMinutes(),
            endMinutes = getQuietHoursEndMinutes(),
            timeMillis = nowMillis
        )
    }

    fun isQuietHoursEnabled(): Boolean =
        prefs.getBoolean(KEY_QUIET_HOURS_ENABLED, QuietHoursPolicy.DEFAULT_ENABLED)

    fun getQuietHoursStartMinutes(): Int = QuietHoursPolicy.clampMinutes(
        prefs.getInt(KEY_QUIET_HOURS_START_MINUTES, QuietHoursPolicy.DEFAULT_START_MINUTES)
    )

    fun getQuietHoursEndMinutes(): Int = QuietHoursPolicy.clampMinutes(
        prefs.getInt(KEY_QUIET_HOURS_END_MINUTES, QuietHoursPolicy.DEFAULT_END_MINUTES)
    )

    fun hasMissedCycleDuringQuietHours(): Boolean =
        prefs.getBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, false)

    fun markMissedCycleDuringQuietHours() {
        synchronized(STORE_LOCK) {
            if (!prefs.getBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, false)) {
                prefs.edit()
                    .putBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, true)
                    .commit()
            }
        }
    }

    fun clearMissedCycleDuringQuietHours() {
        synchronized(STORE_LOCK) {
            if (prefs.getBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, false)) {
                prefs.edit()
                    .putBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, false)
                    .commit()
            }
        }
    }

    fun saveQuietHoursConfig(
        enabled: Boolean,
        startMinutes: Int,
        endMinutes: Int
    ) {
        synchronized(STORE_LOCK) {
            prefs.edit()
                .putBoolean(KEY_QUIET_HOURS_ENABLED, enabled)
                .putInt(KEY_QUIET_HOURS_START_MINUTES, QuietHoursPolicy.clampMinutes(startMinutes))
                .putInt(KEY_QUIET_HOURS_END_MINUTES, QuietHoursPolicy.clampMinutes(endMinutes))
                .putLong(KEY_REVISION, System.currentTimeMillis())
                .commit()
        }
    }

    /**
     * Returns the number of manual AI refresh taps ("Save & Craft" / manual refresh) used on the
     * current local calendar day. Resets automatically at local midnight when the date rolls over.
     * Automatic scheduled alarms and screen-unlock cycles never increment this counter.
     */
    fun getManualAiRefreshCountToday(nowMillis: Long = System.currentTimeMillis()): Int {
        synchronized(STORE_LOCK) {
            val today = ManualAiQuotaPolicy.localCalendarDateKey(nowMillis)
            val storedDate = prefs.getString(KEY_MANUAL_AI_REFRESH_DATE, null)
            val storedCount = prefs.getInt(KEY_MANUAL_AI_REFRESH_COUNT, 0)
            return ManualAiQuotaPolicy.effectiveUsedCount(storedDate, storedCount, today)
        }
    }

    fun isManualAiCapReachedToday(nowMillis: Long = System.currentTimeMillis()): Boolean {
        synchronized(STORE_LOCK) {
            val today = ManualAiQuotaPolicy.localCalendarDateKey(nowMillis)
            val storedDate = prefs.getString(KEY_MANUAL_AI_REFRESH_DATE, null)
            val storedCount = prefs.getInt(KEY_MANUAL_AI_REFRESH_COUNT, 0)
            return ManualAiQuotaPolicy.isCapReached(storedDate, storedCount, today)
        }
    }

    /**
     * Records 1 manual AI refresh tap for the current local calendar day using synchronous `.commit()`.
     * Automatically resets the counter to `1` if the stored date is from a previous day.
     */
    fun recordManualAiRefreshUsed(nowMillis: Long = System.currentTimeMillis()): Int {
        synchronized(STORE_LOCK) {
            val today = ManualAiQuotaPolicy.localCalendarDateKey(nowMillis)
            val storedDate = prefs.getString(KEY_MANUAL_AI_REFRESH_DATE, null)
            val storedCount = prefs.getInt(KEY_MANUAL_AI_REFRESH_COUNT, 0)
            val (nextDate, nextCount) = ManualAiQuotaPolicy.nextStateAfterManualAiUse(
                storedDate = storedDate,
                storedCount = storedCount,
                todayDate = today
            )
            prefs.edit()
                .putString(KEY_MANUAL_AI_REFRESH_DATE, nextDate)
                .putInt(KEY_MANUAL_AI_REFRESH_COUNT, nextCount)
                .commit()
            return nextCount
        }
    }

    /**
     * Atomically commits a Gemini-crafted Tailor-prioritized pairing created during a background
     * scheduled alarm into `shownVerseIds`, active wallpaper storage, dedup guard, and the
     * Firestore archive queue.
     *
     * Returns `null` (without touching active state) if the trigger was already handled OR if the
     * AI-chosen verse was already displayed (caller should then fall back to the Tailor-scored
     * shuffle-bag deck so repeats are impossible).
     */
    fun commitAiBackgroundPairing(
        pairing: DailyPairing,
        interval: CycleInterval,
        cycledAtMillis: Long = System.currentTimeMillis()
    ): ActiveWallpaperSnapshot? {
        synchronized(STORE_LOCK) {
            // Defense-in-depth Quiet Hours gate: never burn a verse or archive entry during Quiet Hours
            if (isCurrentlyInQuietHours(cycledAtMillis)) {
                prefs.edit().putBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, true).commit()
                Log.d(TAG, "Deferring AI background commit during Quiet Hours")
                return null
            }

            val catalog = FullBibleCatalog.loadCatalogOrNull(appContext)
            ensureDeckHistoryMigratedLocked(catalog)

            val hour = getRotationHour()
            val minute = getRotationMinute()
            val bucketKey = computeCycleBucketKey(interval, hour, minute, cycledAtMillis)
            val lastRotationMs = prefs.getLong(KEY_LAST_ROTATION_MILLIS, 0L)
            val lastBucket = prefs.getString(KEY_LAST_CYCLE_BUCKET, "") ?: ""

            if (isDuplicateTriggerLocked(interval, bucketKey, lastBucket, lastRotationMs, cycledAtMillis)) {
                Log.d(TAG, "Skipping duplicate AI background cycle commit for $bucketKey")
                return null
            }

            val candidateIds = resolveReferenceToStorageIdsLocked(pairing.verseReference)
            if (candidateIds.isEmpty()) return null

            val activeId = prefs.getString(KEY_ACTIVE_VERSE_ID, "") ?: ""
            val shown = deckStore.readShownVerseIds()
            if ((activeId.isNotBlank() && activeId in candidateIds) || candidateIds.any { it in shown }) {
                Log.w(TAG, "Rejecting AI background verse '${pairing.verseReference}' — already in shownVerseIds")
                return null
            }

            val newShownCount = deckStore.addShownVerseIds(candidateIds)
            val primaryVerseId = candidateIds.first()
            val updatedSeen = getSeenCombinationKeys().toMutableSet().apply {
                if (pairing.combinationKey.isNotBlank()) add(pairing.combinationKey)
            }
            val localId = pairing.id.ifBlank { "bg_ai_${cycledAtMillis}" }
            val scheduledDate = pairing.scheduledDate.ifBlank { formatIsoDate(cycledAtMillis) }

            val pendingEntry = PendingBackgroundCycle(
                localId = localId,
                combinationKey = pairing.combinationKey,
                verseReference = pairing.verseReference,
                verseText = pairing.verseText,
                translation = pairing.translation,
                tailoredNote = pairing.tailoredNote,
                contextSummary = pairing.contextSummary,
                sceneId = pairing.sceneId,
                motionStyle = pairing.motionStyle,
                paletteId = pairing.paletteId,
                scheduledDate = scheduledDate,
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

            prefs.edit()
                .putString(KEY_PAIRING_ID, localId)
                .putString(KEY_COMBINATION_KEY, pairing.combinationKey)
                .putString(KEY_ACTIVE_VERSE_ID, primaryVerseId)
                .putString(KEY_VERSE_REFERENCE, pairing.verseReference)
                .putString(KEY_VERSE_TEXT, pairing.verseText)
                .putString(KEY_TRANSLATION, pairing.translation)
                .putString(KEY_TAILORED_NOTE, pairing.tailoredNote)
                .putString(KEY_CONTEXT_SUMMARY, pairing.contextSummary)
                .putString(KEY_SCENE_ID, pairing.sceneId)
                .putString(KEY_MOTION_STYLE, pairing.motionStyle)
                .putString(KEY_PALETTE_ID, pairing.paletteId)
                .putBoolean(KEY_SHOW_REFLECTION, getShowReflection())
                .putString(KEY_SCHEDULE_LABEL, getScheduleLabel())
                .putString(KEY_SCHEDULED_DATE, scheduledDate)
                .putStringSet(KEY_SEEN_COMBINATIONS, updatedSeen)
                .putInt(KEY_SHOWN_VERSE_COUNT, newShownCount)
                .putString(KEY_PENDING_BACKGROUND_CYCLES, serializePendingQueue(boundedQueue))
                .putBoolean(KEY_LOCAL_ACTIVE_UNSYNCED, true)
                .putBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, false)
                .putString(KEY_LAST_CYCLE_BUCKET, bucketKey)
                .putLong(KEY_LAST_ROTATION_MILLIS, cycledAtMillis)
                .putLong(KEY_REVISION, cycledAtMillis)
                .commit()

            return getActiveSnapshotLocked()
        }
    }

    /**
     * Atomically pops the next guaranteed unseen verse from the persisted 31,102-verse shuffle-bag
     * deck (prioritizing verses matched to the user's [tailorProfile] inputs!), pairs it with a
     * freshly randomized moving wallpaper, updates `shownVerseIds` and the archive queue, and
     * commits synchronously BEFORE returning.
     *
     * Returns `null` (without touching active state) if:
     * 1. Current local time is within Quiet Hours (marks `missedCycleDuringQuietHours = true` without burning a verse).
     * 2. The complete 31,102-verse Bible dataset could not be loaded (zero Genesis 1:1 fallback).
     * 3. This interval/slot was already cycled (deduplicates double-triggered alarms/unlocks/resume).
     */
    fun executeAtomicBackgroundCycle(
        interval: CycleInterval,
        cycleContextPrefix: String,
        cycledAtMillis: Long = System.currentTimeMillis(),
        tailorProfile: TailorProfile? = null
    ): ActiveWallpaperSnapshot? {
        synchronized(STORE_LOCK) {
            // 0. Quiet Hours gate BEFORE touching VerseDeckStore, shownVerseIds, wallpaper, or Archive
            if (isCurrentlyInQuietHours(cycledAtMillis)) {
                prefs.edit().putBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, true).commit()
                Log.d(TAG, "Skipping background cycle during Quiet Hours; flagged missedCycleDuringQuietHours=true")
                return null
            }

            // 1. Require the complete 31,102-verse Bible dataset to be loaded—never fall back to index 0
            val catalog = FullBibleCatalog.loadCatalogOrNull(appContext)
            if (catalog == null) {
                Log.e(TAG, "Aborting background cycle: complete 66-book Bible dataset unavailable.")
                return null
            }

            // 2. Deduplicate double-triggered cycles for the same interval/window
            val hour = getRotationHour()
            val minute = getRotationMinute()
            val bucketKey = computeCycleBucketKey(interval, hour, minute, cycledAtMillis)
            val lastRotationMs = prefs.getLong(KEY_LAST_ROTATION_MILLIS, 0L)
            val lastBucket = prefs.getString(KEY_LAST_CYCLE_BUCKET, "") ?: ""

            if (isDuplicateTriggerLocked(interval, bucketKey, lastBucket, lastRotationMs, cycledAtMillis)) {
                Log.d(TAG, "Skipping duplicate background cycle trigger for $bucketKey (elapsed=${cycledAtMillis - lastRotationMs}ms)")
                return null
            }

            // 3. Ensure all legacy/prior-day history is merged into the single-source-of-truth shownVerseIds
            ensureDeckHistoryMigratedLocked(catalog)

            val hasPrevious = hasSavedPairing()
            val previous = if (hasPrevious) getActiveSnapshotLocked() else null
            val currentActiveVerseId = if (hasPrevious) {
                prefs.getString(KEY_ACTIVE_VERSE_ID, null)?.takeIf { it.isNotBlank() }
                    ?: previous?.verseReference?.let { resolveReferenceToStorageIdsLocked(it).firstOrNull() }
            } else {
                null
            }

            val extraExcluded = LinkedHashSet<String>()
            if (previous != null) {
                extraExcluded.addAll(resolveReferenceToStorageIdsLocked(previous.verseReference))
            }
            getPendingBackgroundCycles().forEach { pending ->
                extraExcluded.addAll(resolveReferenceToStorageIdsLocked(pending.verseReference))
            }

            val effectiveProfile = tailorProfile ?: getCachedTailorProfile()

            // 4. Pop next Tailor-prioritized unseen verse from the persisted shuffle-bag deck & persist shownVerseIds
            val popped = deckStore.popNextTailoredUnseenVerse(
                catalog = catalog,
                tailorProfile = effectiveProfile,
                currentActiveVerseId = currentActiveVerseId,
                extraExcludedIds = extraExcluded
            )

            val snapshot = OfflineRotationVault.buildSnapshotForDeckVerse(
                verse = popped.entry,
                seenCombinationKeys = getSeenCombinationKeys(),
                scheduleLabel = getScheduleLabel(),
                showReflection = getShowReflection(),
                previousScene = previous?.scene,
                previousMotion = previous?.motion,
                previousPalette = previous?.palette,
                cycleContextPrefix = cycleContextPrefix,
                cycledAtMillis = cycledAtMillis,
                tailorProfile = effectiveProfile,
                matchedTailorLabel = popped.matchedTailorLabel
            )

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

            // 5. Commit active wallpaper, verse, shown count, dedup bucket & archive queue synchronously
            val editor = prefs.edit()
                .putString(KEY_PAIRING_ID, pendingEntry.localId)
                .putString(KEY_COMBINATION_KEY, snapshot.combinationKey)
                .putString(KEY_ACTIVE_VERSE_ID, popped.entry.verseId)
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
                .putInt(KEY_SHOWN_VERSE_COUNT, popped.shownCount)
                .putString(KEY_PENDING_BACKGROUND_CYCLES, serializePendingQueue(boundedQueue))
                .putBoolean(KEY_LOCAL_ACTIVE_UNSYNCED, true)
                .putBoolean(KEY_MISSED_CYCLE_DURING_QUIET_HOURS, false)
                .putString(KEY_LAST_CYCLE_BUCKET, bucketKey)
                .putLong(KEY_LAST_ROTATION_MILLIS, cycledAtMillis)
                .putLong(KEY_REVISION, cycledAtMillis)
            if (popped.historyWasReset) {
                editor.putLong(KEY_LAST_HISTORY_RESET_MILLIS, cycledAtMillis)
            }
            editor.commit()

            return getActiveSnapshotLocked()
        }
    }

    /**
     * Pops the next Tailor-prioritized guaranteed unseen verse from the shared shuffle-bag deck
     * for foreground use (when AI crafting still suggests an already-shown verse after retry).
     * Returns `null` if the complete Bible dataset cannot be loaded.
     */
    fun popNextUnseenDeckVerseForForeground(
        tailorProfile: TailorProfile = getCachedTailorProfile()
    ): Pair<BibleVerseEntry, String?>? {
        synchronized(STORE_LOCK) {
            val catalog = FullBibleCatalog.loadCatalogOrNull(appContext) ?: return null
            ensureDeckHistoryMigratedLocked(catalog)
            val currentActiveVerseId = if (hasSavedPairing()) {
                prefs.getString(KEY_ACTIVE_VERSE_ID, null)?.takeIf { it.isNotBlank() }
                    ?: prefs.getString(KEY_VERSE_REFERENCE, null)?.let {
                        resolveReferenceToStorageIdsLocked(it).firstOrNull()
                    }
            } else {
                null
            }
            val popped = deckStore.popNextTailoredUnseenVerse(
                catalog = catalog,
                tailorProfile = tailorProfile,
                currentActiveVerseId = currentActiveVerseId
            )
            val editor = prefs.edit().putInt(KEY_SHOWN_VERSE_COUNT, popped.shownCount)
            if (popped.historyWasReset) {
                editor.putLong(KEY_LAST_HISTORY_RESET_MILLIS, System.currentTimeMillis())
            }
            editor.commit()
            return popped.entry to popped.matchedTailorLabel
        }
    }

    /**
     * Non-destructively peeks upcoming unseen verse references from the persisted shuffle-bag deck
     * (prioritizing verses matched to [tailorProfile]!) to steer AI crafting toward fresh,
     * personally relevant scriptures across all 66 books.
     */
    fun peekUpcomingUnseenReferences(
        count: Int = 8,
        tailorProfile: TailorProfile = getCachedTailorProfile()
    ): List<String> {
        synchronized(STORE_LOCK) {
            val catalog = FullBibleCatalog.loadCatalogOrNull(appContext) ?: return emptyList()
            ensureDeckHistoryMigratedLocked(catalog)
            return deckStore.peekUpcomingUnseenReferences(catalog, count, tailorProfile)
        }
    }

    /**
     * Returns up to [limit] most recently shown human-readable Bible references from the
     * single-source-of-truth `shownVerseIds` file so both foreground and background AI prompts
     * avoid repeating verses already displayed on previous days or background cycles.
     */
    fun getRecentShownReferences(limit: Int = 120): Set<String> {
        synchronized(STORE_LOCK) {
            val catalog = FullBibleCatalog.loadCatalogOrNull(appContext)
            ensureDeckHistoryMigratedLocked(catalog)
            val shownList = deckStore.readShownVerseIds().toList()
            if (shownList.isEmpty()) return emptySet()
            val recentIds = if (shownList.size > limit) shownList.takeLast(limit) else shownList
            val refs = LinkedHashSet<String>(recentIds.size)
            for (id in recentIds.asReversed()) {
                if (id.startsWith("ref:")) {
                    refs.add(id.removePrefix("ref:"))
                } else if (catalog != null) {
                    val idx = catalog.indexByVerseId[id]
                    if (idx != null) {
                        refs.add(catalog.verses[idx].reference)
                    }
                }
            }
            prefs.getString(KEY_VERSE_REFERENCE, null)?.takeIf { it.isNotBlank() }?.let { refs.add(it) }
            return refs
        }
    }

    /**
     * Thread-safe check used by foreground bootstrap/resume to verify whether an interval is
     * genuinely overdue and has NOT already been handled by a background alarm or prior craft.
     */
    fun isIntervalDueForAutoCraft(
        settings: UserSettings,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        synchronized(STORE_LOCK) {
            if (!settings.autoRotateEnabled) return false
            if (hasPendingBackgroundCycles() || hasUnsyncedLocalActive()) return false

            // Never auto-craft during Quiet Hours (manual user button presses still work normally)
            val inQuietHours = QuietHoursPolicy.isWithinQuietHoursAt(
                enabled = settings.quietHoursEnabled,
                startMinutes = settings.quietHoursStartClamped,
                endMinutes = settings.quietHoursEndClamped,
                timeMillis = nowMillis
            )
            if (inQuietHours) return false

            val interval = settings.cycleIntervalEnum
            val hour = settings.rotationHour.toInt()
            val minute = settings.rotationMinute.toInt()
            val bucketKey = computeCycleBucketKey(interval, hour, minute, nowMillis)
            val lastBucket = prefs.getString(KEY_LAST_CYCLE_BUCKET, "") ?: ""
            val lastRotationMs = prefs.getLong(KEY_LAST_ROTATION_MILLIS, 0L)

            // Morning wake-up catch-up if a cycle was paused during Quiet Hours (respecting cooldown guard)
            if (hasMissedCycleDuringQuietHours()) {
                return !isDuplicateTriggerLocked(interval, bucketKey, lastBucket, lastRotationMs, nowMillis)
            }

            return when (interval) {
                CycleInterval.DAILY -> {
                    val today = formatIsoDate(nowMillis)
                    val localDate = prefs.getString(KEY_SCHEDULED_DATE, "") ?: ""
                    if (lastBucket == bucketKey || settings.lastRotationDate == today || localDate == today) {
                        false
                    } else {
                        isPastScheduledTime(hour, minute, nowMillis)
                    }
                }
                CycleInterval.ON_UNLOCK -> false
                else -> {
                    val intervalMs = interval.intervalMillis ?: return false
                    lastRotationMs > 0L && (nowMillis - lastRotationMs) >= intervalMs
                }
            }
        }
    }

    /**
     * Synchronizes all previously displayed verses from the user's cloud/local Archive into the
     * persistent single-source-of-truth `shownVerseIds` file so verses from prior days are strictly
     * excluded until every verse in the 66-book Bible has been displayed.
     */
    fun syncShownVersesFromArchive(pairings: Collection<DailyPairing>) {
        if (pairings.isEmpty()) return
        synchronized(STORE_LOCK) {
            val catalog = FullBibleCatalog.loadCatalogOrNull(appContext)
            ensureDeckHistoryMigratedLocked(catalog)

            val resetCutoffMs = prefs.getLong(KEY_LAST_HISTORY_RESET_MILLIS, 0L)
            val idsToAdd = LinkedHashSet<String>()
            for (pairing in pairings) {
                val createdMs = pairing.createdAt?.toDate()?.time
                if (resetCutoffMs > 0L && createdMs != null && createdMs < resetCutoffMs) {
                    continue
                }
                if (pairing.verseReference.isNotBlank()) {
                    idsToAdd.addAll(resolveReferenceToStorageIdsLocked(pairing.verseReference))
                }
            }
            if (idsToAdd.isNotEmpty()) {
                val newCount = deckStore.addShownVerseIds(idsToAdd)
                if (newCount != prefs.getInt(KEY_SHOWN_VERSE_COUNT, -1)) {
                    prefs.edit().putInt(KEY_SHOWN_VERSE_COUNT, newCount).commit()
                }
            }
        }
    }

    /**
     * Checks whether any verse in [reference] (single verse or range) is already in `shownVerseIds`
     * OR matches the currently active verse.
     */
    fun isReferenceAlreadyShown(reference: String): Boolean {
        synchronized(STORE_LOCK) {
            val catalog = FullBibleCatalog.loadCatalogOrNull(appContext)
            ensureDeckHistoryMigratedLocked(catalog)
            val candidateIds = resolveReferenceToStorageIdsLocked(reference)
            if (candidateIds.isEmpty()) return false
            val activeId = prefs.getString(KEY_ACTIVE_VERSE_ID, "") ?: ""
            if (activeId.isNotBlank() && activeId in candidateIds) return true
            val shown = deckStore.readShownVerseIds()
            return candidateIds.any { it in shown }
        }
    }

    fun getShownVerseCount(): Int {
        synchronized(STORE_LOCK) {
            val stored = prefs.getInt(KEY_SHOWN_VERSE_COUNT, -1)
            if (stored >= 0) return stored
            val count = deckStore.getShownCount()
            prefs.edit().putInt(KEY_SHOWN_VERSE_COUNT, count).commit()
            return count
        }
    }

    fun getActiveVerseId(): String = prefs.getString(KEY_ACTIVE_VERSE_ID, "") ?: ""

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
        challenges: String = getCachedChallenges(),
        plans: String = getCachedPlans(),
        recentInteractions: String = getCachedRecentInteractions(),
        calendarContextEnabled: Boolean = isCalendarContextEnabled(),
        fontStyle: VerseFontStyle,
        autoFontStyle: Boolean,
        fontScale: Float,
        textColor: VerseTextColor,
        autoTextColor: Boolean,
        contrastBacking: ContrastBackingStyle,
        verticalAlignment: VerseVerticalAlignment,
        quietHoursEnabled: Boolean = isQuietHoursEnabled(),
        quietHoursStartMinutes: Int = getQuietHoursStartMinutes(),
        quietHoursEndMinutes: Int = getQuietHoursEndMinutes()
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
                .putString(KEY_CACHED_CHALLENGES, challenges)
                .putString(KEY_CACHED_PLANS, plans)
                .putString(KEY_CACHED_RECENT_INTERACTIONS, recentInteractions)
                .putBoolean(KEY_CACHED_CALENDAR_ENABLED, calendarContextEnabled)
                .putString(KEY_FONT_STYLE, fontStyle.name)
                .putBoolean(KEY_AUTO_FONT_STYLE, autoFontStyle)
                .putFloat(KEY_FONT_SCALE, fontScale.coerceIn(0.75f, 1.40f))
                .putString(KEY_TEXT_COLOR, textColor.name)
                .putBoolean(KEY_AUTO_TEXT_COLOR, autoTextColor)
                .putString(KEY_CONTRAST_BACKING, contrastBacking.name)
                .putString(KEY_VERTICAL_ALIGNMENT, verticalAlignment.name)
                .putBoolean(KEY_QUIET_HOURS_ENABLED, quietHoursEnabled)
                .putInt(KEY_QUIET_HOURS_START_MINUTES, QuietHoursPolicy.clampMinutes(quietHoursStartMinutes))
                .putInt(KEY_QUIET_HOURS_END_MINUTES, QuietHoursPolicy.clampMinutes(quietHoursEndMinutes))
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
    fun getCachedChallenges(): String = prefs.getString(KEY_CACHED_CHALLENGES, "") ?: ""
    fun getCachedPlans(): String = prefs.getString(KEY_CACHED_PLANS, "") ?: ""
    fun getCachedRecentInteractions(): String = prefs.getString(KEY_CACHED_RECENT_INTERACTIONS, "") ?: ""
    fun isCalendarContextEnabled(): Boolean = prefs.getBoolean(KEY_CACHED_CALENDAR_ENABLED, false)

    fun getCachedTailorProfile(calendarSignals: List<String> = emptyList()): TailorProfile = TailorProfile(
        feelings = getCachedFeelings().toList(),
        challenges = getCachedChallenges(),
        plans = getCachedPlans(),
        interests = getCachedInterests().toList(),
        recentInteractions = getCachedRecentInteractions(),
        calendarSignals = calendarSignals,
        translation = getPreferredTranslation(),
        calendarContextEnabled = isCalendarContextEnabled()
    )

    fun getFontStyle(): VerseFontStyle = VerseFontStyle.fromRaw(prefs.getString(KEY_FONT_STYLE, null))
    fun isAutoFontStyle(): Boolean = prefs.getBoolean(KEY_AUTO_FONT_STYLE, true)
    fun getFontScale(): Float = prefs.getFloat(KEY_FONT_SCALE, 1.0f).coerceIn(0.75f, 1.40f)
    fun getTextColor(): VerseTextColor = VerseTextColor.fromRaw(prefs.getString(KEY_TEXT_COLOR, null))
    fun isAutoTextColor(): Boolean = prefs.getBoolean(KEY_AUTO_TEXT_COLOR, true)
    fun getContrastBacking(): ContrastBackingStyle = ContrastBackingStyle.fromRaw(prefs.getString(KEY_CONTRAST_BACKING, null))
    fun getVerticalAlignment(): VerseVerticalAlignment = VerseVerticalAlignment.fromRaw(prefs.getString(KEY_VERTICAL_ALIGNMENT, null))

    /**
     * Returns the persisted active snapshot, or `null` if no verse has been saved yet.
     */
    fun getActiveSnapshotOrNull(): ActiveWallpaperSnapshot? {
        synchronized(STORE_LOCK) {
            return if (hasSavedPairing()) getActiveSnapshotLocked() else null
        }
    }

    /**
     * Returns the persisted active snapshot, or an empty neutral canvas placeholder (never
     * committing Genesis 1:1 or any index-0 verse into history) strictly for initial uninitialized
     * surface rendering before the user's first verse is loaded.
     */
    fun getActiveSnapshot(): ActiveWallpaperSnapshot {
        synchronized(STORE_LOCK) {
            return getActiveSnapshotLocked()
        }
    }

    private fun getActiveSnapshotLocked(): ActiveWallpaperSnapshot {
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
                pairingId = "",
                combinationKey = "",
                verseReference = "",
                verseText = "",
                translation = getPreferredTranslation(),
                tailoredNote = "",
                contextSummary = "Preparing Scripture",
                scene = WallpaperScene.GOLDEN_VALLEY,
                motion = MotionStyle.GOLDEN_MOTES,
                palette = WallpaperPalette.DAWN_GOLD,
                showReflection = false,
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

    /**
     * One-time migration from legacy SharedPreferences BitSet / seen_combinations / active verse
     * into the single-source-of-truth `rheme_shown_verse_ids.txt` file.
     */
    private fun ensureDeckHistoryMigratedLocked(catalog: FullBibleCatalog.LoadedCatalog?) {
        if (prefs.getBoolean(KEY_DECK_MIGRATED_V2, false)) return
        val migratedIds = LinkedHashSet<String>()

        // 1. Migrate any bits previously stored in the legacy Base64 BitSet
        val legacyB64 = prefs.getString(KEY_LEGACY_SHOWN_BITSET, null)
        if (!legacyB64.isNullOrBlank() && catalog != null) {
            runCatching {
                val bitSet = BitSet.valueOf(Base64.decode(legacyB64, Base64.NO_WRAP))
                var bit = bitSet.nextSetBit(0)
                while (bit in catalog.verses.indices) {
                    migratedIds.add(catalog.verses[bit].verseId)
                    bit = bitSet.nextSetBit(bit + 1)
                }
            }
        }

        // 2. Migrate any legacy extra refs
        prefs.getStringSet(KEY_LEGACY_SHOWN_EXTRA_REFS, emptySet())?.forEach { ref ->
            val trimmed = ref.trim()
            if (trimmed.isNotEmpty()) migratedIds.add("ref:$trimmed")
        }

        // 3. Migrate all legacy seen_combinations keys (includes verses from prior app versions)
        getSeenCombinationKeys().forEach { comboKey ->
            migratedIds.addAll(FullBibleCatalog.resolveCombinationKeyToCanonicalIds(appContext, comboKey))
        }

        // 4. Migrate current active verse & any pending background cycles (e.g., previous Genesis 1:1)
        val currentRef = prefs.getString(KEY_VERSE_REFERENCE, null)
        if (!currentRef.isNullOrBlank()) {
            migratedIds.addAll(resolveReferenceToStorageIdsLocked(currentRef))
        }
        getPendingBackgroundCycles().forEach { pending ->
            migratedIds.addAll(resolveReferenceToStorageIdsLocked(pending.verseReference))
        }

        val finalCount = deckStore.addShownVerseIds(migratedIds)
        prefs.edit()
            .putBoolean(KEY_DECK_MIGRATED_V2, true)
            .putInt(KEY_SHOWN_VERSE_COUNT, finalCount)
            .commit()
    }

    private fun resolveReferenceToStorageIdsLocked(reference: String): Set<String> {
        val canonical = FullBibleCatalog.resolveReferenceToCanonicalIds(appContext, reference)
        if (canonical.isNotEmpty()) return canonical
        val normalized = reference.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9:]+"), " ")
            .trim()
        return if (normalized.isNotEmpty()) setOf("ref:$normalized") else emptySet()
    }

    private fun isDuplicateTriggerLocked(
        interval: CycleInterval,
        bucketKey: String,
        lastBucket: String,
        lastRotationMs: Long,
        nowMillis: Long
    ): Boolean {
        if (lastRotationMs <= 0L) return false
        val elapsedMs = nowMillis - lastRotationMs
        if (elapsedMs < 0L) return false
        return when (interval) {
            CycleInterval.DAILY -> lastBucket == bucketKey
            CycleInterval.ON_UNLOCK -> elapsedMs < UNLOCK_MIN_COOLDOWN_MS
            else -> {
                val intervalMs = interval.intervalMillis ?: return false
                // Guard against duplicate alarm deliveries or alarm+resume race within the same interval
                val minCooldownMs = (intervalMs * 80L) / 100L
                elapsedMs < minCooldownMs || (lastBucket == bucketKey && elapsedMs < intervalMs)
            }
        }
    }

    private fun computeCycleBucketKey(
        interval: CycleInterval,
        hour: Int,
        minute: Int,
        timeMillis: Long
    ): String {
        return when (interval) {
            CycleInterval.DAILY -> {
                val date = formatIsoDate(timeMillis)
                String.format(Locale.US, "DAILY_%s_%02d:%02d", date, hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            }
            CycleInterval.ON_UNLOCK -> "ON_UNLOCK_${timeMillis / UNLOCK_MIN_COOLDOWN_MS}"
            else -> {
                val intervalMs = interval.intervalMillis ?: (60L * 60L * 1000L)
                "${interval.name}_${timeMillis / intervalMs}"
            }
        }
    }

    private fun formatIsoDate(timeMillis: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timeMillis))
    }

    private fun isPastScheduledTime(hour: Int, minute: Int, nowMillis: Long): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val scheduledMinutes = hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)
        return nowMinutes >= scheduledMinutes
    }

    private fun serializePendingQueue(items: List<PendingBackgroundCycle>): String {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        return array.toString()
    }

    companion object {
        private val STORE_LOCK = Any()
        private const val UNLOCK_MIN_COOLDOWN_MS = 3_000L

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

        private const val KEY_LAST_CYCLE_BUCKET = "last_cycle_bucket_key"
        private const val KEY_LAST_HISTORY_RESET_MILLIS = "last_history_reset_millis"
        private const val KEY_DECK_MIGRATED_V2 = "shown_deck_migrated_v2"
        private const val KEY_LEGACY_SHOWN_BITSET = "shown_verse_bitset_b64"
        private const val KEY_LEGACY_SHOWN_EXTRA_REFS = "shown_extra_refs"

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
        private const val KEY_CACHED_CHALLENGES = "cached_challenges"
        private const val KEY_CACHED_PLANS = "cached_plans"
        private const val KEY_CACHED_RECENT_INTERACTIONS = "cached_recent_interactions"
        private const val KEY_CACHED_CALENDAR_ENABLED = "cached_calendar_enabled"
        private const val KEY_FONT_STYLE = "font_style"
        private const val KEY_AUTO_FONT_STYLE = "auto_font_style"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_TEXT_COLOR = "text_color"
        private const val KEY_AUTO_TEXT_COLOR = "auto_text_color"
        private const val KEY_CONTRAST_BACKING = "contrast_backing"
        private const val KEY_VERTICAL_ALIGNMENT = "vertical_alignment"
        private const val KEY_QUIET_HOURS_ENABLED = "quiet_hours_enabled"
        private const val KEY_QUIET_HOURS_START_MINUTES = "quiet_hours_start_minutes"
        private const val KEY_QUIET_HOURS_END_MINUTES = "quiet_hours_end_minutes"
        private const val KEY_MISSED_CYCLE_DURING_QUIET_HOURS = "missed_cycle_during_quiet_hours"
        private const val KEY_MANUAL_AI_REFRESH_DATE = "manual_ai_refresh_date"
        private const val KEY_MANUAL_AI_REFRESH_COUNT = "manual_ai_refresh_count"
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
