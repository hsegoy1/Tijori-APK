package com.tijori.app.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.tijori.app.data.DayRhythmPoint
import kotlin.math.max

object WidgetChartBitmaps {
    private val COLOR_FREE = Color.parseColor("#6FB98F")
    private val COLOR_COMMITTED = Color.parseColor("#E0A84E")
    private val COLOR_CARD = Color.parseColor("#E07A55")
    private val COLOR_MUTED = Color.parseColor("#323A44")

    /**
     * Renders the proportional Tijori Shelf bar (Free | Rent | Card) with minimum visible width for small segments.
     */
    fun renderTijoriShelf(
        freeCash: Double,
        unpaidRent: Double,
        cardDue: Double,
        widthPx: Int = 560,
        heightPx: Int = 26
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = heightPx / 2f

        val free = max(0.0, freeCash)
        val rent = max(0.0, unpaidRent)
        val card = max(0.0, cardDue)
        val total = free + rent + card
        if (total <= 0.5) {
            paint.color = COLOR_MUTED
            canvas.drawRoundRect(RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat()), r, r, paint)
            return bmp
        }

        val segs = mutableListOf<Pair<Double, Int>>()
        if (free > 0.5) segs.add(free to COLOR_FREE)
        if (rent > 0.5) segs.add(rent to COLOR_COMMITTED)
        if (card > 0.5) segs.add(card to COLOR_CARD)

        val gap = 6f
        val usableW = widthPx - gap * (segs.size - 1).coerceAtLeast(0)
        val minW = 18f // guarantees small rent/card segments stay clearly visible (~6dp)

        val rawWidths = segs.map { (v, _) -> ((v / total) * usableW).toFloat() }
        val adjusted = rawWidths.map { max(minW, it) }.toMutableList()
        val sumAdj = adjusted.sum()
        if (sumAdj > usableW && sumAdj > 0f) {
            val scale = usableW / sumAdj
            for (i in adjusted.indices) adjusted[i] *= scale
        }

        var x = 0f
        for (i in segs.indices) {
            paint.color = segs[i].second
            val w = adjusted[i]
            canvas.drawRoundRect(RectF(x, 0f, x + w, heightPx.toFloat()), r, r, paint)
            x += w + gap
        }
        return bmp
    }

    /**
     * Renders the calm 7-day dot strip for the weekly panel inside the scrollable Finance Radar widget.
     */
    fun render7DayDots(
        points: List<DayRhythmPoint>,
        widthPx: Int = 560,
        heightPx: Int = 26
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = COLOR_FREE
        }

        val cy = heightPx / 2f
        val radius = 8f
        val spacing = 36f
        var cx = radius + 2f

        for (pt in points.take(7)) {
            when (pt.status) {
                "HEAVY" -> {
                    fillPaint.color = COLOR_COMMITTED
                    canvas.drawCircle(cx, cy, radius, fillPaint)
                }
                "LIGHT" -> {
                    fillPaint.color = COLOR_FREE
                    canvas.drawCircle(cx, cy, radius, fillPaint)
                }
                "NO_SPEND" -> {
                    canvas.drawCircle(cx, cy, radius - 1.5f, strokePaint)
                }
                else -> {
                    fillPaint.color = COLOR_MUTED
                    canvas.drawCircle(cx, cy, radius * 0.75f, fillPaint)
                }
            }
            cx += spacing
        }
        return bmp
    }
}
