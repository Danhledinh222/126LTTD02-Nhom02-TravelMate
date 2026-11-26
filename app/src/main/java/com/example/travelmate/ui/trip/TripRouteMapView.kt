package com.example.travelmate.ui.trip
import com.example.travelmate.domain.model.TripStop
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.example.travelmate.ui.profile.ProfileUi

/**
 * Chế độ xem canvas tùy chỉnh hiển thị bản đồ lộ trình chuyến đi cách điệu:
 * - Nền bờ biển/đất liền theo bảng màu xanh bạc hà và xanh mòng két của TravelMate
 * - Các nút lộ trình đánh số cho từng điểm dừng
 * - Đường nối nét đứt thể hiện thứ tự di chuyển
 * - Kiểu hiển thị riêng cho điểm đã ghé thăm và điểm dự kiến
 */
class TripRouteMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private var stops: List<TripStop> = emptyList()
    private var visitedIds: Set<String> = emptySet()
    var onStopClick: ((TripStop) -> Unit)? = null
    private val stopHitTargets = mutableListOf<Pair<RectF, TripStop>>()
    private var downX = 0f
    private var downY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        linePaint.style = Paint.Style.STROKE
        linePaint.color = ProfileUi.TEAL
        linePaint.strokeCap = Paint.Cap.ROUND
        linePaint.strokeJoin = Paint.Join.ROUND

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.isFakeBoldText = true
    }

    fun setStops(newStops: List<TripStop>, visited: Set<String>) {
        stops = newStops
        visitedIds = visited
        stopHitTargets.clear()
        contentDescription = "Sơ đồ hành trình. ${stops.size} địa điểm; chạm điểm dừng để xem chi tiết."
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        stopHitTargets.clear()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density

        // 1. Địa hình nền cách điệu (đất liền + bờ biển)
        bgPaint.style = Paint.Style.FILL
        bgPaint.color = Color.parseColor("#E4F2EE") // màu xanh bạc hà nhạt cho đất liền
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Vùng nước ở mép phải
        bgPaint.color = Color.parseColor("#D0EAE6")
        path.reset()
        path.moveTo(w * 0.72f, 0f)
        path.cubicTo(w * 0.68f, h * 0.35f, w * 0.78f, h * 0.65f, w * 0.74f, h)
        path.lineTo(w, h)
        path.lineTo(w, 0f)
        path.close()
        canvas.drawPath(path, bgPaint)

        // Đường sá/đường địa hình trang trí nhẹ
        linePaint.pathEffect = null
        linePaint.color = Color.parseColor("#FFFFFF")
        linePaint.strokeWidth = 3f * density
        path.reset()
        path.moveTo(0f, h * 0.25f)
        path.quadTo(w * 0.35f, h * 0.35f, w * 0.72f, h * 0.28f)
        canvas.drawPath(path, linePaint)

        path.reset()
        path.moveTo(w * 0.15f, h)
        path.quadTo(w * 0.45f, h * 0.6f, w * 0.75f, h * 0.8f)
        canvas.drawPath(path, linePaint)

        if (stops.isEmpty()) {
            textPaint.color = ProfileUi.MUTED
            textPaint.textSize = 13f * density
            canvas.drawText("Chưa có dữ liệu hành trình trên bản đồ", w / 2f, h / 2f, textPaint)
            return
        }

        // 2. Tạo các vị trí tọa độ mượt cho điểm dừng trong khung nhìn
        val pointCount = stops.size
        val points = mutableListOf<Pair<Float, Float>>()

        val padX = w * 0.16f
        val padY = h * 0.20f
        val usableW = w * 0.52f // giữ trong vùng đất liền
        val usableH = h * 0.60f

        for (i in 0 until pointCount) {
            val t = if (pointCount == 1) 0.5f else i.toFloat() / (pointCount - 1)
            // Phân bố theo đường cong chữ S dọc theo chiều cao
            val py = padY + t * usableH
            val offsetX = Math.sin(t * Math.PI * 1.5).toFloat() * (usableW * 0.35f)
            val px = (padX + usableW * 0.5f) + offsetX
            points.add(px to py)
        }

        // 3. Vẽ đường nối lộ trình (nét đứt màu xanh mòng két)
        if (points.size > 1) {
            path.reset()
            path.moveTo(points[0].first, points[0].second)
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val curr = points[i]
                val midX = (prev.first + curr.first) / 2f
                val midY = (prev.second + curr.second) / 2f
                path.quadTo(prev.first, midY, midX, midY)
                path.quadTo(curr.first, midY, curr.first, curr.second)
            }
            linePaint.strokeWidth = 3.5f * density
            linePaint.color = ProfileUi.TEAL
            linePaint.pathEffect = DashPathEffect(floatArrayOf(10f * density, 6f * density), 0f)
            canvas.drawPath(path, linePaint)
        }

        // 4. Vẽ các nút đánh số
        linePaint.pathEffect = null
        for (i in 0 until pointCount) {
            val (px, py) = points[i]
            val stop = stops[i]
            val isVisited = visitedIds.contains(stop.id)

            // Vòng sáng / bóng ngoài
            nodePaint.style = Paint.Style.FILL
            nodePaint.color = Color.parseColor("#330A5C6B")
            canvas.drawCircle(px, py, 17f * density, nodePaint)

            // Viền trắng của nút
            nodePaint.color = Color.WHITE
            canvas.drawCircle(px, py, 14f * density, nodePaint)

            // Tâm nút: xanh mòng két (hoặc xanh lá nếu đã ghé, màu san hô cho điểm đầu tiên)
            val nodeColor = when {
                i == 0 -> Color.parseColor("#C04B22")    // điểm bắt đầu màu san hô
                isVisited -> Color.parseColor("#2B7A3E") // điểm đã ghé màu xanh lá
                else -> ProfileUi.TEAL
            }
            nodePaint.color = nodeColor
            canvas.drawCircle(px, py, 11f * density, nodePaint)

            // Nhãn số thứ tự
            textPaint.color = Color.WHITE
            textPaint.textSize = 10f * density
            val numY = py - ((textPaint.descent() + textPaint.ascent()) / 2f)
            canvas.drawText("${i + 1}", px, numY, textPaint)

            // Nhãn tên địa điểm ngắn
            val label = stop.title.take(16)
            textPaint.color = ProfileUi.INK
            textPaint.textSize = 10.5f * density
            // Luân phiên đặt nhãn trên/dưới nút để tránh chồng lên nhãn liền kề
            val labelY = if (i % 2 == 1) py - 20f * density else py + 24f * density

            // Nền nhãn dạng viên thuốc
            val textWidth = textPaint.measureText(label)
            val pillRect = RectF(
                px - textWidth / 2f - 6f * density,
                labelY - 12f * density,
                px + textWidth / 2f + 6f * density,
                labelY + 4f * density
            )
            nodePaint.color = Color.parseColor("#E6FFFFFF")
            canvas.drawRoundRect(pillRect, 6f * density, 6f * density, nodePaint)

            canvas.drawText(label, px, labelY, textPaint)

            val hitRect = RectF(
                minOf(px - 24f * density, pillRect.left),
                minOf(py - 24f * density, pillRect.top),
                maxOf(px + 24f * density, pillRect.right),
                maxOf(py + 24f * density, pillRect.bottom)
            )
            stopHitTargets.add(hitRect to stop)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onStopClick == null || stops.isEmpty()) return super.onTouchEvent(event)
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                val dx = Math.abs(event.x - downX)
                val dy = Math.abs(event.y - downY)
                if (dx <= touchSlop && dy <= touchSlop) {
                    val clicked = stopHitTargets.firstOrNull { (rect, _) -> rect.contains(event.x, event.y) }?.second
                    if (clicked != null) {
                        performClick()
                        onStopClick?.invoke(clicked)
                        return true
                    }
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
