package com.example.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UpcomingCalendarSignal(
    val title: String,
    val dayLabel: String
)

/**
 * Privacy-first read-only reader for upcoming device calendar events (next 7 days).
 * Runs only after the user enables the toggle and grants READ_CALENDAR at runtime.
 */
object CalendarContextReader {
    private const val TAG = "CalendarContextReader"
    private const val WINDOW_MILLIS = 7L * 24L * 60L * 60L * 1000L

    fun hasCalendarPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun readUpcomingEvents(context: Context, maxItems: Int = 6): List<UpcomingCalendarSignal> {
        if (!hasCalendarPermission(context)) return emptyList()

        val now = System.currentTimeMillis()
        val end = now + WINDOW_MILLIS
        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, now)
        ContentUris.appendId(uriBuilder, end)

        val columns = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN
        )

        val items = mutableListOf<UpcomingCalendarSignal>()
        val formatter = SimpleDateFormat("EEE, MMM d", Locale.US)

        return try {
            context.contentResolver.query(
                uriBuilder.build(),
                columns,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val titleCol = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val beginCol = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val seen = mutableSetOf<String>()
                while (cursor.moveToNext() && items.size < maxItems) {
                    val title = if (titleCol >= 0) cursor.getString(titleCol)?.trim() else null
                    val begin = if (beginCol >= 0) cursor.getLong(beginCol) else now
                    if (!title.isNullOrBlank() && seen.add(title.lowercase(Locale.US))) {
                        items.add(
                            UpcomingCalendarSignal(
                                title = title.take(80),
                                dayLabel = formatter.format(Date(begin))
                            )
                        )
                    }
                }
            }
            items
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read upcoming calendar events", e)
            emptyList()
        }
    }
}
