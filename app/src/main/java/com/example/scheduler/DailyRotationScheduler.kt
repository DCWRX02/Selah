package com.example.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.data.local.QuietHoursPolicy
import com.example.data.model.CycleInterval
import java.util.Calendar

/**
 * Schedules wallpaper and Bible verse rotation across flexible intervals:
 * - DAILY: Once per day at the user's chosen hour and minute (default)
 * - EVERY_1_HOUR / EVERY_3_HOURS / EVERY_6_HOURS / EVERY_12_HOURS: Multi-cycle hourly rotation
 * - ON_UNLOCK: Handled directly on screen unlock inside SelahWallpaperService with zero timed wakeups
 *
 * Respects Quiet Hours by scheduling a single wake-up alarm at `quietHoursEndMinutes` whenever a
 * cycle is deferred overnight, preventing repeated battery-draining wakeups during sleep.
 *
 * Uses Play-compliant, battery-friendly AlarmManager.setAndAllowWhileIdle scheduling that
 * respects Android Doze mode without requiring restricted exact-alarm permissions.
 */
object DailyRotationScheduler {

    const val ACTION_DAILY_ROTATION = "com.example.ACTION_DAILY_ROTATION"
    private const val REQUEST_CODE_DAILY = 4401

    fun scheduleRotation(
        context: Context,
        hourOfDay: Int,
        minute: Int,
        enabled: Boolean,
        cycleInterval: CycleInterval = CycleInterval.DAILY,
        lastRotationMillis: Long = 0L,
        quietHoursEnabled: Boolean = false,
        quietHoursStartMinutes: Int = QuietHoursPolicy.DEFAULT_START_MINUTES,
        quietHoursEndMinutes: Int = QuietHoursPolicy.DEFAULT_END_MINUTES,
        hasMissedCycleDuringQuietHours: Boolean = false
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildPendingIntent(context)

        alarmManager.cancel(pendingIntent)
        if (!enabled) return

        // ON_UNLOCK rotations fire directly on ACTION_USER_PRESENT inside SelahWallpaperService
        // without needing background alarm wakeups.
        if (cycleInterval == CycleInterval.ON_UNLOCK) return

        val nowMs = System.currentTimeMillis()
        if (hasMissedCycleDuringQuietHours &&
            QuietHoursPolicy.isWithinQuietHoursAt(
                enabled = quietHoursEnabled,
                startMinutes = quietHoursStartMinutes,
                endMinutes = quietHoursEndMinutes,
                timeMillis = nowMs
            )
        ) {
            val wakeUpMs = QuietHoursPolicy.nextQuietHoursEndMillis(quietHoursEndMinutes, nowMs)
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                wakeUpMs,
                pendingIntent
            )
            return
        }

        val triggerAtMillis = when (cycleInterval) {
            CycleInterval.DAILY -> {
                val now = Calendar.getInstance()
                val trigger = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, hourOfDay.coerceIn(0, 23))
                    set(Calendar.MINUTE, minute.coerceIn(0, 59))
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                    if (!after(now)) {
                        add(Calendar.DAY_OF_YEAR, 1)
                    }
                }
                trigger.timeInMillis
            }
            else -> {
                val intervalMs = cycleInterval.intervalMillis ?: (24L * 60L * 60L * 1000L)
                val anchored = if (lastRotationMillis > 0L) lastRotationMillis + intervalMs else 0L
                if (anchored > nowMs + 15_000L) anchored else nowMs + intervalMs
            }
        }

        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtMillis,
            pendingIntent
        )
    }

    /**
     * Schedules a single battery-friendly catch-up alarm right when Quiet Hours end so no more
     * background alarms fire while the user is sleeping.
     */
    fun scheduleQuietHoursWakeUp(
        context: Context,
        quietHoursEndMinutes: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildPendingIntent(context)
        alarmManager.cancel(pendingIntent)

        val wakeUpMillis = QuietHoursPolicy.nextQuietHoursEndMillis(
            endMinutes = quietHoursEndMinutes,
            nowMillis = nowMillis
        )
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            wakeUpMillis,
            pendingIntent
        )
    }

    private fun buildPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, DailyRotationReceiver::class.java).apply {
            action = ACTION_DAILY_ROTATION
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_DAILY,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
