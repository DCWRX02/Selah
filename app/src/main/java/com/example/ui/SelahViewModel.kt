package com.example.ui

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.SelahAiService
import com.example.data.firebase.SelahFirestoreRepository
import com.example.data.local.ActiveWallpaperStore
import com.example.data.local.CalendarContextReader
import com.example.data.local.FullBibleCatalog
import com.example.data.local.ManualAiQuotaPolicy
import com.example.data.local.PendingBackgroundCycle
import com.example.data.local.QuietHoursPolicy
import com.example.data.local.TailorContextMatcher
import com.example.data.local.TailorProfile
import com.example.data.local.UpcomingCalendarSignal
import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.BibleTranslation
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
import com.example.scheduler.BackgroundCycleArchiver
import com.example.scheduler.DailyRotationScheduler
import com.example.scheduler.OfflineRotationVault
import com.example.widget.SelahWidgetProvider
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

private const val TAG = "SelahViewModel"

sealed interface StreamState<out T> {
    data object Loading : StreamState<Nothing>
    data class Success<T>(val data: T) : StreamState<T>
    data class Error(val message: String) : StreamState<Nothing>
}

data class SelahUiState(
    val settings: UserSettings = UserSettings(),
    val pairings: List<DailyPairing> = emptyList(),
    val activePairing: DailyPairing? = null,
    val isLoadingInitial: Boolean = true,
    val isCrafting: Boolean = false,
    val isSavingSettings: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val upcomingCalendar: List<UpcomingCalendarSignal> = emptyList(),
    val hasCalendarPermission: Boolean = false,
    val isCloudSynced: Boolean = false,
    val shownVerseCount: Int = 0,
    val totalBibleVerses: Int = FullBibleCatalog.EXPECTED_TOTAL_VERSES
)

class SelahViewModel(
    private val repository: SelahFirestoreRepository,
    private val aiService: SelahAiService,
    private val localStore: ActiveWallpaperStore,
    private val appContext: Context,
    private val currentUserId: String,
    private val defaultDisplayName: String
) : ViewModel() {

    private val _transientState = MutableStateFlow(TransientUiState())
    private val transientState = _transientState.asStateFlow()

    private val _localCycleState = MutableStateFlow(readLocalCycleState())
    private val localCycleState = _localCycleState.asStateFlow()

    private var hasTriggeredInitialBootstrap = false
    private var lastMirroredConfigSignature: MirroredConfigSignature? = null
    private var lastScheduledSignature: ScheduleSignature? = null

    private val storeChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in ActiveWallpaperStore.CYCLE_CHANGE_KEYS) {
            _localCycleState.value = readLocalCycleState()
            if (localStore.hasPendingBackgroundCycles()) {
                syncPendingBackgroundCycles()
            }
        }
    }

    private val settingsStream: StateFlow<StreamState<UserSettings?>> =
        repository.observeUserSettings(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing settings", rootError)
                emit(null)
                _transientState.update {
                    it.copy(errorMessage = rootError.localizedMessage ?: "Failed to load settings.")
                }
            }
            .combine(MutableStateFlow(Unit)) { settings, _ ->
                StreamState.Success(settings) as StreamState<UserSettings?>
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = StreamState.Loading
            )

    private val pairingsStream: StateFlow<StreamState<List<DailyPairing>>> =
        repository.observeDailyPairings(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing pairings", rootError)
                _transientState.update {
                    it.copy(errorMessage = rootError.localizedMessage ?: "Failed to load verse archive.")
                }
                emit(emptyList())
            }
            .combine(MutableStateFlow(Unit)) { list, _ ->
                StreamState.Success(list) as StreamState<List<DailyPairing>>
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = StreamState.Loading
            )

    private fun localFallbackSettings(): UserSettings = UserSettings(
        userId = currentUserId,
        displayName = defaultDisplayName,
        rotationHour = localStore.getRotationHour().toLong(),
        rotationMinute = localStore.getRotationMinute().toLong(),
        translation = localStore.getPreferredTranslation(),
        currentFeelings = localStore.getCachedFeelings().toList(),
        challenges = localStore.getCachedChallenges(),
        plans = localStore.getCachedPlans(),
        interests = localStore.getCachedInterests().toList(),
        recentInteractions = localStore.getCachedRecentInteractions(),
        calendarContextEnabled = localStore.isCalendarContextEnabled(),
        autoRotateEnabled = localStore.isAutoRotateEnabled(),
        showReflectionOnWallpaper = localStore.getShowReflection(),
        cycleInterval = localStore.getCycleInterval().name,
        fontStyle = localStore.getFontStyle().name,
        autoFontStyle = localStore.isAutoFontStyle(),
        fontScale = localStore.getFontScale().toDouble(),
        textColorId = localStore.getTextColor().name,
        autoTextColor = localStore.isAutoTextColor(),
        contrastBacking = localStore.getContrastBacking().name,
        verticalAlignment = localStore.getVerticalAlignment().name,
        quietHoursEnabled = localStore.isQuietHoursEnabled(),
        quietHoursStartMinutes = localStore.getQuietHoursStartMinutes().toLong(),
        quietHoursEndMinutes = localStore.getQuietHoursEndMinutes().toLong()
    )

    private fun readLocalCycleState(): LocalCycleState = LocalCycleState(
        snapshot = localStore.getActiveSnapshot(),
        hasSavedPairing = localStore.hasSavedPairing(),
        pendingCycles = localStore.getPendingBackgroundCycles(),
        hasUnsyncedLocalActive = localStore.hasUnsyncedLocalActive(),
        lastRotationMillis = localStore.getLastRotationMillis(),
        revision = localStore.getRevision(),
        shownVerseCount = localStore.getShownVerseCount()
    )

    private fun ActiveWallpaperSnapshot.toLocalDailyPairing(): DailyPairing = DailyPairing(
        id = pairingId.ifBlank { "local_active" },
        userId = currentUserId,
        combinationKey = combinationKey,
        verseReference = verseReference,
        verseText = verseText,
        translation = translation,
        tailoredNote = tailoredNote,
        contextSummary = contextSummary,
        sceneId = scene.name,
        motionStyle = motion.name,
        paletteId = palette.name,
        favorite = false,
        active = true,
        scheduledDate = scheduledDate
    )

    val uiState: StateFlow<SelahUiState> = combine(
        settingsStream,
        pairingsStream,
        localCycleState,
        transientState
    ) { settingsRes, pairingsRes, localState, transient ->
        val loading = settingsRes is StreamState.Loading || pairingsRes is StreamState.Loading
        val settings = (settingsRes as? StreamState.Success)?.data ?: localFallbackSettings()
        val firestorePairings = (pairingsRes as? StreamState.Success)?.data ?: emptyList()

        // Merge any un-archived background cycles ahead of Firestore pairings so both Today
        // and Archive immediately reflect what the background alarm / unlock cycle set.
        val firestoreKeys = firestorePairings.mapTo(HashSet(firestorePairings.size)) { it.combinationKey }
        val unarchivedPending = localState.pendingCycles
            .filter { it.combinationKey !in firestoreKeys }
            .reversed() // newest first
            .mapIndexed { idx, pending -> pending.toDailyPairing(currentUserId, active = idx == 0) }

        val mergedPairings: List<DailyPairing>
        val active: DailyPairing?

        when {
            unarchivedPending.isNotEmpty() -> {
                mergedPairings = unarchivedPending + firestorePairings.map { it.copy(active = false) }
                active = unarchivedPending.first()
            }
            localState.hasUnsyncedLocalActive && localState.hasSavedPairing -> {
                val matched = firestorePairings.firstOrNull {
                    it.combinationKey == localState.snapshot.combinationKey
                }
                if (matched != null) {
                    mergedPairings = firestorePairings.map {
                        it.copy(active = it.combinationKey == matched.combinationKey)
                    }
                    active = matched.copy(active = true)
                } else {
                    val localActive = localState.snapshot.toLocalDailyPairing()
                    mergedPairings = listOf(localActive) + firestorePairings.map { it.copy(active = false) }
                    active = localActive
                }
            }
            loading && localState.hasSavedPairing -> {
                val localActive = localState.snapshot.toLocalDailyPairing()
                mergedPairings = listOf(localActive)
                active = localActive
            }
            else -> {
                // If persistent storage already matches a known archived pairing and is newer than
                // an older cached Firestore active flag, prefer the pairing matching local storage.
                val firestoreActive = firestorePairings.firstOrNull { it.active } ?: firestorePairings.firstOrNull()
                val localMatched = if (localState.hasSavedPairing) {
                    firestorePairings.firstOrNull { it.combinationKey == localState.snapshot.combinationKey }
                } else {
                    null
                }
                val remoteUpdatedMs = firestoreActive?.updatedAt?.toDate()?.time ?: 0L
                val localIsNewerThanRemote = localState.hasSavedPairing &&
                    localState.snapshot.combinationKey.isNotBlank() &&
                    localState.snapshot.combinationKey != firestoreActive?.combinationKey &&
                    localState.lastRotationMillis > remoteUpdatedMs

                when {
                    localIsNewerThanRemote && localMatched != null -> {
                        mergedPairings = firestorePairings.map {
                            it.copy(active = it.combinationKey == localMatched.combinationKey)
                        }
                        active = localMatched.copy(active = true)
                    }
                    localIsNewerThanRemote -> {
                        val localActive = localState.snapshot.toLocalDailyPairing()
                        mergedPairings = listOf(localActive) + firestorePairings.map { it.copy(active = false) }
                        active = localActive
                    }
                    else -> {
                        mergedPairings = firestorePairings
                        active = firestoreActive
                    }
                }
            }
        }

        SelahUiState(
            settings = settings,
            pairings = mergedPairings,
            activePairing = active,
            isLoadingInitial = loading && !localState.hasSavedPairing,
            isCrafting = transient.isCrafting,
            isSavingSettings = transient.isSavingSettings,
            errorMessage = transient.errorMessage,
            statusMessage = transient.statusMessage,
            upcomingCalendar = transient.upcomingCalendar,
            hasCalendarPermission = transient.hasCalendarPermission,
            isCloudSynced = !loading,
            shownVerseCount = localState.shownVerseCount,
            totalBibleVerses = FullBibleCatalog.EXPECTED_TOTAL_VERSES
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = SelahUiState(
            settings = localFallbackSettings(),
            activePairing = if (localStore.hasSavedPairing()) {
                localStore.getActiveSnapshot().toLocalDailyPairing()
            } else {
                null
            },
            isLoadingInitial = !localStore.hasSavedPairing(),
            shownVerseCount = localStore.getShownVerseCount(),
            totalBibleVerses = FullBibleCatalog.EXPECTED_TOTAL_VERSES
        )
    )

    init {
        localStore.registerChangeListener(storeChangeListener)
        refreshCalendarSignals()
        bootstrapUserSession()
        syncPendingBackgroundCycles()
        observeMirrorSync()
    }

    override fun onCleared() {
        localStore.unregisterChangeListener(storeChangeListener)
        super.onCleared()
    }

    /**
     * Called whenever the Activity enters ON_RESUME / foreground.
     * Re-reads the active verse & wallpaper from durable storage (so any background alarm or
     * unlock cycle is immediately reflected in the UI) and flushes any pending cycles to Firestore.
     */
    fun onForegroundResume() {
        _localCycleState.value = readLocalCycleState()
        refreshCalendarSignals()
        syncPendingBackgroundCycles()
        SelahWidgetProvider.refreshAllWidgets(appContext)

        // Morning wake-up catch-up if user opens Rheme right after Quiet Hours ended
        val current = uiState.value
        if (current.isCloudSynced &&
            !current.isCrafting &&
            localStore.hasMissedCycleDuringQuietHours() &&
            localStore.isIntervalDueForAutoCraft(current.settings)
        ) {
            craftNewTailoredPairing(markAsDailyRotation = true, isManualRefresh = false)
        }
    }

    private fun syncPendingBackgroundCycles() {
        if (!localStore.hasPendingBackgroundCycles()) return
        viewModelScope.launch {
            BackgroundCycleArchiver.syncPendingCyclesToFirestore(appContext)
            _localCycleState.value = readLocalCycleState()
        }
    }

    private fun bootstrapUserSession() {
        viewModelScope.launch {
            val result = repository.ensureUserSettingsExists(currentUserId, defaultDisplayName)
            result.onFailure { err ->
                _transientState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Unable to initialize your profile.")
                }
            }
        }
    }

    private fun observeMirrorSync() {
        viewModelScope.launch {
            uiState.collect { state ->
                if (state.isLoadingInitial || !state.isCloudSynced) return@collect

                val settings = state.settings

                // 1. Mirror schedule, cycling interval, full Tailor inputs & typography config only when changed
                val configSig = MirroredConfigSignature(
                    hour = settings.rotationHour.toInt(),
                    minute = settings.rotationMinute.toInt(),
                    autoRotateEnabled = settings.autoRotateEnabled,
                    cycleInterval = settings.cycleIntervalEnum,
                    translation = settings.translation,
                    showReflection = settings.showReflectionOnWallpaper,
                    feelings = settings.currentFeelings,
                    interests = settings.interests,
                    challenges = settings.challenges,
                    plans = settings.plans,
                    recentInteractions = settings.recentInteractions,
                    calendarContextEnabled = settings.calendarContextEnabled,
                    fontStyle = settings.fontStyleEnum,
                    autoFontStyle = settings.autoFontStyle,
                    fontScale = settings.fontScaleClamped,
                    textColor = settings.textColorEnum,
                    autoTextColor = settings.autoTextColor,
                    contrastBacking = settings.contrastBackingEnum,
                    verticalAlignment = settings.verticalAlignmentEnum,
                    quietHoursEnabled = settings.quietHoursEnabled,
                    quietHoursStartMinutes = settings.quietHoursStartClamped,
                    quietHoursEndMinutes = settings.quietHoursEndClamped
                )
                if (configSig != lastMirroredConfigSignature) {
                    lastMirroredConfigSignature = configSig
                    localStore.saveScheduleConfig(
                        hour = configSig.hour,
                        minute = configSig.minute,
                        autoRotateEnabled = configSig.autoRotateEnabled,
                        cycleInterval = configSig.cycleInterval,
                        translation = configSig.translation,
                        showReflection = configSig.showReflection,
                        feelings = configSig.feelings,
                        interests = configSig.interests,
                        challenges = configSig.challenges,
                        plans = configSig.plans,
                        recentInteractions = configSig.recentInteractions,
                        calendarContextEnabled = configSig.calendarContextEnabled,
                        fontStyle = configSig.fontStyle,
                        autoFontStyle = configSig.autoFontStyle,
                        fontScale = configSig.fontScale,
                        textColor = configSig.textColor,
                        autoTextColor = configSig.autoTextColor,
                        contrastBacking = configSig.contrastBacking,
                        verticalAlignment = configSig.verticalAlignment,
                        quietHoursEnabled = configSig.quietHoursEnabled,
                        quietHoursStartMinutes = configSig.quietHoursStartMinutes,
                        quietHoursEndMinutes = configSig.quietHoursEndMinutes
                    )
                    SelahWidgetProvider.refreshAllWidgets(appContext)
                }

                localStore.syncSeenKeys(state.pairings.map { it.combinationKey })
                val prevShownCount = localStore.getShownVerseCount()
                localStore.syncShownVersesFromArchive(state.pairings)
                if (localStore.getShownVerseCount() != prevShownCount) {
                    _localCycleState.value = readLocalCycleState()
                }

                // 2. Schedule next alarm only when schedule parameters or last rotation timestamp change
                //    so opening the app never resets an in-progress 1h/3h/6h/12h countdown.
                val lastRotationMs = localStore.getLastRotationMillis()
                val schedSig = ScheduleSignature(
                    hour = settings.rotationHour.toInt(),
                    minute = settings.rotationMinute.toInt(),
                    enabled = settings.autoRotateEnabled,
                    cycleInterval = settings.cycleIntervalEnum,
                    lastRotationMillis = lastRotationMs,
                    quietHoursEnabled = settings.quietHoursEnabled,
                    quietHoursStartMinutes = settings.quietHoursStartClamped,
                    quietHoursEndMinutes = settings.quietHoursEndClamped
                )
                if (schedSig != lastScheduledSignature) {
                    lastScheduledSignature = schedSig
                    DailyRotationScheduler.scheduleRotation(
                        context = appContext,
                        hourOfDay = schedSig.hour,
                        minute = schedSig.minute,
                        enabled = schedSig.enabled,
                        cycleInterval = schedSig.cycleInterval,
                        lastRotationMillis = schedSig.lastRotationMillis,
                        quietHoursEnabled = schedSig.quietHoursEnabled,
                        quietHoursStartMinutes = schedSig.quietHoursStartMinutes,
                        quietHoursEndMinutes = schedSig.quietHoursEndMinutes,
                        hasMissedCycleDuringQuietHours = localStore.hasMissedCycleDuringQuietHours()
                    )
                }

                // 3. Flush any pending background cycles to Firestore before considering remote hydration
                if (localStore.hasPendingBackgroundCycles()) {
                    syncPendingBackgroundCycles()
                } else if (!localStore.hasUnsyncedLocalActive()) {
                    // Hydrate local wallpaper ONLY on fresh install / empty local store OR when a
                    // genuinely newer remote pairing arrives from another device. NEVER revert a
                    // live wallpaper that was updated by a recent background cycle.
                    val active = state.activePairing
                    if (active != null && active.id.isNotBlank() && !isLocalPendingId(active.id)) {
                        val localSnapshot = localStore.getActiveSnapshot()
                        val remoteUpdatedMs = active.updatedAt?.toDate()?.time ?: 0L
                        val shouldHydrateLocal = !localStore.hasSavedPairing() || (
                            active.combinationKey != localSnapshot.combinationKey &&
                                active.id != localStore.getActivePairingId() &&
                                remoteUpdatedMs > lastRotationMs
                            )
                        if (shouldHydrateLocal) {
                            localStore.saveActivePairing(
                                pairing = active,
                                settings = settings,
                                markRotationNow = lastRotationMs == 0L
                            )
                            SelahWidgetProvider.refreshAllWidgets(appContext)
                        }
                    }
                }

                // 4. Trigger initial craft or overdue scheduled craft once per session — guarded by
                //    localStore.isIntervalDueForAutoCraft so alarm + app resume can NEVER double-trigger
                //    for the same interval or overwrite a recent background cycle.
                if (!hasTriggeredInitialBootstrap && !state.isCrafting) {
                    val hasPendingBackground = localStore.hasPendingBackgroundCycles() ||
                        localStore.hasUnsyncedLocalActive()

                    val shouldAutoCraft = when {
                        hasPendingBackground -> false
                        state.pairings.isEmpty() && !localStore.hasSavedPairing() -> true
                        else -> localStore.isIntervalDueForAutoCraft(settings)
                    }
                    hasTriggeredInitialBootstrap = true
                    if (shouldAutoCraft) {
                        craftNewTailoredPairing(markAsDailyRotation = true, isManualRefresh = false)
                    }
                }
            }
        }
    }

    private fun isLocalPendingId(id: String): Boolean {
        return id.startsWith("auto_") || id.startsWith("bg_") || id.startsWith("pending_") || id == "local_active"
    }

    private fun isPastScheduledTimeToday(hour: Int, minute: Int): Boolean {
        val now = Calendar.getInstance()
        val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val scheduledMinutes = hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)
        return nowMinutes >= scheduledMinutes
    }

    fun refreshCalendarSignals() {
        val granted = CalendarContextReader.hasCalendarPermission(appContext)
        val events = if (granted) CalendarContextReader.readUpcomingEvents(appContext) else emptyList()
        _transientState.update {
            it.copy(
                hasCalendarPermission = granted,
                upcomingCalendar = events
            )
        }
    }

    fun clearMessages() {
        _transientState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    private fun buildOnDeviceTailoredPairing(
        tailorProfile: TailorProfile,
        settings: UserSettings,
        seenKeys: Set<String>,
        previousScene: WallpaperScene?,
        previousMotion: MotionStyle?,
        previousPalette: WallpaperPalette?
    ): DailyPairing {
        val (entry, matchedLabel) = localStore.popNextUnseenDeckVerseForForeground(tailorProfile)
            ?: throw IllegalStateException("Full Bible dataset unavailable; refusing to repeat verse.")
        val snapshot = OfflineRotationVault.buildSnapshotForDeckVerse(
            verse = entry,
            seenCombinationKeys = seenKeys,
            scheduleLabel = settings.formattedScheduleBadge(),
            showReflection = settings.showReflectionOnWallpaper,
            previousScene = previousScene,
            previousMotion = previousMotion,
            previousPalette = previousPalette,
            cycleContextPrefix = "Tailored",
            tailorProfile = tailorProfile,
            matchedTailorLabel = matchedLabel
        )
        return DailyPairing(
            userId = currentUserId,
            combinationKey = snapshot.combinationKey,
            verseReference = snapshot.verseReference,
            verseText = snapshot.verseText,
            translation = snapshot.translation,
            tailoredNote = snapshot.tailoredNote,
            contextSummary = snapshot.contextSummary,
            sceneId = snapshot.scene.name,
            motionStyle = snapshot.motion.name,
            paletteId = snapshot.palette.name,
            favorite = false,
            active = true,
            scheduledDate = SelahHelpers.todayIsoDate()
        )
    }

    fun craftNewTailoredPairing(
        markAsDailyRotation: Boolean = false,
        settingsOverride: UserSettings? = null,
        isManualRefresh: Boolean = !markAsDailyRotation
    ) {
        if (_transientState.value.isCrafting) return
        viewModelScope.launch {
            _transientState.update { it.copy(isCrafting = true, errorMessage = null) }
            try {
                // Ensure any pending background cycles are archived first so none are skipped
                if (localStore.hasPendingBackgroundCycles()) {
                    BackgroundCycleArchiver.syncPendingCyclesToFirestore(appContext)
                }

                val state = uiState.value
                val settings = settingsOverride ?: state.settings
                localStore.syncShownVersesFromArchive(state.pairings)

                val calendarSignals = if (settings.calendarContextEnabled && CalendarContextReader.hasCalendarPermission(appContext)) {
                    CalendarContextReader.readUpcomingEvents(appContext)
                } else {
                    emptyList()
                }
                val tailorProfile = TailorProfile(
                    feelings = settings.currentFeelings,
                    challenges = settings.challenges,
                    plans = settings.plans,
                    interests = settings.interests,
                    recentInteractions = settings.recentInteractions,
                    calendarSignals = calendarSignals.map { it.title },
                    translation = settings.translation,
                    calendarContextEnabled = settings.calendarContextEnabled
                )

                val seenKeys = state.pairings.map { it.combinationKey }.toSet() + localStore.getSeenCombinationKeys()
                val seenRefs = buildSet {
                    state.activePairing?.verseReference?.takeIf { it.isNotBlank() }?.let { add(it) }
                    state.pairings.forEach { if (it.verseReference.isNotBlank()) add(it.verseReference) }
                    addAll(localStore.getRecentShownReferences(limit = 120))
                }

                val manualAiCapHit = isManualRefresh && localStore.isManualAiCapReachedToday()
                var usedOnDeviceAiFallback = false
                var crafted: DailyPairing

                if (manualAiCapHit) {
                    // Daily 10-verse manual AI cap reached: skip Gemini API and deliver a fresh,
                    // non-repeating Tailor-scored verse directly from the bundled 66-book Bible deck.
                    crafted = buildOnDeviceTailoredPairing(
                        tailorProfile = tailorProfile,
                        settings = settings,
                        seenKeys = seenKeys,
                        previousScene = state.activePairing?.scene,
                        previousMotion = state.activePairing?.motion,
                        previousPalette = state.activePairing?.palette
                    )
                } else {
                    var aiCrafted: DailyPairing? = null
                    try {
                        var candidate = aiService.craftTailoredPairing(
                            userId = currentUserId,
                            settings = settings,
                            upcomingCalendar = calendarSignals,
                            seenCombinationKeys = seenKeys,
                            seenReferences = seenRefs,
                            previousScene = state.activePairing?.scene,
                            previousMotion = state.activePairing?.motion,
                            previousPalette = state.activePairing?.palette
                        )

                        // Strict non-repeating enforcement against the single-source-of-truth shownVerseIds
                        // and persisted shuffle-bag deck: if AI returns any previously shown or current verse,
                        // retry once with Tailor-matched guaranteed unseen candidates from the 66-book deck,
                        // then pop a Tailor-prioritized unseen verse from the deck so duplicates are impossible.
                        if (localStore.isReferenceAlreadyShown(candidate.verseReference)) {
                            val unseenCandidates = localStore.peekUpcomingUnseenReferences(
                                count = 10,
                                tailorProfile = tailorProfile
                            )
                            candidate = aiService.craftTailoredPairing(
                                userId = currentUserId,
                                settings = settings,
                                upcomingCalendar = calendarSignals,
                                seenCombinationKeys = seenKeys,
                                seenReferences = seenRefs + candidate.verseReference,
                                previousScene = state.activePairing?.scene,
                                previousMotion = state.activePairing?.motion,
                                previousPalette = state.activePairing?.palette,
                                suggestedUnseenReferences = unseenCandidates
                            )
                        }
                        if (localStore.isReferenceAlreadyShown(candidate.verseReference)) {
                            val (entry, matchedLabel) = localStore.popNextUnseenDeckVerseForForeground(tailorProfile)
                                ?: throw IllegalStateException("Full Bible dataset unavailable; refusing to repeat verse.")
                            val uniqueKey = SelahHelpers.buildCombinationKey(
                                entry.reference,
                                candidate.scene,
                                candidate.motion,
                                candidate.palette
                            )
                            val note = if (tailorProfile.hasSignals()) {
                                TailorContextMatcher.buildTailoredReflectionNote(entry, tailorProfile, matchedLabel)
                            } else {
                                FullBibleCatalog.buildReflectionNote(entry)
                            }
                            val summary = if (tailorProfile.hasSignals()) {
                                TailorContextMatcher.buildTailoredContextSummary(
                                    cycleContextPrefix = "Tailored",
                                    timeLabel = "",
                                    profile = tailorProfile,
                                    matchedLabel = matchedLabel,
                                    bookName = entry.bookName
                                )
                            } else {
                                "Fresh Scripture · ${entry.bookName}"
                            }
                            candidate = candidate.copy(
                                combinationKey = if (uniqueKey in seenKeys) "${uniqueKey}_${System.currentTimeMillis() % 100000}" else uniqueKey,
                                verseReference = entry.reference,
                                verseText = entry.text,
                                translation = "KJV",
                                tailoredNote = note,
                                contextSummary = summary
                            )
                        }
                        aiCrafted = candidate
                        if (isManualRefresh) {
                            localStore.recordManualAiRefreshUsed()
                        }
                    } catch (e: CancellationException) {
                        if (e is TimeoutCancellationException) {
                            Log.w(TAG, "AI verse crafting timed out after retry; falling back to on-device Tailor deck", e)
                        } else {
                            throw e
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "AI verse crafting unavailable; falling back to on-device Tailor deck", e)
                    }

                    if (aiCrafted != null) {
                        crafted = aiCrafted
                    } else {
                        usedOnDeviceAiFallback = true
                        crafted = buildOnDeviceTailoredPairing(
                            tailorProfile = tailorProfile,
                            settings = settings,
                            seenKeys = seenKeys,
                            previousScene = state.activePairing?.scene,
                            previousMotion = state.activePairing?.motion,
                            previousPalette = state.activePairing?.palette
                        )
                    }
                }

                val activeIds = state.pairings
                    .filter { it.active && it.id.isNotBlank() && !isLocalPendingId(it.id) }
                    .map { it.id }
                val saveResult = repository.saveNewActivePairing(
                    userId = currentUserId,
                    pairing = crafted,
                    currentlyActiveIds = activeIds
                )

                saveResult.onSuccess { saved ->
                    localStore.saveActivePairing(saved, settings, markRotationNow = true)
                    _localCycleState.value = readLocalCycleState()
                    SelahWidgetProvider.refreshAllWidgets(appContext)

                    if (markAsDailyRotation) {
                        repository.updateUserSettings(
                            userId = currentUserId,
                            displayName = settings.displayName.ifBlank { defaultDisplayName },
                            rotationHour = settings.rotationHour.toInt(),
                            rotationMinute = settings.rotationMinute.toInt(),
                            translation = BibleTranslation.fromRaw(settings.translation),
                            currentFeelings = settings.currentFeelings,
                            challenges = settings.challenges,
                            plans = settings.plans,
                            interests = settings.interests,
                            recentInteractions = settings.recentInteractions,
                            calendarContextEnabled = settings.calendarContextEnabled,
                            autoRotateEnabled = settings.autoRotateEnabled,
                            showReflectionOnWallpaper = settings.showReflectionOnWallpaper,
                            lastRotationDate = SelahHelpers.todayIsoDate(),
                            cycleInterval = settings.cycleIntervalEnum,
                            fontStyle = settings.fontStyleEnum,
                            autoFontStyle = settings.autoFontStyle,
                            fontScale = settings.fontScale,
                            textColor = settings.textColorEnum,
                            autoTextColor = settings.autoTextColor,
                            contrastBacking = settings.contrastBackingEnum,
                            verticalAlignment = settings.verticalAlignmentEnum,
                            quietHoursEnabled = settings.quietHoursEnabled,
                            quietHoursStartMinutes = settings.quietHoursStartClamped,
                            quietHoursEndMinutes = settings.quietHoursEndClamped
                        )
                    }
                    val statusText = when {
                        manualAiCapHit ->
                            "You've reached today's ${ManualAiQuotaPolicy.DAILY_MANUAL_AI_LIMIT}-verse AI crafting limit. Using offline Tailor matching until tomorrow · ${saved.verseReference}"
                        usedOnDeviceAiFallback ->
                            "New offline Tailor pairing ready: ${saved.verseReference}"
                        else ->
                            "New pairing ready: ${saved.verseReference}"
                    }
                    _transientState.update {
                        it.copy(
                            isCrafting = false,
                            statusMessage = statusText
                        )
                    }
                }.onFailure { err ->
                    _transientState.update {
                        it.copy(
                            isCrafting = false,
                            errorMessage = err.localizedMessage ?: "Failed to save your new pairing."
                        )
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI verse crafting timed out", e)
                _transientState.update {
                    it.copy(
                        isCrafting = false,
                        errorMessage = "Crafting timed out. Please check your connection and try again."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI verse crafting failed", e)
                _transientState.update {
                    it.copy(
                        isCrafting = false,
                        errorMessage = e.localizedMessage ?: "Unable to craft a tailored verse right now."
                    )
                }
            }
        }
    }

    /**
     * Applies customized moving wallpaper visuals (scene, motion, palette — enforcing uniqueness)
     * together with typography, color, contrast backing, and vertical alignment settings.
     */
    fun saveCanvasAndTypography(
        scene: WallpaperScene,
        motion: MotionStyle,
        palette: WallpaperPalette,
        fontStyle: VerseFontStyle,
        autoFontStyle: Boolean,
        fontScale: Float,
        textColor: VerseTextColor,
        autoTextColor: Boolean,
        contrastBacking: ContrastBackingStyle,
        verticalAlignment: VerseVerticalAlignment
    ) {
        val current = uiState.value.activePairing ?: return
        val clampedScale = fontScale.coerceIn(0.75f, 1.40f)
        val newKey = SelahHelpers.buildCombinationKey(current.verseReference, scene, motion, palette)
        val seenKeys = uiState.value.pairings.map { it.combinationKey }.toSet()
        val canvasChanged = newKey != current.combinationKey

        if (canvasChanged && newKey in seenKeys) {
            _transientState.update {
                it.copy(errorMessage = "That verse and wallpaper combination has already been used—pick another style so every pairing stays unique.")
            }
            return
        }

        viewModelScope.launch {
            localStore.saveTypographyConfig(
                fontStyle = fontStyle,
                autoFontStyle = autoFontStyle,
                fontScale = clampedScale,
                textColor = textColor,
                autoTextColor = autoTextColor,
                contrastBacking = contrastBacking,
                verticalAlignment = verticalAlignment
            )

            val updatedPairing = if (canvasChanged) {
                current.copy(
                    id = "",
                    combinationKey = newKey,
                    sceneId = scene.name,
                    motionStyle = motion.name,
                    paletteId = palette.name,
                    active = true,
                    scheduledDate = SelahHelpers.todayIsoDate()
                )
            } else {
                null
            }

            // Always apply immediately to local Live Wallpaper & Widget so local updates never
            // stall or fail if background Firestore sync encounters a network or rules error.
            if (updatedPairing != null) {
                localStore.saveActivePairing(
                    pairing = updatedPairing,
                    settings = uiState.value.settings,
                    markRotationNow = false,
                    unsyncedLocalActive = true
                )
                _localCycleState.value = readLocalCycleState()
            }
            SelahWidgetProvider.refreshAllWidgets(appContext)

            val displayName = uiState.value.settings.displayName.ifBlank { defaultDisplayName }
            val typoRes = repository.updateTypographySettings(
                userId = currentUserId,
                displayName = displayName,
                fontStyle = fontStyle,
                autoFontStyle = autoFontStyle,
                fontScale = clampedScale.toDouble(),
                textColor = textColor,
                autoTextColor = autoTextColor,
                contrastBacking = contrastBacking,
                verticalAlignment = verticalAlignment
            )
            typoRes.onFailure { err ->
                Log.e(
                    TAG,
                    "Firestore sync failed while saving typography settings (font=${fontStyle.name}, color=${textColor.name}): ${err.message}",
                    err
                )
            }

            if (updatedPairing != null) {
                if (localStore.hasPendingBackgroundCycles()) {
                    BackgroundCycleArchiver.syncPendingCyclesToFirestore(appContext)
                }
                val activeIds = uiState.value.pairings
                    .filter { it.active && it.id.isNotBlank() && !isLocalPendingId(it.id) }
                    .map { it.id }
                repository.saveNewActivePairing(currentUserId, updatedPairing, activeIds)
                    .onSuccess { saved ->
                        localStore.saveActivePairing(
                            pairing = saved,
                            settings = uiState.value.settings,
                            markRotationNow = false,
                            unsyncedLocalActive = false
                        )
                        _localCycleState.value = readLocalCycleState()
                        SelahWidgetProvider.refreshAllWidgets(appContext)
                        _transientState.update {
                            it.copy(statusMessage = "Updated canvas & typography on wallpaper & widget.")
                        }
                    }
                    .onFailure { err ->
                        Log.e(
                            TAG,
                            "Firestore sync failed while saving Moving Canvas (scene=${scene.name}, motion=${motion.name}, palette=${palette.name}): ${err.message}",
                            err
                        )
                        _transientState.update {
                            it.copy(statusMessage = "Applied to live wallpaper & widget (cloud archive sync failed — see logs).")
                        }
                    }
            } else {
                typoRes.onSuccess {
                    _transientState.update {
                        it.copy(statusMessage = "Updated typography & layout on live wallpaper.")
                    }
                }.onFailure {
                    _transientState.update {
                        it.copy(statusMessage = "Applied typography to live wallpaper & widget (cloud sync failed).")
                    }
                }
            }
        }
    }

    fun saveQuietHours(
        enabled: Boolean,
        startMinutes: Int,
        endMinutes: Int
    ) {
        val clampedStart = QuietHoursPolicy.clampMinutes(startMinutes)
        val clampedEnd = QuietHoursPolicy.clampMinutes(endMinutes)
        localStore.saveQuietHoursConfig(
            enabled = enabled,
            startMinutes = clampedStart,
            endMinutes = clampedEnd
        )
        SelahWidgetProvider.refreshAllWidgets(appContext)
        viewModelScope.launch {
            val current = uiState.value.settings
            DailyRotationScheduler.scheduleRotation(
                context = appContext,
                hourOfDay = current.rotationHour.toInt(),
                minute = current.rotationMinute.toInt(),
                enabled = current.autoRotateEnabled,
                cycleInterval = current.cycleIntervalEnum,
                lastRotationMillis = localStore.getLastRotationMillis(),
                quietHoursEnabled = enabled,
                quietHoursStartMinutes = clampedStart,
                quietHoursEndMinutes = clampedEnd,
                hasMissedCycleDuringQuietHours = localStore.hasMissedCycleDuringQuietHours()
            )
            repository.updateUserSettings(
                userId = currentUserId,
                displayName = current.displayName.ifBlank { defaultDisplayName },
                rotationHour = current.rotationHour.toInt(),
                rotationMinute = current.rotationMinute.toInt(),
                translation = BibleTranslation.fromRaw(current.translation),
                currentFeelings = current.currentFeelings,
                challenges = current.challenges,
                plans = current.plans,
                interests = current.interests,
                recentInteractions = current.recentInteractions,
                calendarContextEnabled = current.calendarContextEnabled,
                autoRotateEnabled = current.autoRotateEnabled,
                showReflectionOnWallpaper = current.showReflectionOnWallpaper,
                lastRotationDate = current.lastRotationDate,
                cycleInterval = current.cycleIntervalEnum,
                fontStyle = current.fontStyleEnum,
                autoFontStyle = current.autoFontStyle,
                fontScale = current.fontScale,
                textColor = current.textColorEnum,
                autoTextColor = current.autoTextColor,
                contrastBacking = current.contrastBackingEnum,
                verticalAlignment = current.verticalAlignmentEnum,
                quietHoursEnabled = enabled,
                quietHoursStartMinutes = clampedStart,
                quietHoursEndMinutes = clampedEnd
            )
        }
    }

    fun savePersonalContextAndSchedule(
        rotationHour: Int,
        rotationMinute: Int,
        cycleInterval: CycleInterval,
        translation: BibleTranslation,
        currentFeelings: List<String>,
        challenges: String,
        plans: String,
        interests: List<String>,
        recentInteractions: String,
        calendarContextEnabled: Boolean,
        autoRotateEnabled: Boolean,
        showReflectionOnWallpaper: Boolean,
        quietHoursEnabled: Boolean = uiState.value.settings.quietHoursEnabled,
        quietHoursStartMinutes: Int = uiState.value.settings.quietHoursStartClamped,
        quietHoursEndMinutes: Int = uiState.value.settings.quietHoursEndClamped,
        craftImmediately: Boolean = false
    ) {
        viewModelScope.launch {
            _transientState.update { it.copy(isSavingSettings = true, errorMessage = null) }
            val current = uiState.value.settings
            val intervalChanged = current.cycleIntervalEnum != cycleInterval
            val clampedQuietStart = QuietHoursPolicy.clampMinutes(quietHoursStartMinutes)
            val clampedQuietEnd = QuietHoursPolicy.clampMinutes(quietHoursEndMinutes)
            val updatedSettings = current.copy(
                displayName = current.displayName.ifBlank { defaultDisplayName },
                rotationHour = rotationHour.toLong(),
                rotationMinute = rotationMinute.toLong(),
                translation = translation.code,
                currentFeelings = currentFeelings,
                challenges = challenges,
                plans = plans,
                interests = interests,
                recentInteractions = recentInteractions,
                calendarContextEnabled = calendarContextEnabled,
                autoRotateEnabled = autoRotateEnabled,
                showReflectionOnWallpaper = showReflectionOnWallpaper,
                cycleInterval = cycleInterval.name,
                quietHoursEnabled = quietHoursEnabled,
                quietHoursStartMinutes = clampedQuietStart.toLong(),
                quietHoursEndMinutes = clampedQuietEnd.toLong()
            )
            // Immediately persist all Tailor & Quiet Hours settings locally so background alarms
            // and instant crafting use the user's newest preferences right away.
            localStore.saveScheduleConfig(
                hour = rotationHour,
                minute = rotationMinute,
                autoRotateEnabled = autoRotateEnabled,
                cycleInterval = cycleInterval,
                translation = translation.code,
                showReflection = showReflectionOnWallpaper,
                feelings = currentFeelings,
                interests = interests,
                challenges = challenges,
                plans = plans,
                recentInteractions = recentInteractions,
                calendarContextEnabled = calendarContextEnabled,
                fontStyle = current.fontStyleEnum,
                autoFontStyle = current.autoFontStyle,
                fontScale = current.fontScaleClamped,
                textColor = current.textColorEnum,
                autoTextColor = current.autoTextColor,
                contrastBacking = current.contrastBackingEnum,
                verticalAlignment = current.verticalAlignmentEnum,
                quietHoursEnabled = quietHoursEnabled,
                quietHoursStartMinutes = clampedQuietStart,
                quietHoursEndMinutes = clampedQuietEnd
            )
            SelahWidgetProvider.refreshAllWidgets(appContext)
            val res = repository.updateUserSettings(
                userId = currentUserId,
                displayName = updatedSettings.displayName,
                rotationHour = rotationHour,
                rotationMinute = rotationMinute,
                translation = translation,
                currentFeelings = currentFeelings,
                challenges = challenges,
                plans = plans,
                interests = interests,
                recentInteractions = recentInteractions,
                calendarContextEnabled = calendarContextEnabled,
                autoRotateEnabled = autoRotateEnabled,
                showReflectionOnWallpaper = showReflectionOnWallpaper,
                lastRotationDate = current.lastRotationDate,
                cycleInterval = cycleInterval,
                fontStyle = current.fontStyleEnum,
                autoFontStyle = current.autoFontStyle,
                fontScale = current.fontScale,
                textColor = current.textColorEnum,
                autoTextColor = current.autoTextColor,
                contrastBacking = current.contrastBackingEnum,
                verticalAlignment = current.verticalAlignmentEnum,
                quietHoursEnabled = quietHoursEnabled,
                quietHoursStartMinutes = clampedQuietStart,
                quietHoursEndMinutes = clampedQuietEnd
            )
            res.onSuccess {
                if (intervalChanged && cycleInterval.intervalMillis != null) {
                    localStore.markRotationTimestamp(System.currentTimeMillis())
                }
                refreshCalendarSignals()
                _transientState.update {
                    it.copy(
                        isSavingSettings = false,
                        statusMessage = if (craftImmediately) null else "Schedule & personal context saved."
                    )
                }
                if (craftImmediately) {
                    // Pass updatedSettings directly so crafting never races ahead of Firestore's
                    // snapshot listener and is 100% guaranteed to use the freshly entered Tailor inputs.
                    // Manual crafting always works even during Quiet Hours (and counts toward the 10/day AI cap).
                    craftNewTailoredPairing(
                        markAsDailyRotation = false,
                        settingsOverride = updatedSettings,
                        isManualRefresh = true
                    )
                }
            }.onFailure { err ->
                _transientState.update {
                    it.copy(
                        isSavingSettings = false,
                        errorMessage = err.localizedMessage ?: "Failed to save preferences."
                    )
                }
            }
        }
    }

    fun toggleFavorite(pairing: DailyPairing) {
        if (pairing.id.isBlank() || isLocalPendingId(pairing.id)) {
            syncPendingBackgroundCycles()
            return
        }
        viewModelScope.launch {
            repository.toggleFavorite(currentUserId, pairing.id, !pairing.favorite)
                .onFailure { err ->
                    _transientState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Failed to update bookmark.")
                    }
                }
        }
    }

    fun activatePairing(pairing: DailyPairing) {
        if (pairing.id.isBlank() || isLocalPendingId(pairing.id)) {
            syncPendingBackgroundCycles()
            return
        }
        viewModelScope.launch {
            if (localStore.hasPendingBackgroundCycles()) {
                BackgroundCycleArchiver.syncPendingCyclesToFirestore(appContext)
            }
            val syncedPairings = uiState.value.pairings.filter { !isLocalPendingId(it.id) }
            repository.activatePairing(currentUserId, pairing.id, syncedPairings)
                .onSuccess {
                    localStore.saveActivePairing(
                        pairing = pairing.copy(active = true),
                        settings = uiState.value.settings,
                        markRotationNow = true
                    )
                    _localCycleState.value = readLocalCycleState()
                    SelahWidgetProvider.refreshAllWidgets(appContext)
                    _transientState.update {
                        it.copy(statusMessage = "${pairing.verseReference} is now active on wallpaper & widget.")
                    }
                }
                .onFailure { err ->
                    _transientState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Failed to activate pairing.")
                    }
                }
        }
    }

    fun deletePairing(pairing: DailyPairing) {
        if (pairing.id.isBlank() || isLocalPendingId(pairing.id)) {
            syncPendingBackgroundCycles()
            return
        }
        viewModelScope.launch {
            repository.deletePairing(currentUserId, pairing.id)
                .onFailure { err ->
                    _transientState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Failed to delete pairing.")
                    }
                }
        }
    }

    private data class LocalCycleState(
        val snapshot: ActiveWallpaperSnapshot,
        val hasSavedPairing: Boolean,
        val pendingCycles: List<PendingBackgroundCycle>,
        val hasUnsyncedLocalActive: Boolean,
        val lastRotationMillis: Long,
        val revision: Long,
        val shownVerseCount: Int
    )

    private data class MirroredConfigSignature(
        val hour: Int,
        val minute: Int,
        val autoRotateEnabled: Boolean,
        val cycleInterval: CycleInterval,
        val translation: String,
        val showReflection: Boolean,
        val feelings: List<String>,
        val interests: List<String>,
        val challenges: String,
        val plans: String,
        val recentInteractions: String,
        val calendarContextEnabled: Boolean,
        val fontStyle: VerseFontStyle,
        val autoFontStyle: Boolean,
        val fontScale: Float,
        val textColor: VerseTextColor,
        val autoTextColor: Boolean,
        val contrastBacking: ContrastBackingStyle,
        val verticalAlignment: VerseVerticalAlignment,
        val quietHoursEnabled: Boolean,
        val quietHoursStartMinutes: Int,
        val quietHoursEndMinutes: Int
    )

    private data class ScheduleSignature(
        val hour: Int,
        val minute: Int,
        val enabled: Boolean,
        val cycleInterval: CycleInterval,
        val lastRotationMillis: Long,
        val quietHoursEnabled: Boolean,
        val quietHoursStartMinutes: Int,
        val quietHoursEndMinutes: Int
    )

    private data class TransientUiState(
        val isCrafting: Boolean = false,
        val isSavingSettings: Boolean = false,
        val errorMessage: String? = null,
        val statusMessage: String? = null,
        val upcomingCalendar: List<UpcomingCalendarSignal> = emptyList(),
        val hasCalendarPermission: Boolean = false
    )
}
