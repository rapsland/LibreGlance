package com.libreglance.app.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.libreglance.app.model.AlarmThresholds
import com.libreglance.app.model.ChartTimeScale
import com.libreglance.app.model.GlucosePoint
import com.libreglance.app.model.GlucoseUnit
import kotlin.math.max
import kotlin.math.min

object WidgetRenderer {

    /**
     * Renders the current glucose number cleanly as a monochrome/high-contrast bitmap
     * suitable for Android's status bar small icon (Icon.createWithBitmap).
     */
    fun renderStatusBarValueBitmap(text: String): Bitmap {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = when {
                text.length <= 2 -> 68f
                text.length == 3 -> 54f
                else -> 44f
            }
        }
        val fm = paint.fontMetrics
        val baseline = (size / 2f) - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, size / 2f, baseline, paint)
        return bitmap
    }

    /**
     * Renders a high-contrast large square bitmap showing ONLY the glucose number
     * in maximum font size for senior-friendly legibility on notifications.
     */
    fun renderLargeValueBadgeBitmap(text: String, accentColorArgb: Int): Bitmap {
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0F172A.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), 36f, 36f, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorArgb
            style = Paint.Style.STROKE
            strokeWidth = 10f
        }
        canvas.drawRoundRect(5f, 5f, size - 5f, size - 5f, 34f, 34f, borderPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorArgb
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = when {
                text.length <= 2 -> 112f
                text.length == 3 -> 88f
                else -> 72f
            }
        }
        val fm = textPaint.fontMetrics
        val baseline = (size / 2f) - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, size / 2f, baseline, textPaint)
        return bitmap
    }

    /**
     * Renders ONLY the glucose number filling almost the entire bitmap edge-to-edge
     * for maximum legibility on the Senior Giant Widget (no unit, no clutter).
     */
    fun renderGiantValueBitmap(
        text: String,
        colorArgb: Int,
        isStale: Boolean = false,
        widthPx: Int = 720,
        heightPx: Int = 360
    ): Bitmap {
        val w = widthPx.coerceIn(200, 1400)
        val h = heightPx.coerceIn(120, 1000)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isStrikeThruText = isStale
        }

        // Binary-search / scale exact max font size so the digits fill ~88% of width & height
        var testSize = h * 0.92f
        paint.textSize = testSize
        val bounds = android.graphics.Rect()
        paint.getTextBounds(text, 0, text.length, bounds)

        val maxW = w * 0.90f
        val maxH = h * 0.86f
        val widthRatio = if (bounds.width() > 0) maxW / bounds.width().toFloat() else 1f
        val heightRatio = if (bounds.height() > 0) maxH / bounds.height().toFloat() else 1f
        val scale = min(widthRatio, heightRatio)
        testSize = (testSize * scale).coerceAtLeast(36f)
        paint.textSize = testSize
        paint.getTextBounds(text, 0, text.length, bounds)

        val x = w / 2f
        val y = (h / 2f) - bounds.exactCenterY()
        canvas.drawText(text, x, y, paint)
        return bitmap
    }

    /**
     * Renders a crisp glucose sparkline for the configured range (1h..24h)
     * with target zone shading, 50..200 Y-axis scale (100 dashed), and adaptive time labels.
     */
    fun renderSparklineBitmap(
        points: List<GlucosePoint>,
        thresholds: AlarmThresholds,
        unit: GlucoseUnit,
        rangeHours: Int = 24,
        widthPx: Int = 720,
        heightPx: Int = 220,
        nowMs: Long = System.currentTimeMillis()
    ): Bitmap {
        val w = widthPx.coerceIn(320, 1400)
        val h = heightPx.coerceIn(140, 600)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val safeHours = ChartTimeScale.normalizeWidgetRangeHours(rangeHours)
        val windowMs = safeHours * 60L * 60L * 1000L
        val startMs = nowMs - windowMs
        val recent = points.filter { it.timestampMs >= startMs }.sortedBy { it.timestampMs }

        val padLeft = 58f
        val padRight = 22f
        val padTop = 16f
        val padBottom = 34f
        val chartW = w - padLeft - padRight
        val chartH = h - padTop - padBottom
        val axisBottomY = padTop + chartH

        val minVal = ChartTimeScale.WIDGET_Y_AXIS_MIN_MG_DL
        val maxVal = ChartTimeScale.WIDGET_Y_AXIS_MAX_MG_DL

        fun yFor(mgDl: Float): Float {
            val ratio = ((mgDl - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
            return padTop + chartH * (1f - ratio)
        }

        fun xFor(tsMs: Long): Float {
            val ratio = ((tsMs - startMs).toFloat() / windowMs.toFloat()).coerceIn(0f, 1f)
            return padLeft + chartW * ratio
        }

        // Target zone band (clamped into widget 50..200 scale)
        val yHigh = yFor(thresholds.highMgDl.toFloat())
        val yLow = yFor(thresholds.lowMgDl.toFloat())
        val bandPaint = Paint().apply {
            color = 0x2622C55E
            style = Paint.Style.FILL
        }
        canvas.drawRect(padLeft, yHigh, padLeft + chartW, yLow, bandPaint)

        // Subtle vertical grid lines + bottom X-axis + adaptive HH:mm time labels
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x2994A3B8
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x4D94A3B8
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF94A3B8.toInt()
            textSize = 18f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawLine(padLeft, padTop, padLeft, axisBottomY, axisPaint)
        canvas.drawLine(padLeft, axisBottomY, padLeft + chartW, axisBottomY, axisPaint)

        val ticks = ChartTimeScale.computeTicksForRangeHours(startMs, nowMs, safeHours)
        var lastLabelX = Float.NEGATIVE_INFINITY
        for (tickMs in ticks) {
            val x = xFor(tickMs)
            canvas.drawLine(x, padTop, x, axisBottomY + 5f, gridPaint)
            val labelX = x.coerceIn(padLeft + 24f, padLeft + chartW - 24f)
            if (labelX - lastLabelX >= 56f) {
                canvas.drawText(ChartTimeScale.formatTickHour(tickMs), labelX, h - 7f, timePaint)
                lastLabelX = labelX
            }
        }

        // Y-axis reference ticks & labels (50, 100, 150, 200 mg/dL); 100 line is prominently dashed
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF94A3B8.toInt()
            textSize = 17f
            textAlign = Paint.Align.RIGHT
        }
        val yFontOffset = (labelPaint.descent() - labelPaint.ascent()) / 2f - labelPaint.descent()
        val yGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val ref100DashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCE2E8F0.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
        }
        for (tickMgDl in ChartTimeScale.WIDGET_Y_AXIS_TICKS_MG_DL) {
            val ty = yFor(tickMgDl.toFloat())
            if (tickMgDl == ChartTimeScale.WIDGET_REFERENCE_LINE_MG_DL.toInt()) {
                canvas.drawLine(padLeft - 4f, ty, padLeft + chartW, ty, ref100DashPaint)
                labelPaint.color = 0xFFE2E8F0.toInt()
            } else {
                yGridPaint.color = when (tickMgDl) {
                    200 -> 0x45F59E0B
                    50 -> 0x40EF4444
                    else -> 0x3394A3B8
                }
                canvas.drawLine(padLeft - 4f, ty, padLeft + chartW, ty, yGridPaint)
                labelPaint.color = 0xFF94A3B8.toInt()
            }
            canvas.drawText(unit.formatValue(tickMgDl), padLeft - 8f, ty + yFontOffset, labelPaint)
        }

        // Dashed alarm threshold lines
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
        }
        dashPaint.color = 0x80F59E0B.toInt()
        canvas.drawLine(padLeft, yHigh, padLeft + chartW, yHigh, dashPaint)
        dashPaint.color = 0x80EF4444.toInt()
        canvas.drawLine(padLeft, yLow, padLeft + chartW, yLow, dashPaint)

        if (recent.isEmpty()) {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF64748B.toInt()
                textSize = 22f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Noch keine Verlaufsdaten (${safeHours}h)", padLeft + chartW / 2f, padTop + chartH / 2f + 8f, emptyPaint)
            return bitmap
        }

        // Polyline curve (break line across missing-data gaps > 45 min)
        val path = Path()
        var prevTs = Long.MIN_VALUE
        recent.forEachIndexed { idx, pt ->
            val x = xFor(pt.timestampMs)
            val y = yFor(pt.mgDl.toFloat())
            if (idx == 0 || (pt.timestampMs - prevTs) > ChartTimeScale.GAP_BREAK_MS) {
                path.moveTo(x, y)
            } else {
                path.lineTo(x, y)
            }
            prevTs = pt.timestampMs
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF38BDF8.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(path, linePaint)

        // Color-coded points (spaced cleanly for 24h density, always drawing the latest point)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        var lastDotX = Float.NEGATIVE_INFINITY
        recent.forEachIndexed { idx, pt ->
            val x = xFor(pt.timestampMs)
            val isLast = idx == recent.lastIndex
            if (!isLast && (x - lastDotX) < 10f) return@forEachIndexed
            lastDotX = x
            val y = yFor(pt.mgDl.toFloat())
            dotPaint.color = when {
                pt.mgDl <= thresholds.veryLowMgDl || pt.mgDl >= thresholds.veryHighMgDl -> 0xFFEF4444.toInt()
                pt.mgDl <= thresholds.lowMgDl || pt.mgDl >= thresholds.highMgDl -> 0xFFF59E0B.toInt()
                else -> 0xFF22C55E.toInt()
            }
            val radius = if (isLast) 7.5f else 3.5f
            canvas.drawCircle(x, y, radius, dotPaint)
            if (isLast) {
                val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.STROKE
                    strokeWidth = 2.5f
                }
                canvas.drawCircle(x, y, 8f, ring)
            }
        }
        return bitmap
    }
}
