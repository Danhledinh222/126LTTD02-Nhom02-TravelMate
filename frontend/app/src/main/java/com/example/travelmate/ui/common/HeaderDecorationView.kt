package com.example.travelmate.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/** Chỉ là hình trang trí; co giãn theo phần đầu trang thay vì theo số pixel màn hình cố định. */
class HeaderDecorationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val route = Path()
    private val density = resources.displayMetrics.density
    private val routeDash = DashPathEffect(floatArrayOf(4f * density, 8f * density), 0f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#146C79")
        canvas.drawCircle(w * 0.98f, h * 0.02f, w * 0.28f, paint)
        paint.color = Color.parseColor("#0E6470")
        canvas.drawCircle(-w * 0.02f, h * 0.97f, w * 0.27f, paint)

        route.reset()
        route.moveTo(w * 0.58f, h * 0.30f)
        route.cubicTo(w * 0.78f, h * 0.17f, w * 0.68f, h * 0.49f, w * 0.84f, h * 0.45f)
        route.cubicTo(w * 0.94f, h * 0.42f, w * 0.87f, h * 0.65f, w * 0.97f, h * 0.76f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * density
        paint.color = Color.parseColor("#39828A")
        paint.pathEffect = routeDash
        canvas.drawPath(route, paint)
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#EDA16D")
        canvas.drawCircle(w * 0.58f, h * 0.30f, 3.5f * density, paint)
        canvas.drawCircle(w * 0.97f, h * 0.76f, 4f * density, paint)
    }
}
