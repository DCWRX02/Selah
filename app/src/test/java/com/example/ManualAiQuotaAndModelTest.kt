package com.example

import com.example.data.firebase.SelahAiService
import com.example.data.local.ManualAiQuotaPolicy
import com.google.firebase.ai.type.ThinkingLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ManualAiQuotaAndModelTest {

    private val tz: TimeZone = TimeZone.getTimeZone("America/Los_Angeles")

    private fun localMillis(year: Int, monthZeroBased: Int, day: Int, hour24: Int, minute: Int, second: Int = 0): Long {
        return Calendar.getInstance(tz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun aiServiceModelConfig_usesFlashLiteMinimalAsPrimaryWith25sTimeout() {
        assertEquals("gemini-3.5-flash-lite", SelahAiService.PRIMARY_MODEL_NAME)
        assertEquals("gemini-3.5-flash-lite", SelahAiService.BACKUP_MODEL_NAME)
        assertEquals(ThinkingLevel.MINIMAL, SelahAiService.PRIMARY_THINKING_LEVEL)
        assertEquals(ThinkingLevel.MINIMAL, SelahAiService.BACKUP_THINKING_LEVEL)
        assertEquals(25_000L, SelahAiService.PRIMARY_ATTEMPT_TIMEOUT_MS)
        assertEquals(35_000L, SelahAiService.BACKUP_ATTEMPT_TIMEOUT_MS)
    }

    @Test
    fun manualAiQuota_capsAtTenAndResetsAtLocalMidnight() {
        assertEquals(10, ManualAiQuotaPolicy.DAILY_MANUAL_AI_LIMIT)

        val beforeMidnight = localMillis(2026, Calendar.DECEMBER, 14, 23, 59, 59)
        val todayKey = ManualAiQuotaPolicy.localCalendarDateKey(beforeMidnight, tz)
        assertEquals("2026-12-14", todayKey)

        var storedDate: String? = null
        var storedCount = 0

        // Simulate 10 manual AI refreshes on Dec 14
        for (expected in 1..10) {
            assertFalse(ManualAiQuotaPolicy.isCapReached(storedDate, storedCount, todayKey))
            assertEquals(10 - (expected - 1), ManualAiQuotaPolicy.remainingRefreshes(storedDate, storedCount, todayKey))
            val (nextDate, nextCount) = ManualAiQuotaPolicy.nextStateAfterManualAiUse(storedDate, storedCount, todayKey)
            storedDate = nextDate
            storedCount = nextCount
            assertEquals(todayKey, storedDate)
            assertEquals(expected, storedCount)
        }

        // Still on Dec 14 at 23:59:59 -> cap is reached (0 remaining)
        assertTrue(ManualAiQuotaPolicy.isCapReached(storedDate, storedCount, todayKey))
        assertEquals(0, ManualAiQuotaPolicy.remainingRefreshes(storedDate, storedCount, todayKey))
        assertEquals(10, ManualAiQuotaPolicy.effectiveUsedCount(storedDate, storedCount, todayKey))

        // 1 second later at 00:00:00 on Dec 15 -> local calendar date rolls over, auto-resetting count to 0
        val atMidnight = localMillis(2026, Calendar.DECEMBER, 15, 0, 0, 0)
        val tomorrowKey = ManualAiQuotaPolicy.localCalendarDateKey(atMidnight, tz)
        assertEquals("2026-12-15", tomorrowKey)
        assertEquals(0, ManualAiQuotaPolicy.effectiveUsedCount(storedDate, storedCount, tomorrowKey))
        assertFalse(ManualAiQuotaPolicy.isCapReached(storedDate, storedCount, tomorrowKey))
        assertEquals(10, ManualAiQuotaPolicy.remainingRefreshes(storedDate, storedCount, tomorrowKey))

        // First manual AI refresh on the new day starts fresh at count = 1
        val (newDate, newCount) = ManualAiQuotaPolicy.nextStateAfterManualAiUse(storedDate, storedCount, tomorrowKey)
        assertEquals("2026-12-15", newDate)
        assertEquals(1, newCount)
    }
}
