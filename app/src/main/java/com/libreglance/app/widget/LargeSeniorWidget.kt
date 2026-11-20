package com.libreglance.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.R
import com.libreglance.app.alarm.AlarmActionReceiver
import com.libreglance.app.ui.MainActivity

/**
 * Senior-friendly giant-font Home Screen widget: displays ONLY the pure glucose value
 * (no unit, no delta clutter) scaled edge-to-edge to fill the entire widget area.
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
            val state = LibreGlanceApp.instance.store.currentState()
            val views = RemoteViews(context.packageName, R.layout.widget_senior)
            val reading = state.latestReading
            val unit = state.config.unit
            val color = state.classifyColorArgb()

            val options = manager.getAppWidgetOptions(widgetId)
            val density = context.resources.displayMetrics.density
            val minWdp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 220).coerceAtLeast(120)
            val minHdp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110).coerceAtLeast(70)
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
