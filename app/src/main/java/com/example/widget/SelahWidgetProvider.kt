package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.local.ActiveWallpaperStore
import com.example.data.local.QuietHoursPolicy
import com.example.data.model.SelahHelpers

/**
 * Homescreen widget displaying today's tailored Bible verse, scenic artwork backdrop,
 * schedule indicator, and a direct "Read in Context" Google Search button.
 */
class SelahWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_REFRESH) {
            refreshAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_WIDGET_REFRESH = "com.example.ACTION_WIDGET_REFRESH"

        fun refreshAllWidgets(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, SelahWidgetProvider::class.java)
            val ids = appWidgetManager.getAppWidgetIds(componentName)
            for (id in ids) {
                updateAppWidget(context, appWidgetManager, id)
            }
        }

        fun requestPinWidget(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val appWidgetManager = AppWidgetManager.getInstance(context)
            if (!appWidgetManager.isRequestPinAppWidgetSupported) return false
            val provider = ComponentName(context, SelahWidgetProvider::class.java)
            return runCatching {
                appWidgetManager.requestPinAppWidget(provider, null, null)
            }.getOrDefault(false)
        }

        private fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val store = ActiveWallpaperStore(context)
            val snapshot = store.getActiveSnapshot()

            val views = RemoteViews(context.packageName, R.layout.widget_selah_verse)
            val backdropRes = snapshot.scene.drawableRes
                ?: R.drawable.img_scene_starlit_sea_1797045400936
            views.setImageViewResource(R.id.widget_backdrop, backdropRes)
            val hasVerse = snapshot.verseText.isNotBlank() && snapshot.verseReference.isNotBlank()
            views.setTextViewText(
                R.id.widget_verse_text,
                if (hasVerse) "\u201C${snapshot.verseText}\u201D" else "Open Rheme to receive today\u2019s scripture."
            )
            views.setTextViewText(
                R.id.widget_verse_reference,
                if (hasVerse) "${snapshot.verseReference} · ${snapshot.translation}" else "Rheme"
            )
            val scheduleText = if (store.isAutoRotateEnabled() && store.isCurrentlyInQuietHours()) {
                "Quiet until ${QuietHoursPolicy.formatMinutes(store.getQuietHoursEndMinutes())}"
            } else {
                snapshot.scheduleLabel
            }
            views.setTextViewText(
                R.id.widget_schedule_badge,
                scheduleText
            )

            // Tapping the widget opens Rheme
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                appWidgetId,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPending)

            // Tapping "Read in Context" opens Google Search for this verse in context
            val searchUrl = SelahHelpers.buildGoogleSearchUrl(
                snapshot.verseReference,
                snapshot.translation
            )
            val searchIntent = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val searchPending = PendingIntent.getActivity(
                context,
                appWidgetId + 10_000,
                searchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_search_context_btn, searchPending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
