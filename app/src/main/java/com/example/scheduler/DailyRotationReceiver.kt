package com.example.scheduler

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.firebase.SelahAiService
import com.example.data.firebase.configureAppCheck
import com.example.data.local.ActiveWallpaperStore
import com.example.data.local.CalendarContextReader
import com.example.data.local.TailorProfile
import com.example.data.local.UpcomingCalendarSignal
import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.CycleInterval
import com.example.data.model.UserSettings
import com.example.widget.SelahWidgetProvider
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "DailyRotationReceiver"

/**
 * Handles scheduled daily and multi-hour wallpaper + verse rotations and restores alarms on boot.
 * Prioritizes the user's Tailor personalization inputs (feelings, challenges, plans, interests,
 * recent interactions, and optional calendar events) by attempting Gemini AI tailoring first when
 * online, and seamlessly falling back to Tailor-scored full-Bible shuffle-bag selection offline—
 * while persisting every cycled verse and archiving it to Firestore in the background.
 */
class DailyRotationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val store = ActiveWallpaperStore(appContext)
        val action = intent.action

        if (action == Intent.ACTION_BOOT_COMPLETED) {
            DailyRotationScheduler.scheduleRotation(
                context = appContext,
                hourOfDay = store.getRotationHour(),
                minute = store.getRotationMinute(),
                enabled = store.isAutoRotateEnabled(),
                cycleInterval = store.getCycleInterval(),
                lastRotationMillis = store.getLastRotationMillis(),
                quietHoursEnabled = store.isQuietHoursEnabled(),
                quietHoursStartMinutes = store.getQuietHoursStartMinutes(),
                quietHoursEndMinutes = store.getQuietHoursEndMinutes(),
                hasMissedCycleDuringQuietHours = store.hasMissedCycleDuringQuietHours()
            )
            SelahWidgetProvider.refreshAllWidgets(appContext)

            if (store.hasPendingBackgroundCycles()) {
                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        withTimeoutOrNull(BACKGROUND_SYNC_TIMEOUT_MS) {
                            BackgroundCycleArchiver.syncPendingCyclesToFirestore(appContext)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            return
        }

        if (action == DailyRotationScheduler.ACTION_DAILY_ROTATION) {
            if (!store.isAutoRotateEnabled()) return
            val interval = store.getCycleInterval()
            if (interval == CycleInterval.ON_UNLOCK) return

            val now = System.currentTimeMillis()

            // 0. Quiet Hours Gate BEFORE any AI call, VerseDeckStore pop, wallpaper update, or Archive write
            if (store.isCurrentlyInQuietHours(now)) {
                store.markMissedCycleDuringQuietHours()
                DailyRotationScheduler.scheduleQuietHoursWakeUp(
                    context = appContext,
                    quietHoursEndMinutes = store.getQuietHoursEndMinutes(),
                    nowMillis = now
                )
                SelahWidgetProvider.refreshAllWidgets(appContext)
                Log.d(TAG, "Quiet Hours active — skipped scheduled rotation and scheduled wake-up catch-up.")
                return
            }

            // Fast deduplication guard BEFORE spending any network/AI resources (respects ActiveWallpaperStore cooldowns)
            if (store.shouldSkipBackgroundTrigger(interval, now)) {
                DailyRotationScheduler.scheduleRotation(
                    context = appContext,
                    hourOfDay = store.getRotationHour(),
                    minute = store.getRotationMinute(),
                    enabled = true,
                    cycleInterval = interval,
                    lastRotationMillis = store.getLastRotationMillis().takeIf { it > 0L } ?: now,
                    quietHoursEnabled = store.isQuietHoursEnabled(),
                    quietHoursStartMinutes = store.getQuietHoursStartMinutes(),
                    quietHoursEndMinutes = store.getQuietHoursEndMinutes(),
                    hasMissedCycleDuringQuietHours = false
                )
                return
            }

            val isMorningCatchUp = store.hasMissedCycleDuringQuietHours()
            val cyclePrefix = when {
                isMorningCatchUp -> "Morning Wake-Up"
                interval == CycleInterval.DAILY -> "Daily Rotation"
                else -> "Auto Cycle (${interval.shortLabel})"
            }

            val pendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    val calendarEvents: List<UpcomingCalendarSignal> =
                        if (store.isCalendarContextEnabled() && CalendarContextReader.hasCalendarPermission(appContext)) {
                            CalendarContextReader.readUpcomingEvents(appContext)
                        } else {
                            emptyList()
                        }
                    val tailorProfile = store.getCachedTailorProfile(
                        calendarSignals = calendarEvents.map { it.title }
                    )

                    // 1. Prioritize Tailor-driven Gemini AI crafting when online so scheduled &
                    //    morning wake-up catch-up cycles match the user's Tailor profile & translation.
                    var nextSnapshot: ActiveWallpaperSnapshot? = tryAiTailoredBackgroundCycle(
                        appContext = appContext,
                        store = store,
                        interval = interval,
                        tailorProfile = tailorProfile,
                        calendarEvents = calendarEvents,
                        cycledAtMillis = now
                    )

                    // 2. Seamless offline / timeout fallback: Tailor-scored selection from the
                    //    persisted 31,102-verse shuffle-bag deck (also atomically clears missedCycleDuringQuietHours).
                    if (nextSnapshot == null) {
                        nextSnapshot = store.executeAtomicBackgroundCycle(
                            interval = interval,
                            cycleContextPrefix = cyclePrefix,
                            cycledAtMillis = now,
                            tailorProfile = tailorProfile
                        )
                    }

                    if (nextSnapshot == null) {
                        DailyRotationScheduler.scheduleRotation(
                            context = appContext,
                            hourOfDay = store.getRotationHour(),
                            minute = store.getRotationMinute(),
                            enabled = true,
                            cycleInterval = interval,
                            lastRotationMillis = store.getLastRotationMillis().takeIf { it > 0L } ?: now,
                            quietHoursEnabled = store.isQuietHoursEnabled(),
                            quietHoursStartMinutes = store.getQuietHoursStartMinutes(),
                            quietHoursEndMinutes = store.getQuietHoursEndMinutes(),
                            hasMissedCycleDuringQuietHours = store.hasMissedCycleDuringQuietHours()
                        )
                        return@launch
                    }

                    // 3. Immediately refresh Home Screen Widgets (Live Wallpaper reacts via SharedPreferences)
                    SelahWidgetProvider.refreshAllWidgets(appContext)

                    // 4. Post arrival notification on Daily rotations or Morning Wake-Up catch-up
                    if (interval == CycleInterval.DAILY || isMorningCatchUp) {
                        postDailyNotificationIfAllowed(
                            context = appContext,
                            reference = nextSnapshot.verseReference,
                            verseText = nextSnapshot.verseText
                        )
                    }

                    // 5. Chain the next scheduled cycle reset from this moment (`now`)
                    DailyRotationScheduler.scheduleRotation(
                        context = appContext,
                        hourOfDay = store.getRotationHour(),
                        minute = store.getRotationMinute(),
                        enabled = true,
                        cycleInterval = interval,
                        lastRotationMillis = now,
                        quietHoursEnabled = store.isQuietHoursEnabled(),
                        quietHoursStartMinutes = store.getQuietHoursStartMinutes(),
                        quietHoursEndMinutes = store.getQuietHoursEndMinutes(),
                        hasMissedCycleDuringQuietHours = false
                    )

                    // 6. Archive directly into Firestore from the background without waiting for UI
                    withTimeoutOrNull(BACKGROUND_SYNC_TIMEOUT_MS) {
                        BackgroundCycleArchiver.syncPendingCyclesToFirestore(appContext)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    private suspend fun tryAiTailoredBackgroundCycle(
        appContext: Context,
        store: ActiveWallpaperStore,
        interval: CycleInterval,
        tailorProfile: TailorProfile,
        calendarEvents: List<UpcomingCalendarSignal>,
        cycledAtMillis: Long
    ): ActiveWallpaperSnapshot? {
        return withTimeoutOrNull(BACKGROUND_AI_TIMEOUT_MS) {
            runCatching {
                configureAppCheck(appContext, null)
                val userId = runCatching { Firebase.auth.currentUser?.uid }.getOrNull().orEmpty()
                val previous = store.getActiveSnapshotOrNull()
                val settings = UserSettings(
                    userId = userId,
                    translation = tailorProfile.translation,
                    currentFeelings = tailorProfile.feelings,
                    challenges = tailorProfile.challenges,
                    plans = tailorProfile.plans,
                    interests = tailorProfile.interests,
                    recentInteractions = tailorProfile.recentInteractions,
                    calendarContextEnabled = tailorProfile.calendarContextEnabled
                )
                val seenKeys = store.getSeenCombinationKeys()
                val seenRefs = store.getRecentShownReferences(limit = 120)
                val suggestedUnseen = store.peekUpcomingUnseenReferences(
                    count = 8,
                    tailorProfile = tailorProfile
                )

                val aiService = SelahAiService()
                val crafted = aiService.craftTailoredPairing(
                    userId = userId,
                    settings = settings,
                    upcomingCalendar = calendarEvents,
                    seenCombinationKeys = seenKeys,
                    seenReferences = seenRefs,
                    previousScene = previous?.scene,
                    previousMotion = previous?.motion,
                    previousPalette = previous?.palette,
                    suggestedUnseenReferences = suggestedUnseen
                )

                // Atomically verify non-repeat + dedup and commit to active store & archive queue
                store.commitAiBackgroundPairing(
                    pairing = crafted,
                    interval = interval,
                    cycledAtMillis = cycledAtMillis
                )
            }.onFailure { err ->
                Log.w(TAG, "Background AI tailoring unavailable; falling back to Tailor-scored full-Bible deck", err)
            }.getOrNull()
        }
    }

    private fun postDailyNotificationIfAllowed(
        context: Context,
        reference: String,
        verseText: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.daily_rotation_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.daily_rotation_channel_desc)
            }
            manager.createNotificationChannel(channel)
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            901,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Today's Rheme · $reference")
            .setContentText(verseText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(verseText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "selah_daily_rotation"
        private const val NOTIFICATION_ID = 707
        private const val BACKGROUND_AI_TIMEOUT_MS = 14_000L
        private const val BACKGROUND_SYNC_TIMEOUT_MS = 6_000L
    }
}
