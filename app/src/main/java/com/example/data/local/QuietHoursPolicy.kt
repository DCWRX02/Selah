package com.example.data.local

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Pure, deterministic time-window evaluator for Rheme's Quiet Hours / Sleep Pause feature.
 *
 * Supports both:
 * - Overnight ranges where Start Time is PM and End Time is AM (e.g., 22:00 to 06:30)
 * - Same-day ranges where Start Time < End Time (e.g., 13:00 to 15:00)
 *
 * Boundary semantics: `[startMinutes, endMinutes)` — inclusive of the start minute and exclusive
 * of the end minute, so at the exact wake-up minute (e.g., 6:30 AM) Quiet Hours has ended and
 * morning catch-up is eligible to run.
 */
object QuietHoursPolicy {

    const val DEFAULT_ENABLED: Boolean = true
    const val DEFAULT_START_MINUTES: Int = 22 * 60       // 10:00 PM (1320)
    const val DEFAULT_END_MINUTES: Int = 6 * 60 + 30     // 6:30 AM  (390)
    const val MAX_MINUTES_OF_DAY: Int = 24 * 60 - 1      // 11:59 PM (1439)

    private const val WAKE_UP_BUFFER_MS: Long = 2_000L

    fun clampMinutes(minutes: Int): Int = minutes.coerceIn(0, MAX_MINUTES_OF_DAY)

    fun toMinutesOfDay(hour24: Int, minute: Int): Int =
        hour24.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)

    fun hourOf(minutesOfDay: Int): Int = clampMinutes(minutesOfDay) / 60

    fun minuteOf(minutesOfDay: Int): Int = clampMinutes(minutesOfDay) % 60

    /**
     * Returns `true` when Quiet Hours is enabled and [nowMinutesOfDay] falls within
     * `[startMinutes, endMinutes)` (wrapping cleanly across midnight when `startMinutes > endMinutes`).
     */
    fun isWithinQuietHours(
        enabled: Boolean,
        startMinutes: Int,
        endMinutes: Int,
        nowMinutesOfDay: Int
    ): Boolean {
        if (!enabled) return false
        val start = clampMinutes(startMinutes)
        val end = clampMinutes(endMinutes)
        val now = clampMinutes(nowMinutesOfDay)
        if (start == end) return false
        return if (start < end) {
            now in start until end
        } else {
            // Overnight range (e.g., 22:00 -> 06:30): quiet from start..23:59 and 00:00..end-1
            now >= start || now < end
        }
    }

    /**
     * Evaluates whether [timeMillis] falls inside Quiet Hours in the user's local timezone.
     */
    fun isWithinQuietHoursAt(
        enabled: Boolean,
        startMinutes: Int,
        endMinutes: Int,
        timeMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        if (!enabled) return false
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = timeMillis }
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return isWithinQuietHours(
            enabled = true,
            startMinutes = startMinutes,
            endMinutes = endMinutes,
            nowMinutesOfDay = nowMinutes
        )
    }

    /**
     * Computes the exact next local timestamp strictly after [nowMillis] when Quiet Hours ends
     * (i.e. `endMinutes` today if still ahead, otherwise tomorrow), plus a 2-second buffer so
     * AlarmManager wakes cleanly after Quiet Hours has ended.
     */
    fun nextQuietHoursEndMillis(
        endMinutes: Int,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val clampedEnd = clampMinutes(endMinutes)
        val target = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, clampedEnd / 60)
            set(Calendar.MINUTE, clampedEnd % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return target.timeInMillis + WAKE_UP_BUFFER_MS
    }

    fun isOvernightRange(startMinutes: Int, endMinutes: Int): Boolean =
        clampMinutes(startMinutes) > clampMinutes(endMinutes)

    fun formatMinutes(minutesOfDay: Int): String {
        val clamped = clampMinutes(minutesOfDay)
        val h24 = clamped / 60
        val m = clamped % 60
        val period = if (h24 >= 12) "PM" else "AM"
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return String.format(Locale.US, "%d:%02d %s", h12, m, period)
    }
}
