package com.example.travelmate.ui.admin

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.example.travelmate.data.repository.AdminRepository

class AdminAccountGrowthChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0A5C6B.toInt() // Màu xanh mòng két đậm của thương hiệu
        strokeWidth = dpToPx(2.5f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0A5C6B.toInt()
        style = Paint.Style.FILL
    }

    private val pointInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE0EEEC.toInt()
        strokeWidth = dpToPx(1f)
        style = Paint.Style.STROKE
    }

    private val yLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF547777.toInt()
        textSize = dpToPx(11f)
        textAlign = Paint.Align.LEFT
    }

    private val xLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF547777.toInt()
        textSize = dpToPx(11f)
        textAlign = Paint.Align.CENTER
    }

    // Dữ liệu động từ repository
    private val dataPoints = AdminRepository.from(context).getAccountGrowth()

    private fun dpToPx(dp: Float): Float = dp * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (dataPoints.isEmpty()) return

        val paddingL = dpToPx(28f)
        val paddingR = dpToPx(16f)
        val paddingT = dpToPx(14f)
        val paddingB = dpToPx(26f)

        val chartWidth = width - paddingL - paddingR
        val chartHeight = height - paddingT - paddingB

        if (chartWidth <= 0 || chartHeight <= 0) return

        val maxY = 4f
        val pointsCount = dataPoints.size
        val stepX = chartWidth / (pointsCount - 1).coerceAtLeast(1)

        // Vẽ 5 đường lưới ngang với nhãn trục Y là 4, 3, 2, 1, 0
        for (i in 0..4) {
            val y = paddingT + chartHeight - (i / 4f) * chartHeight
            canvas.drawLine(paddingL, y, paddingL + chartWidth, y, gridPaint)
            canvas.drawText(i.toString(), dpToPx(4f), y + dpToPx(4f), yLabelPaint)
        }

        // Tạo đường cong và vùng tô
        val path = Path()
        val fillPath = Path()
        val coords = mutableListOf<Pair<Float, Float>>()

        dataPoints.forEachIndexed { index, pair ->
            val x = paddingL + index * stepX
            val yValue = pair.second.toFloat()
            val y = paddingT + chartHeight - (yValue / maxY) * chartHeight
            coords.add(x to y)

            if (index == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, paddingT + chartHeight)
                fillPath.lineTo(x, y)
            } else {
                val prev = coords[index - 1]
                val midX = (prev.first + x) / 2
                path.cubicTo(midX, prev.second, midX, y, x, y)
                fillPath.cubicTo(midX, prev.second, midX, y, x, y)
            }

            // Vẽ nhãn trục X
            canvas.drawText(pair.first, x, height - dpToPx(6f), xLabelPaint)
        }

        val last = coords.last()
        fillPath.lineTo(last.first, paddingT + chartHeight)
        fillPath.close()

        // Tô chuyển sắc xanh mòng két dịu
        fillPaint.shader = LinearGradient(
            0f, paddingT,
            0f, paddingT + chartHeight,
            0x40DFF3F0.toInt(),
            0x05DFF3F0.toInt(),
            Shader.TileMode.CLAMP
        )

        canvas.drawPath(fillPath, fillPaint)
        canvas.drawPath(path, linePaint)

        // Vẽ các vòng tròn cho điểm dữ liệu (vòng ngoài xanh mòng két, vòng trong màu trắng)
        coords.forEach { (x, y) ->
            canvas.drawCircle(x, y, dpToPx(4.5f), pointPaint)
            canvas.drawCircle(x, y, dpToPx(2.5f), pointInnerPaint)
        }
    }
}
