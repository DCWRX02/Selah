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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.ActiveWallpaperStore
import com.example.data.model.CycleInterval
import com.example.widget.SelahWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Handles scheduled daily and multi-hour wallpaper + verse rotations and restores alarms on boot.
 * Immediately persists every cycled verse, wallpaper, and timestamp to durable local storage AND
 * archives it to Firestore in the background so history stays complete even when the app is closed.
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
                lastRotationMillis = store.getLastRotationMillis()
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
            val previous = store.getActiveSnapshot()
            val cyclePrefix = if (interval == CycleInterval.DAILY) {
                "Daily Rotation"
            } else {
                "Auto Cycle (${interval.shortLabel})"
            }
            val nextSnapshot = OfflineRotationVault.nextUniqueOfflineSnapshot(
                seenKeys = store.getSeenCombinationKeys(),
                scheduleLabel = store.getScheduleLabel(),
                showReflection = store.getShowReflection(),
                preferredThemes = store.getCachedFeelings() + store.getCachedInterests(),
                previousScene = previous.scene,
                previousMotion = previous.motion,
                previousPalette = previous.palette,
                cycleContextPrefix = cyclePrefix
            )

            // 1. Atomically persist new active verse, wallpaper, timestamp & archive queue entry on disk
            store.recordBackgroundCycle(
                snapshot = nextSnapshot,
                interval = interval,
                cycledAtMillis = now
            )

            // 2. Immediately refresh Home Screen Widgets (Live Wallpaper listens to SharedPreferences)
            SelahWidgetProvider.refreshAllWidgets(appContext)

            // 3. Post arrival notification on Daily rotations; keep multi-hour cycles quiet
            if (interval == CycleInterval.DAILY) {
                postDailyNotificationIfAllowed(
                    context = appContext,
                    reference = nextSnapshot.verseReference,
                    verseText = nextSnapshot.verseText
                )
            }

            // 4. Chain the next scheduled cycle according to the user's chosen interval
            DailyRotationScheduler.scheduleRotation(
                context = appContext,
                hourOfDay = store.getRotationHour(),
                minute = store.getRotationMinute(),
                enabled = true,
                cycleInterval = interval,
                lastRotationMillis = now
            )

            // 5. Archive directly into Firestore from the background without waiting for the UI to open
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
        private const val BACKGROUND_SYNC_TIMEOUT_MS = 8_000L
    }
}
