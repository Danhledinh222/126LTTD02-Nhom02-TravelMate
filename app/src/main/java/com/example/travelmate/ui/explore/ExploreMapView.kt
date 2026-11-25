package com.example.travelmate.ui.explore

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/** Bản đồ Đà Nẵng chỉ mang tính minh họa. Nhãn và thao tác là các view gốc trong explore_nearby. */
class ExploreMapView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#E1EFDF")
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.color = Color.parseColor("#B7E3E1")
        canvas.drawRect(w * .74f, 0f, w, h, paint)
        paint.color = Color.parseColor("#C3E3DF")
        path.reset()
        path.moveTo(w * .43f, 0f)
        path.cubicTo(w * .40f, h * .2f, w * .57f, h * .35f, w * .49f, h * .6f)
        path.lineTo(w * .56f, h)
        path.lineTo(w * .47f, h)
        path.cubicTo(w * .42f, h * .42f, w * .45f, h * .4f, w * .36f, 0f)
        path.close()
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.color = Color.WHITE
        paint.strokeWidth = 7f * d
        paint.strokeCap = Paint.Cap.ROUND
        fun road(vararg points: Float) {
            path.reset()
            path.moveTo(points[0] * w, points[1] * h)
            for (i in 2 until points.size step 2) path.lineTo(points[i] * w, points[i + 1] * h)
            canvas.drawPath(path, paint)
        }
        road(-.05f, .28f, .27f, .38f, .72f, .28f)
        road(.02f, .66f, .31f, .50f, .77f, .62f)
        road(.17f, -.1f, .23f, .34f, .13f, .83f)
        road(.62f, -.1f, .61f, .36f, .68f, .84f)
        paint.strokeWidth = 3f * d
        road(0f, .1f, .38f, .15f)
        road(.04f, .46f, .38f, .59f)
        road(.32f, 0f, .33f, .8f)
        paint.style = Paint.Style.FILL
        listOf(Triple(.25f, .29f, "#F05A4A"), Triple(.39f, .50f, "#0A5C6B"),
            Triple(.60f, .28f, "#0A5C6B"), Triple(.64f, .52f, "#F05A4A")).forEach { (x, y, color) ->
            paint.color = Color.WHITE
            canvas.drawCircle(w * x, h * y, 16f * d, paint)
            paint.color = Color.parseColor(color)
            canvas.drawCircle(w * x, h * y, 13f * d, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(w * x, h * y - 2f * d, 4f * d, paint)
            path.reset()
            path.moveTo(w * x - 3f * d, h * y + 1f * d)
            path.lineTo(w * x + 3f * d, h * y + 1f * d)
            path.lineTo(w * x, h * y + 7f * d)
            path.close()
            canvas.drawPath(path, paint)
        }
    }
}
