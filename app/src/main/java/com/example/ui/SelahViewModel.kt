package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.SelahAiService
import com.example.data.firebase.SelahFirestoreRepository
import com.example.data.local.ActiveWallpaperStore
import com.example.data.local.CalendarContextReader
import com.example.data.local.UpcomingCalendarSignal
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
import com.example.scheduler.DailyRotationScheduler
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
    val hasCalendarPermission: Boolean = false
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

    private var hasTriggeredInitialBootstrap = false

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
        autoRotateEnabled = localStore.isAutoRotateEnabled(),
        showReflectionOnWallpaper = localStore.getShowReflection(),
        cycleInterval = localStore.getCycleInterval().name,
        fontStyle = localStore.getFontStyle().name,
        autoFontStyle = localStore.isAutoFontStyle(),
        fontScale = localStore.getFontScale().toDouble(),
        textColorId = localStore.getTextColor().name,
        autoTextColor = localStore.isAutoTextColor(),
        contrastBacking = localStore.getContrastBacking().name,
        verticalAlignment = localStore.getVerticalAlignment().name
    )

    val uiState: StateFlow<SelahUiState> = combine(
        settingsStream,
        pairingsStream,
        transientState
    ) { settingsRes, pairingsRes, transient ->
        val loading = settingsRes is StreamState.Loading || pairingsRes is StreamState.Loading
        val settings = (settingsRes as? StreamState.Success)?.data ?: localFallbackSettings()
        val pairings = (pairingsRes as? StreamState.Success)?.data ?: emptyList()
        val active = pairings.firstOrNull { it.active } ?: pairings.firstOrNull()

        SelahUiState(
            settings = settings,
            pairings = pairings,
            activePairing = active,
            isLoadingInitial = loading,
            isCrafting = transient.isCrafting,
            isSavingSettings = transient.isSavingSettings,
            errorMessage = transient.errorMessage,
            statusMessage = transient.statusMessage,
            upcomingCalendar = transient.upcomingCalendar,
            hasCalendarPermission = transient.hasCalendarPermission
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = SelahUiState(settings = localFallbackSettings())
    )

    init {
        refreshCalendarSignals()
        bootstrapUserSession()
        observeMirrorSync()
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
                if (state.isLoadingInitial) return@collect

                val settings = state.settings
                // Mirror schedule, cycling interval, typography & seen keys for Live Wallpaper, Home Widget, and alarms
                localStore.saveScheduleConfig(
                    hour = settings.rotationHour.toInt(),
                    minute = settings.rotationMinute.toInt(),
                    autoRotateEnabled = settings.autoRotateEnabled,
                    cycleInterval = settings.cycleIntervalEnum,
                    translation = settings.translation,
                    showReflection = settings.showReflectionOnWallpaper,
                    feelings = settings.currentFeelings,
                    interests = settings.interests,
                    fontStyle = settings.fontStyleEnum,
                    autoFontStyle = settings.autoFontStyle,
                    fontScale = settings.fontScaleClamped,
                    textColor = settings.textColorEnum,
                    autoTextColor = settings.autoTextColor,
                    contrastBacking = settings.contrastBackingEnum,
                    verticalAlignment = settings.verticalAlignmentEnum
                )
                localStore.syncSeenKeys(state.pairings.map { it.combinationKey })

                DailyRotationScheduler.scheduleRotation(
                    context = appContext,
                    hourOfDay = settings.rotationHour.toInt(),
                    minute = settings.rotationMinute.toInt(),
                    enabled = settings.autoRotateEnabled,
                    cycleInterval = settings.cycleIntervalEnum
                )

                val active = state.activePairing
                if (active != null) {
                    localStore.saveActivePairing(active, settings)
                    SelahWidgetProvider.refreshAllWidgets(appContext)
                }

                // Trigger initial craft or due scheduled craft once per session
                if (!hasTriggeredInitialBootstrap && !state.isCrafting) {
                    val today = SelahHelpers.todayIsoDate()
                    val interval = settings.cycleIntervalEnum
                    val intervalMs = interval.intervalMillis
                    val elapsedSinceLastMs = System.currentTimeMillis() - localStore.getLastRotationMillis()
                    val shouldAutoCraft = when {
                        state.pairings.isEmpty() -> true
                        !settings.autoRotateEnabled -> false
                        interval == CycleInterval.DAILY ->
                            settings.lastRotationDate != today &&
                                isPastScheduledTimeToday(
                                    settings.rotationHour.toInt(),
                                    settings.rotationMinute.toInt()
                                )
                        intervalMs != null ->
                            localStore.getLastRotationMillis() > 0L && elapsedSinceLastMs >= intervalMs
                        else -> false
                    }
                    hasTriggeredInitialBootstrap = true
                    if (shouldAutoCraft) {
                        craftNewTailoredPairing(markAsDailyRotation = true)
                    }
                }
            }
        }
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

    fun craftNewTailoredPairing(markAsDailyRotation: Boolean = false) {
        if (_transientState.value.isCrafting) return
        viewModelScope.launch {
            _transientState.update { it.copy(isCrafting = true, errorMessage = null) }
            try {
                val state = uiState.value
                val settings = state.settings
                val calendarSignals = if (settings.calendarContextEnabled && CalendarContextReader.hasCalendarPermission(appContext)) {
                    CalendarContextReader.readUpcomingEvents(appContext)
                } else {
                    emptyList()
                }
                val seenKeys = state.pairings.map { it.combinationKey }.toSet() + localStore.getSeenCombinationKeys()
                val seenRefs = state.pairings.map { it.verseReference }.toSet()

                val crafted = aiService.craftTailoredPairing(
                    userId = currentUserId,
                    settings = settings,
                    upcomingCalendar = calendarSignals,
                    seenCombinationKeys = seenKeys,
                    seenReferences = seenRefs,
                    previousScene = state.activePairing?.scene,
                    previousMotion = state.activePairing?.motion,
                    previousPalette = state.activePairing?.palette
                )

                val activeIds = state.pairings.filter { it.active }.map { it.id }
                val saveResult = repository.saveNewActivePairing(
                    userId = currentUserId,
                    pairing = crafted,
                    currentlyActiveIds = activeIds
                )

                saveResult.onSuccess { saved ->
                    localStore.saveActivePairing(saved, settings)
                    localStore.markRotationTimestamp()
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
                            verticalAlignment = settings.verticalAlignmentEnum
                        )
                    }
                    _transientState.update {
                        it.copy(
                            isCrafting = false,
                            statusMessage = "New pairing ready: ${saved.verseReference}"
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

            if (canvasChanged) {
                val activeIds = uiState.value.pairings.filter { it.active }.map { it.id }
                val updatedPairing = current.copy(
                    id = "",
                    combinationKey = newKey,
                    sceneId = scene.name,
                    motionStyle = motion.name,
                    paletteId = palette.name,
                    active = true,
                    scheduledDate = SelahHelpers.todayIsoDate()
                )
                repository.saveNewActivePairing(currentUserId, updatedPairing, activeIds)
                    .onSuccess { saved ->
                        localStore.saveActivePairing(saved, uiState.value.settings)
                        SelahWidgetProvider.refreshAllWidgets(appContext)
                        _transientState.update {
                            it.copy(statusMessage = "Updated canvas & typography on wallpaper & widget.")
                        }
                    }
                    .onFailure { err ->
                        _transientState.update {
                            it.copy(errorMessage = err.localizedMessage ?: "Unable to update wallpaper style.")
                        }
                    }
            } else {
                SelahWidgetProvider.refreshAllWidgets(appContext)
                typoRes.onSuccess {
                    _transientState.update {
                        it.copy(statusMessage = "Updated typography & layout on live wallpaper.")
                    }
                }.onFailure { err ->
                    _transientState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to save text styling.")
                    }
                }
            }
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
        craftImmediately: Boolean = false
    ) {
        viewModelScope.launch {
            _transientState.update { it.copy(isSavingSettings = true, errorMessage = null) }
            val current = uiState.value.settings
            val res = repository.updateUserSettings(
                userId = currentUserId,
                displayName = current.displayName.ifBlank { defaultDisplayName },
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
                verticalAlignment = current.verticalAlignmentEnum
            )
            res.onSuccess {
                refreshCalendarSignals()
                _transientState.update {
                    it.copy(
                        isSavingSettings = false,
                        statusMessage = if (craftImmediately) null else "Schedule & personal context saved."
                    )
                }
                if (craftImmediately) {
                    craftNewTailoredPairing(markAsDailyRotation = false)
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
        if (pairing.id.isBlank()) return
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
        if (pairing.id.isBlank()) return
        viewModelScope.launch {
            repository.activatePairing(currentUserId, pairing.id, uiState.value.pairings)
                .onSuccess {
                    localStore.saveActivePairing(pairing.copy(active = true), uiState.value.settings)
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
        if (pairing.id.isBlank()) return
        viewModelScope.launch {
            repository.deletePairing(currentUserId, pairing.id)
                .onFailure { err ->
                    _transientState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Failed to delete pairing.")
                    }
                }
        }
    }

    private data class TransientUiState(
        val isCrafting: Boolean = false,
        val isSavingSettings: Boolean = false,
        val errorMessage: String? = null,
        val statusMessage: String? = null,
        val upcomingCalendar: List<UpcomingCalendarSignal> = emptyList(),
        val hasCalendarPermission: Boolean = false
    )
}
