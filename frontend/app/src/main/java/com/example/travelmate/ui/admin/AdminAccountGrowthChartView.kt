package com.example.travelmate.ui.admin

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/** Draws only observations returned for the current month, including days with zero creations. */
class AdminAccountGrowthChartView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private var points = emptyList<Int>()
    fun show(daily: List<Int>, cumulative: Boolean) {
        points = if (cumulative) daily.runningFold(0, Int::plus).drop(1) else daily
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.isEmpty()) return
        val peak = max(1, points.max())
        ink.textSize = resources.getDimension(com.example.travelmate.R.dimen.admin_chart_label)
        ink.strokeWidth = density
        val left = ink.measureText(peak.toString()) + 8 * density
        val right = width - 12 * density
        val top = ink.textSize
        val bottom = height - ink.textSize - 8 * density
        if (right <= left || bottom <= top) return
        fun x(i: Int) = left + (right - left) * i / max(1, points.lastIndex)
        fun y(n: Int) = bottom - (bottom - top) * (n.toFloat() / peak)
        val levels = (0..minOf(4, peak)).map { (it.toLong() * peak / minOf(4, peak)).toInt() }
        for (level in levels) {
            ink.color = 0xFFDFECEA.toInt(); canvas.drawLine(left, y(level), right, y(level), ink)
            ink.color = AdminWidgets.MUTED; canvas.drawText(level.toString(), 0f, y(level), ink)
        }
        ink.strokeWidth = density * 2
        for (i in points.indices) {
            ink.color = AdminWidgets.TEAL
            if (i > 0) canvas.drawLine(x(i - 1), y(points[i - 1]), x(i), y(points[i]), ink)
            canvas.drawCircle(x(i), y(points[i]), density * 2.5f, ink)
            if (i == 0 || i == points.lastIndex || (i % 7 == 0 && points.lastIndex - i >= 3)) {
                val day = (i + 1).toString(); ink.color = AdminWidgets.MUTED
                canvas.drawText(day, x(i) - ink.measureText(day) / 2, height - density, ink)
            }
        }
    }
}
