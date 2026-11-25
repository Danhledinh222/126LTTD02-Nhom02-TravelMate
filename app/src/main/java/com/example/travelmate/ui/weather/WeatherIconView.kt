package com.example.travelmate.ui.weather

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.data.local.seed.*
import com.example.travelmate.data.remote.weather.*
import com.example.travelmate.data.repository.*
import com.example.travelmate.domain.model.*
import com.example.travelmate.domain.logic.*

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** Biểu tượng thời tiết vector dùng được ngoại tuyến; không tải ảnh từ xa và không phụ thuộc emoji/phông chữ. */
class WeatherIconView(context: Context) : View(context) {
    var conditionId: Int? = null
        set(value) { field = value; invalidate() }
    var night: Boolean = false
        set(value) { field = value; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        canvas.save()
        canvas.translate((width - size) / 2, (height - size) / 2)
        canvas.scale(size / 64f, size / 64f)
        val code = conditionId ?: 804
        val rain = code in 200..599
        val cloud = code != 800
        paint.style = Paint.Style.FILL
        paint.color = if (night) Color.rgb(109, 138, 160) else Color.rgb(255, 192, 71)
        canvas.drawCircle(if (cloud) 24f else 32f, if (cloud) 24f else 32f, if (cloud) 13f else 16f, paint)
        if (!cloud && !night) {
            paint.strokeWidth = 3f; paint.strokeCap = Paint.Cap.ROUND
            for (i in 0..7) {
                canvas.save(); canvas.rotate(i * 45f, 32f, 32f)
                canvas.drawLine(32f, 7f, 32f, 11f, paint); canvas.restore()
            }
        }
        if (cloud) {
            paint.color = Color.rgb(139, 181, 191)
            canvas.drawCircle(24f, 34f, 11f, paint)
            canvas.drawCircle(36f, 29f, 14f, paint)
            canvas.drawCircle(48f, 37f, 10f, paint)
            canvas.drawRoundRect(15f, 34f, 56f, 46f, 6f, 6f, paint)
            if (rain) {
                paint.color = Color.rgb(18, 135, 167); paint.strokeWidth = 3f; paint.strokeCap = Paint.Cap.ROUND
                for (x in listOf(23f, 35f, 47f)) canvas.drawLine(x, 51f, x - 3f, 57f, paint)
            }
            if (code in 600..699) {
                paint.color = Color.WHITE
                for (x in listOf(23f, 35f, 47f)) canvas.drawCircle(x, 53f, 2f, paint)
            }
        }
        canvas.restore()
    }
}
