package com.libreglance.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.widget.RemoteViews
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.R
import com.libreglance.app.alarm.AlarmActionReceiver
import com.libreglance.app.ui.MainActivity

class GraphGlucoseWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    companion object {
        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val state = LibreGlanceApp.instance.store.currentState()
            val views = RemoteViews(context.packageName, R.layout.widget_graph)
            val reading = state.latestReading
            val unit = state.config.unit
            val color = state.classifyColorArgb()

            if (reading != null) {
                views.setTextViewText(R.id.widget_value, unit.formatValue(reading.mgDl))
                views.setTextColor(R.id.widget_value, color)
                views.setTextViewText(R.id.widget_trend, reading.trend.symbol)
                views.setTextColor(R.id.widget_trend, color)
                views.setTextViewText(
                    R.id.widget_delta,
                    "Δ ${unit.formatDelta(reading.deltaMgDl)} ${unit.label}"
                )
                views.setTextViewText(
                    R.id.widget_age,
                    "${reading.formattedAgeDe()} · ${reading.trend.labelDe}"
                )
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
                views.setTextViewText(R.id.widget_delta, "Libre 3 nicht verbunden")
                views.setTextViewText(R.id.widget_age, "Tippen zum Einrichten")
                views.setInt(R.id.widget_value, "setPaintFlags", Paint.ANTI_ALIAS_FLAG)
            }

            val chartBitmap = WidgetRenderer.renderSparklineBitmap(
                points = state.history,
                thresholds = state.config.alarms,
                unit = unit
            )
            views.setImageViewBitmap(R.id.widget_chart, chartBitmap)

            val openIntent = PendingIntent.getActivity(
                context,
                300 + widgetId,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, openIntent)

            val refreshIntent = PendingIntent.getBroadcast(
                context,
                400 + widgetId,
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
            val ids = manager.getAppWidgetIds(ComponentName(context, GraphGlucoseWidget::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }
    }
}

object WidgetUpdater {
    fun updateAllWidgets(context: Context) {
        CompactGlucoseWidget.updateAll(context)
        GraphGlucoseWidget.updateAll(context)
        LargeSeniorWidget.updateAll(context)
    }
}
