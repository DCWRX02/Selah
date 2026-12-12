package com.example.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

/**
 * Schedules daily wallpaper and Bible verse rotation at the user's chosen hour and minute
 * using Play-compliant inexact/allow-while-idle AlarmManager scheduling.
 */
object DailyRotationScheduler {

    const val ACTION_DAILY_ROTATION = "com.example.ACTION_DAILY_ROTATION"
    private const val REQUEST_CODE_DAILY = 4401

    fun scheduleDailyRotation(context: Context, hourOfDay: Int, minute: Int, enabled: Boolean) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildPendingIntent(context)

        alarmManager.cancel(pendingIntent)
        if (!enabled) return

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

        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            trigger.timeInMillis,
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
