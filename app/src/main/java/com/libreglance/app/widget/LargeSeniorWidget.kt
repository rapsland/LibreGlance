package com.libreglance.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.R
import com.libreglance.app.alarm.AlarmActionReceiver
import com.libreglance.app.ui.MainActivity

/**
 * Senior-friendly giant-font Home Screen widget: displays the person's name in a small
 * top header plus the pure glucose value scaled edge-to-edge to fill the widget area.
 */
class LargeSeniorWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val store = LibreGlanceApp.instance.store
        for (widgetId in appWidgetIds) {
            store.clearWidgetConfig(widgetId)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        updateWidget(context, appWidgetManager, appWidgetId)
    }

    companion object {
        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val store = LibreGlanceApp.instance.store
            val state = store.currentState()
            val boundPatientId = WidgetUpdater.resolveBoundPatientId(store, widgetId)
            val snapshot = state.snapshotForPatient(boundPatientId)
            val views = RemoteViews(context.packageName, R.layout.widget_senior)
            val reading = snapshot?.latestReading
            val personName = snapshot?.patient?.displayName.orEmpty().trim()
            val unit = state.config.unit
            val color = snapshot?.classifyColorArgb(state.config.alarms) ?: 0xFF94A3B8.toInt()

            if (personName.isNotEmpty()) {
                views.setTextViewText(R.id.widget_person, personName)
                views.setViewVisibility(R.id.widget_person, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_person, View.INVISIBLE)
            }

            val options = manager.getAppWidgetOptions(widgetId)
            val density = context.resources.displayMetrics.density
            val minWdp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 220).coerceAtLeast(120)
            val minHdp = (options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110) - 22).coerceAtLeast(52)
            val widthPx = (minWdp * density).toInt()
            val heightPx = (minHdp * density).toInt()

            val valueText = reading?.let { unit.formatValue(it.mgDl) } ?: "---"
            val stale = reading?.isStale(staleMinutes = 10) == true
            val bitmap = WidgetRenderer.renderGiantValueBitmap(
                text = valueText,
                colorArgb = color,
                isStale = stale,
                widthPx = widthPx,
                heightPx = heightPx
            )
            views.setImageViewBitmap(R.id.widget_giant_value, bitmap)

            val openIntent = PendingIntent.getActivity(
                context,
                500 + widgetId,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    if (boundPatientId.isNotBlank()) {
                        putExtra(MainActivity.EXTRA_PATIENT_ID, boundPatientId)
                    }
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, openIntent)

            val refreshIntent = PendingIntent.getBroadcast(
                context,
                600 + widgetId,
                Intent(context, AlarmActionReceiver::class.java).apply {
                    action = AlarmActionReceiver.ACTION_REFRESH_NOW
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshIntent)

            manager.updateAppWidget(widgetId, views)
        }

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, LargeSeniorWidget::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }
    }
}
