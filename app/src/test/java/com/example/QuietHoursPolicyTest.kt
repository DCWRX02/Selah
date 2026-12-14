package com.example

import com.example.data.local.QuietHoursPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class QuietHoursPolicyTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcMillis(year: Int, monthZeroBased: Int, day: Int, hour24: Int, minute: Int): Long {
        return Calendar.getInstance(utc).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun defaultOvernightWindow_evaluatesBoundariesAccurately() {
        val start = QuietHoursPolicy.DEFAULT_START_MINUTES // 22:00 (1320)
        val end = QuietHoursPolicy.DEFAULT_END_MINUTES     // 06:30 (390)

        assertEquals(1320, start)
        assertEquals(390, end)
        assertTrue(QuietHoursPolicy.isOvernightRange(start, end))

        // Just before 10:00 PM -> NOT quiet
        assertFalse(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(21, 59)))
        // Exact 10:00 PM -> quiet (inclusive start)
        assertTrue(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(22, 0)))
        // Late night & midnight -> quiet
        assertTrue(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(23, 59)))
        assertTrue(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(0, 0)))
        assertTrue(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(3, 15)))
        // 6:29 AM -> still quiet
        assertTrue(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(6, 29)))
        // Exact 6:30 AM -> NOT quiet (exclusive end, eligible for morning catch-up)
        assertFalse(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(6, 30)))
        // Midday -> NOT quiet
        assertFalse(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(12, 0)))
    }

    @Test
    fun sameDayWindow_evaluatesBoundariesAccurately() {
        val start = QuietHoursPolicy.toMinutesOfDay(13, 0) // 1:00 PM
        val end = QuietHoursPolicy.toMinutesOfDay(15, 0)   // 3:00 PM

        assertFalse(QuietHoursPolicy.isOvernightRange(start, end))

        assertFalse(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(12, 59)))
        assertTrue(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(13, 0)))
        assertTrue(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(14, 30)))
        assertTrue(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(14, 59)))
        assertFalse(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(15, 0)))
        assertFalse(QuietHoursPolicy.isWithinQuietHours(true, start, end, QuietHoursPolicy.toMinutesOfDay(2, 0)))
    }

    @Test
    fun disabledOrZeroLengthWindow_neverBlocksCycles() {
        val start = QuietHoursPolicy.DEFAULT_START_MINUTES
        val end = QuietHoursPolicy.DEFAULT_END_MINUTES

        assertFalse(QuietHoursPolicy.isWithinQuietHours(false, start, end, QuietHoursPolicy.toMinutesOfDay(23, 0)))
        assertFalse(QuietHoursPolicy.isWithinQuietHours(false, start, end, QuietHoursPolicy.toMinutesOfDay(2, 0)))
        assertFalse(QuietHoursPolicy.isWithinQuietHours(true, 600, 600, 600))
    }

    @Test
    fun nextQuietHoursEndMillis_landsStrictlyOutsideQuietHoursForOvernightAndSameDay() {
        val start = QuietHoursPolicy.DEFAULT_START_MINUTES // 22:00
        val end = QuietHoursPolicy.DEFAULT_END_MINUTES     // 06:30

        // Case 1: 11:00 PM -> next end is tomorrow at 06:30 (+2s buffer)
        val lateNight = utcMillis(2026, Calendar.MAY, 10, 23, 0)
        assertTrue(QuietHoursPolicy.isWithinQuietHoursAt(true, start, end, lateNight, utc))

        val wakeAfterLateNight = QuietHoursPolicy.nextQuietHoursEndMillis(end, lateNight, utc)
        assertTrue(wakeAfterLateNight > lateNight)
        val cal1 = Calendar.getInstance(utc).apply { timeInMillis = wakeAfterLateNight }
        assertEquals(11, cal1.get(Calendar.DAY_OF_MONTH))
        assertEquals(6, cal1.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal1.get(Calendar.MINUTE))
        assertFalse(QuietHoursPolicy.isWithinQuietHoursAt(true, start, end, wakeAfterLateNight, utc))

        // Case 2: 2:00 AM -> next end is SAME day at 06:30 (+2s buffer)
        val earlyMorning = utcMillis(2026, Calendar.MAY, 11, 2, 0)
        assertTrue(QuietHoursPolicy.isWithinQuietHoursAt(true, start, end, earlyMorning, utc))

        val wakeAfterEarlyMorning = QuietHoursPolicy.nextQuietHoursEndMillis(end, earlyMorning, utc)
        assertTrue(wakeAfterEarlyMorning > earlyMorning)
        val cal2 = Calendar.getInstance(utc).apply { timeInMillis = wakeAfterEarlyMorning }
        assertEquals(11, cal2.get(Calendar.DAY_OF_MONTH))
        assertEquals(6, cal2.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal2.get(Calendar.MINUTE))
        assertFalse(QuietHoursPolicy.isWithinQuietHoursAt(true, start, end, wakeAfterEarlyMorning, utc))

        // Case 3: 6:31 AM -> next end is TOMORROW at 06:30 (+2s buffer)
        val justAfterWake = utcMillis(2026, Calendar.MAY, 11, 6, 31)
        val nextDayWake = QuietHoursPolicy.nextQuietHoursEndMillis(end, justAfterWake, utc)
        val cal3 = Calendar.getInstance(utc).apply { timeInMillis = nextDayWake }
        assertEquals(12, cal3.get(Calendar.DAY_OF_MONTH))
        assertEquals(6, cal3.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal3.get(Calendar.MINUTE))
    }

    @Test
    fun formattingAndClamping_handleEdgeMinutesCleanly() {
        assertEquals("12:00 AM", QuietHoursPolicy.formatMinutes(0))
        assertEquals("6:30 AM", QuietHoursPolicy.formatMinutes(390))
        assertEquals("12:00 PM", QuietHoursPolicy.formatMinutes(720))
        assertEquals("10:00 PM", QuietHoursPolicy.formatMinutes(1320))
        assertEquals("11:59 PM", QuietHoursPolicy.formatMinutes(1439))
        assertEquals(0, QuietHoursPolicy.clampMinutes(-20))
        assertEquals(1439, QuietHoursPolicy.clampMinutes(5000))
    }
}
