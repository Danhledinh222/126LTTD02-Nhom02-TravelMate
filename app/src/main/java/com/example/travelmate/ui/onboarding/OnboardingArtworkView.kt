package com.example.travelmate.ui.onboarding

import com.example.travelmate.R
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import kotlin.math.roundToInt

/** Các phần tử gốc được bố trí độc lập trong hệ tọa độ hình minh họa Figma rộng 440px. */
class OnboardingArtworkView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {
    private data class Placement(
        val view: View, val x: Float, val y: Float, val width: Float, val height: Float,
        val radius: Float = 0f, val color: Int? = null, val textSize: Float? = null
    )

    private val placements = mutableListOf<Placement>()
    private val entranceViews = mutableListOf<View>()
    private var page = 0
    private var artworkScale = 1f
    private var entrancePending = false
    private var availableHeight = Int.MAX_VALUE

    /** Giới hạn chiều cao do khung nhìn cuộn cung cấp sau khi đo nội dung văn bản gốc. */
    fun setHeightBudget(height: Int) {
        availableHeight = height.coerceAtLeast(0)
    }

    init {
        clipChildren = true
        clipToPadding = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setPage(0)
    }

    fun setPage(index: Int) {
        stopAnimations()
        page = index.coerceIn(0, 2)
        removeAllViews()
        placements.clear()
        entranceViews.clear()
        when (page) {
            0 -> explore()
            1 -> plan()
            else -> memories()
        }
        requestLayout()
    }

    private fun color(id: Int) = ContextCompat.getColor(context, id)

    private fun place(
        view: View, x: Float, y: Float, width: Float, height: Float,
        radius: Float = 0f, fill: Int? = null, textSize: Float? = null,
        entrance: Boolean = false
    ): View {
        // Mọi giá trị y đều dùng gốc tọa độ màn hình Figma; hình minh họa bắt đầu tại y=110.
        placements += Placement(view, x, y - 110f, width, height, radius, fill, textSize)
        view.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        view.elevation = 0f
        addView(view, LayoutParams(0, 0))
        if (entrance) entranceViews += view
        return view
    }

    private fun shape(x: Float, y: Float, w: Float, h: Float, radius: Float, fill: Int) =
        place(View(context), x, y, w, h, radius, color(fill))

    private fun label(
        text: String, x: Float, y: Float, w: Float, h: Float, size: Float,
        ink: Int, font: Int = R.font.inter_semibold, fill: Int? = null,
        radius: Float = 0f, gravity: Int = Gravity.CENTER, entrance: Boolean = false
    ): TextView {
        val view = TextView(context).apply {
            this.text = text
            setTextColor(color(ink))
            typeface = ResourcesCompat.getFont(context, font)
            includeFontPadding = false
            this.gravity = gravity
        }
        place(view, x, y, w, h, radius, fill?.let(::color), size, entrance)
        return view
    }

    private fun sparkle(x: Float, y: Float, size: Float, ink: Int) {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = color(ink) }
        val path = android.graphics.Path()
        val view = object : View(context) {
            override fun onDraw(canvas: android.graphics.Canvas) {
                val w = width.toFloat()
                val h = height.toFloat()
                path.reset()
                path.moveTo(w / 2f, 0f)
                path.quadTo(w * 0.61f, h * 0.39f, w, h / 2f)
                path.quadTo(w * 0.61f, h * 0.61f, w / 2f, h)
                path.quadTo(w * 0.39f, h * 0.61f, 0f, h / 2f)
                path.quadTo(w * 0.39f, h * 0.39f, w / 2f, 0f)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
        place(view, x, y, size, size)
    }

    private fun photo(resource: Int, x: Float, y: Float, w: Float, h: Float, radius: Float): ImageView {
        val view = ImageView(context).apply {
            setImageResource(resource)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
        }
        place(view, x, y, w, h, radius, color(R.color.onboarding_white), entrance = true)
        return view
    }

    private fun explore() {
        shape(-70f, 520f, 175f, 175f, 88f, R.color.onboarding_mint)
        shape(255f, 92f, 210f, 210f, 105f, R.color.onboarding_memories_yellow)
        photo(R.drawable.onboarding_01_explore, 22f, 144f, 396f, 415f, 26f)
        label(context.getString(R.string.onboarding_explore_badge), 42f, 163f, 189f, 35f, 11f,
            R.color.onboarding_explore_arrow, R.font.inter_bold, R.color.onboarding_white, 18f)
        shape(357f, 112f, 54f, 54f, 27f, R.color.onboarding_explore_sun)
        sparkle(369f, 124f, 30f, R.color.onboarding_white)
        place(View(context), 42f, 499f, 356f, 99f, 20f, color(R.color.onboarding_white), entrance = true)
        shape(58f, 519f, 55f, 55f, 28f, R.color.onboarding_mint)
        label("↗", 58f, 519f, 55f, 55f, 29f, R.color.onboarding_explore_arrow, R.font.inter_regular)
        label(context.getString(R.string.onboarding_explore_card_title), 124f, 523f, 248f, 29f, 17f,
            R.color.onboarding_explore_title, R.font.inter_bold, gravity = Gravity.CENTER_VERTICAL)
        label(context.getString(R.string.onboarding_explore_card_subtitle), 124f, 554f, 245f, 21f, 12f,
            R.color.onboarding_explore_body, R.font.inter_medium, gravity = Gravity.CENTER_VERTICAL)
        // Các nhãn và biểu tượng của thẻ xuất hiện cùng nền như một khối.
        entranceViews += childrenAfterPhotoCard()
    }

    private fun childrenAfterPhotoCard(): List<View> = placements.takeLast(4).map { it.view }

    private fun plan() {
        shape(-64f, 117f, 206f, 206f, 103f, R.color.onboarding_plan_mint)
        shape(340f, 97f, 144f, 144f, 72f, R.color.onboarding_plan_lime)
        photo(R.drawable.onboarding_02_plan, 58f, 172f, 324f, 338f, 28f)
        label(context.getString(R.string.onboarding_plan_badge), 35f, 213f, 165f, 51f, 12f,
            R.color.onboarding_plan_badge, R.font.inter_bold, R.color.onboarding_white, 16f, entrance = true)
        label(context.getString(R.string.onboarding_plan_card), 18f, 399f, 156f, 78f, 12f,
            R.color.onboarding_plan_card, R.font.inter_semibold, R.color.onboarding_white, 18f, entrance = true)
        label(context.getString(R.string.onboarding_plan_pill), 114f, 493f, 212f, 37f, 10f,
            R.color.onboarding_plan_pill, R.font.inter_semibold, R.color.onboarding_plan_mint, 19f, entrance = true)
    }

    private fun memories() {
        shape(-100f, 180f, 265f, 265f, 133f, R.color.onboarding_memories_mint)
        shape(327f, 80f, 182f, 182f, 91f, R.color.onboarding_memories_yellow)
        // Ảnh thật, không phải ảnh chụp màn hình đã làm phẳng; khung trắng vẫn là view gốc.
        place(View(context), 19f, 169f, 362f, 402f, 10f, color(R.color.onboarding_white), entrance = true).rotation = -2f
        photo(R.drawable.onboarding_03_memories, 25f, 175f, 350f, 390f, 6f).rotation = -2f
        shape(177f, 152f, 88f, 24f, 2f, R.color.onboarding_memories_tape).rotation = -5f
        shape(114f, 532f, 80f, 22f, 2f, R.color.onboarding_memories_lower_tape).rotation = 4f
        sparkle(363f, 124f, 48f, R.color.onboarding_memories_sun)
        label(context.getString(R.string.onboarding_memories_label), 35f, 205f, 140f, 34f, 10f,
            R.color.onboarding_memories_label, R.font.inter_bold, R.color.onboarding_white, 17f)
        place(View(context), 270f, 255f, 130f, 65f, 16f, color(R.color.onboarding_white), entrance = true)
        label(context.getString(R.string.onboarding_memories_card_title), 280f, 267f, 110f, 20f, 11f,
            R.color.onboarding_memories_label, R.font.inter_bold)
        label(context.getString(R.string.onboarding_memories_card_subtitle), 280f, 290f, 110f, 17f, 10f,
            R.color.onboarding_memories_body, R.font.inter_regular)
        entranceViews += placements.takeLast(2).map { it.view }
        label(context.getString(R.string.onboarding_memories_pill), 240f, 514f, 173f, 34f, 10f,
            R.color.onboarding_memories_pill, R.font.inter_semibold, R.color.onboarding_memories_mint, 17f, entrance = true)
        label(context.getString(R.string.onboarding_memories_yellow_pill), 25f, 557f, 205f, 24f, 9f,
            R.color.onboarding_memories_label, R.font.inter_bold, R.color.onboarding_memories_lower_tape, 12f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        // Giới hạn kích thước hình minh họa trên máy tính bảng/màn hình ngang; văn bản vẫn dùng sp và tự dàn lại bình thường.
        val artHeight = when (page) { 0 -> 490f; 1 -> 450f; else -> 485f }
        val naturalWidth = minOf(width.toFloat(), 440f * resources.displayMetrics.density)
        // Thu vừa toàn bộ bố cục, không chỉ ảnh. Với cửa sổ rất thấp, giữ hình minh họa
        // nhỏ nhưng dễ nhìn và chỉ cho nội dung cuộn, không cho phần cuối trang cuộn.
        val heightBudget = maxOf(availableHeight.toFloat(), 120f * resources.displayMetrics.density)
        artworkScale = minOf(naturalWidth / 440f, heightBudget / artHeight)
        val artWidth = 440f * artworkScale
        val left = (width - artWidth) / 2f
        placements.forEach { item ->
            val params = item.view.layoutParams as LayoutParams
            params.width = (item.width * artworkScale).roundToInt()
            params.height = (item.height * artworkScale).roundToInt()
            params.leftMargin = (left + item.x * artworkScale).roundToInt()
            params.topMargin = (item.y * artworkScale).roundToInt()
            item.view.layoutParams = params
            if (item.color != null) {
                item.view.background = GradientDrawable().apply {
                    setColor(item.color)
                    cornerRadius = item.radius * artworkScale
                }
            }
            if (item.textSize != null && item.view is TextView) {
                // Chú thích của hình minh họa co giãn theo hình, không theo văn bản chính.
                item.view.setTextSize(TypedValue.COMPLEX_UNIT_PX, item.textSize * artworkScale)
            }
            item.view.measure(MeasureSpec.makeMeasureSpec(params.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(params.height, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(width, (artHeight * artworkScale).roundToInt())
    }

    fun animateEntrance() {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return
        if (width == 0) {
            entrancePending = true
            return
        }
        entranceViews.forEachIndexed { index, view ->
            view.alpha = 0f
            view.translationY = 24f * artworkScale
            view.scaleX = 0.96f
            view.scaleY = 0.96f
            // Các phần của thẻ dùng chung độ trễ để nhãn không tách rời khỏi thẻ.
            val delay = if (index == 0) 0L else 80L
            view.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(delay).setDuration(450L)
                .setInterpolator(OvershootInterpolator(0.7f)).start()
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (entrancePending) {
            entrancePending = false
            animateEntrance()
        }
    }

    fun stopAnimations() {
        entrancePending = false
        placements.forEach { item ->
            item.view.animate().cancel()
            item.view.alpha = 1f
            item.view.translationY = 0f
            item.view.scaleX = 1f
            item.view.scaleY = 1f
        }
    }

    override fun onDetachedFromWindow() {
        stopAnimations()
        super.onDetachedFromWindow()
    }
}
