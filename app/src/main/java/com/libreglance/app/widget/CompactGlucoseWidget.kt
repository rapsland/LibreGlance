package com.libreglance.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.view.View
import android.widget.RemoteViews
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.R
import com.libreglance.app.alarm.AlarmActionReceiver
import com.libreglance.app.ui.MainActivity

class CompactGlucoseWidget : AppWidgetProvider() {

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

    companion object {
        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val store = LibreGlanceApp.instance.store
            val state = store.currentState()
            val boundPatientId = WidgetUpdater.resolveBoundPatientId(store, widgetId)
            val snapshot = state.snapshotForPatient(boundPatientId)
            val views = RemoteViews(context.packageName, R.layout.widget_compact)
            val reading = snapshot?.latestReading
            val personName = snapshot?.patient?.displayName.orEmpty().trim()
            val unit = state.config.unit
            val color = snapshot?.classifyColorArgb(state.config.alarms) ?: 0xFF94A3B8.toInt()

            if (personName.isNotEmpty()) {
                views.setTextViewText(R.id.widget_person, personName)
                views.setViewVisibility(R.id.widget_person, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_person, View.GONE)
            }

            if (reading != null) {
                val valStr = unit.formatValue(reading.mgDl)
                val deltaStr = "Δ ${unit.formatDelta(reading.deltaMgDl)}"
                views.setTextViewText(R.id.widget_value, valStr)
                views.setTextColor(R.id.widget_value, color)
                views.setTextViewText(R.id.widget_trend, reading.trend.symbol)
                views.setTextColor(R.id.widget_trend, color)
                views.setTextViewText(R.id.widget_delta, deltaStr)
                views.setTextViewText(R.id.widget_unit, unit.label)
                views.setTextViewText(R.id.widget_age, reading.formattedAgeDe())

                val flags = if (reading.isStale(staleMinutes = 10)) {
                    Paint.STRIKE_THRU_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG
                } else {
                    Paint.ANTI_ALIAS_FLAG
                }
                views.setInt(R.id.widget_value, "setPaintFlags", flags)
            } else {
                views.setTextViewText(R.id.widget_value, "---")
                views.setTextColor(R.id.widget_value, 0xFF94A3B8.toInt())
                views.setTextViewText(R.id.widget_trend, "")
                views.setTextViewText(R.id.widget_delta, "Tippen")
                views.setTextViewText(R.id.widget_unit, unit.label)
                views.setTextViewText(R.id.widget_age, "Libre 3")
                views.setInt(R.id.widget_value, "setPaintFlags", Paint.ANTI_ALIAS_FLAG)
            }

            val openIntent = PendingIntent.getActivity(
                context,
                100 + widgetId,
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
                200 + widgetId,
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
            val ids = manager.getAppWidgetIds(ComponentName(context, CompactGlucoseWidget::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }
    }
}
