package com.libreglance.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.libreglance.app.LibreGlanceApp
import com.libreglance.app.R
import com.libreglance.app.alarm.AlarmActionReceiver
import com.libreglance.app.data.GlucoseStore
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
            val rangeHours = WidgetUpdater.resolveBoundChartRangeHours(store, widgetId, state.config.widgetChartRangeHours)
            val snapshot = state.snapshotForPatient(boundPatientId)
            val views = RemoteViews(context.packageName, R.layout.widget_graph)
            val reading = snapshot?.latestReading
            val personName = snapshot?.patient?.displayName.orEmpty().trim()
            val history = snapshot?.history.orEmpty()
            val unit = state.config.unit
            val color = snapshot?.classifyColorArgb(state.config.alarms) ?: 0xFF94A3B8.toInt()

            val headerLabel = if (personName.isNotEmpty()) {
                "$personName · ${rangeHours} Std"
            } else {
                "${rangeHours} Std"
            }
            views.setTextViewText(R.id.widget_person, headerLabel)
            views.setViewVisibility(R.id.widget_person, View.VISIBLE)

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

            val options = manager.getAppWidgetOptions(widgetId)
            val density = context.resources.displayMetrics.density
            val minWdp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280).coerceAtLeast(180)
            val minHdp = (options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 120) - 52).coerceAtLeast(68)
            val chartBitmap = WidgetRenderer.renderSparklineBitmap(
                points = history,
                thresholds = state.config.alarms,
                unit = unit,
                rangeHours = rangeHours,
                widthPx = (minWdp * density).toInt().coerceIn(560, 1100),
                heightPx = (minHdp * density).toInt().coerceIn(190, 420)
            )
            views.setImageViewBitmap(R.id.widget_chart, chartBitmap)

            val openIntent = PendingIntent.getActivity(
                context,
                300 + widgetId,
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
    fun resolveBoundPatientId(store: GlucoseStore, widgetId: Int): String {
        if (store.hasWidgetBinding(widgetId)) {
            return store.getWidgetPatientId(widgetId)
        }
        val pending = store.consumePendingPinPatientId()
        if (!pending.isNullOrBlank()) {
            store.setWidgetPatientId(widgetId, pending)
            return pending
        }
        return ""
    }

    fun resolveBoundChartRangeHours(store: GlucoseStore, widgetId: Int, defaultHours: Int): Int {
        if (store.hasWidgetRangeBinding(widgetId)) {
            return store.getWidgetChartRangeHours(widgetId, defaultHours)
        }
        val pending = store.consumePendingPinChartRangeHours()
        if (pending != null) {
            store.setWidgetChartRangeHours(widgetId, pending)
            return pending
        }
        return store.getWidgetChartRangeHours(widgetId, defaultHours)
    }

    fun updateWidgetById(context: Context, widgetId: Int) {
        val manager = AppWidgetManager.getInstance(context)
        val providerClass = manager.getAppWidgetInfo(widgetId)?.provider?.className
        when (providerClass) {
            CompactGlucoseWidget::class.java.name -> CompactGlucoseWidget.updateWidget(context, manager, widgetId)
            GraphGlucoseWidget::class.java.name -> GraphGlucoseWidget.updateWidget(context, manager, widgetId)
            LargeSeniorWidget::class.java.name -> LargeSeniorWidget.updateWidget(context, manager, widgetId)
            else -> updateAllWidgets(context)
        }
    }

    fun updateAllWidgets(context: Context) {
        CompactGlucoseWidget.updateAll(context)
        GraphGlucoseWidget.updateAll(context)
        LargeSeniorWidget.updateAll(context)
    }
}
