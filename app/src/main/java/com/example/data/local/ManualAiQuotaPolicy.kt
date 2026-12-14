package com.example.data.local

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Pure, deterministic daily quota policy for manual AI verse refreshes
 * ("Save & Craft" and manual refresh taps).
 *
 * Automatic scheduled background cycles and screen-unlock cycles do NOT count
 * toward this cap. The counter resets automatically at local midnight (00:00)
 * whenever the local calendar date string (`yyyy-MM-dd`) rolls over.
 */
object ManualAiQuotaPolicy {

    const val DAILY_MANUAL_AI_LIMIT: Int = 10

    /**
     * Returns the local calendar date key (`yyyy-MM-dd`) for [timeMillis] in [timeZone].
     * Because the key changes at 00:00:00.000 local time, daily counts reset automatically
     * at local midnight with no background timer required.
     */
    fun localCalendarDateKey(
        timeMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = timeMillis }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
    }

    /**
     * Returns the effective number of manual AI refreshes already used on [todayDate].
     * Automatically evaluates to `0` once [todayDate] differs from [storedDate] (after midnight).
     */
    fun effectiveUsedCount(
        storedDate: String?,
        storedCount: Int,
        todayDate: String
    ): Int {
        if (storedDate.isNullOrBlank() || storedDate != todayDate) return 0
        return storedCount.coerceAtLeast(0)
    }

    /**
     * Returns `true` when the user has already used all [limit] manual AI refreshes today.
     */
    fun isCapReached(
        storedDate: String?,
        storedCount: Int,
        todayDate: String,
        limit: Int = DAILY_MANUAL_AI_LIMIT
    ): Boolean = effectiveUsedCount(storedDate, storedCount, todayDate) >= limit

    /**
     * Returns how many manual AI refreshes remain today (`0..limit`).
     */
    fun remainingRefreshes(
        storedDate: String?,
        storedCount: Int,
        todayDate: String,
        limit: Int = DAILY_MANUAL_AI_LIMIT
    ): Int = (limit - effectiveUsedCount(storedDate, storedCount, todayDate)).coerceAtLeast(0)

    /**
     * Computes the updated `(dateKey, count)` pair after consuming 1 manual AI refresh on [todayDate].
     */
    fun nextStateAfterManualAiUse(
        storedDate: String?,
        storedCount: Int,
        todayDate: String
    ): Pair<String, Int> {
        val current = effectiveUsedCount(storedDate, storedCount, todayDate)
        return todayDate to (current + 1)
    }
}
