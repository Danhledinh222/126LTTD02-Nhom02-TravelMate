package com.example.travelmate.ui.onboarding

import com.example.travelmate.R
import com.example.travelmate.data.local.preferences.OnboardingStore
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.ui.MainActivity
import com.example.travelmate.ui.auth.AuthActivity
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import kotlin.math.abs
import kotlin.math.roundToInt

class OnboardingActivity : AppCompatActivity() {
    companion object {
        const val KEY_PAGE = "onboarding_page"
    }

    private data class Page(
        val topic: Int, val title: Int, val description: Int,
        val background: Int, val titleColor: Int, val bodyColor: Int,
        val topicColor: Int, val actionColor: Int
    )

    private val pages = listOf(
        Page(R.string.onboarding_explore_topic, R.string.onboarding_explore_title,
            R.string.onboarding_explore_description, R.color.onboarding_explore_background,
            R.color.onboarding_explore_title, R.color.onboarding_explore_body,
            R.color.onboarding_explore_topic, R.color.onboarding_explore_action),
        Page(R.string.onboarding_plan_topic, R.string.onboarding_plan_title,
            R.string.onboarding_plan_description, R.color.onboarding_plan_background,
            R.color.onboarding_plan_title, R.color.onboarding_plan_body,
            R.color.onboarding_plan_topic, R.color.onboarding_action),
        Page(R.string.onboarding_memories_topic, R.string.onboarding_memories_title,
            R.string.onboarding_memories_description, R.color.onboarding_memories_background,
            R.color.onboarding_memories_title, R.color.onboarding_memories_body,
            R.color.onboarding_memories_topic, R.color.onboarding_action)
    )
    private var page = 0
    private var transitioning = false
    private var pageAnimator: AnimatorSet? = null
    private var leaving = false
    private lateinit var store: OnboardingStore
    private lateinit var scroll: OnboardingScrollView
    private lateinit var pageView: View
    private lateinit var artwork: OnboardingArtworkView
    private lateinit var title: OnboardingTitleView
    private lateinit var topic: TextView
    private lateinit var description: TextView
    private lateinit var next: TextView
    private lateinit var dots: LinearLayout
    private lateinit var footer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = OnboardingStore(this)
        if (store.isCompleted()) {
            if (AuthRepository.from(this).isSignedIn()) {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
                finish()
            } else {
                openAuth(markCompleted = false)
            }
            return
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContentView(R.layout.activity_onboarding)
        scroll = findViewById(R.id.onboarding_scroll)
        pageView = findViewById(R.id.onboarding_page)
        artwork = findViewById(R.id.onboarding_artwork)
        title = findViewById(R.id.onboarding_title)
        topic = findViewById(R.id.onboarding_topic)
        description = findViewById(R.id.onboarding_description)
        next = findViewById(R.id.onboarding_next)
        dots = findViewById(R.id.onboarding_dots)
        footer = findViewById(R.id.onboarding_footer)
        page = (savedInstanceState?.getInt(KEY_PAGE) ?: 0).coerceIn(0, 2)
        val wordmark = findViewById<TextView>(R.id.onboarding_wordmark)
        // Áp dụng các kiểu chữ được đóng gói sau khi AppCompat tạo view: kiểu chữ chung của ứng dụng
        // nếu không sẽ ghi đè android:fontFamily trên các TextView này.
        val bold = androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter_bold)
        val regular = androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter_regular)
        wordmark.typeface = bold
        title.typeface = bold
        topic.typeface = bold
        description.typeface = regular
        findViewById<TextView>(R.id.onboarding_skip).typeface = regular
        next.typeface = androidx.core.content.res.ResourcesCompat.getFont(this, R.font.inter_semibold)
        val brand = android.text.SpannableString(getString(R.string.onboarding_brand))
        brand.setSpan(android.text.style.ForegroundColorSpan(color(R.color.onboarding_brand_coral)),
            6, brand.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        wordmark.text = brand
        ViewCompat.setAccessibilityHeading(title, true)
        findViewById<View>(R.id.onboarding_skip).setOnClickListener { openAuth() }
        next.setOnClickListener {
            if (!transitioning && !leaving) {
                if (page == 2) openAuth() else navigate(page + 1)
            }
        }
        scroll.onHorizontalSwipe = { direction -> navigate(page + direction) }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.onboarding_root)) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(findViewById(R.id.onboarding_root))
        footer.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) configureFooter()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (page > 0) navigate(page - 1) else finish()
            }
        })
        render()
        if (savedInstanceState == null) startEntrance()
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun motionEnabled() = (android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()) &&
        !(getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled

    private fun render() {
        val item = pages[page]
        findViewById<View>(R.id.onboarding_root).setBackgroundColor(color(item.background))
        topic.setText(item.topic)
        title.setText(item.title)
        description.setText(item.description)
        title.textSize = if (page == 0) 36f else 35f
        title.setTextColor(color(item.titleColor))
        topic.setTextColor(color(item.topicColor))
        description.setTextColor(color(item.bodyColor))
        findViewById<TextView>(R.id.onboarding_skip).setTextColor(color(item.bodyColor))
        artwork.setPage(page)
        next.setText(if (page == 2) R.string.onboarding_start else R.string.onboarding_next)
        next.contentDescription = if (page == 2) getString(R.string.onboarding_start_accessibility)
            else getString(R.string.onboarding_next_accessibility, page + 2)
        val buttonShape = GradientDrawable().apply {
            setColor(color(item.actionColor))
            cornerRadius = dp(18).toFloat()
        }
        next.background = RippleDrawable(android.content.res.ColorStateList.valueOf(0x28FFFFFF), buttonShape, null)
        dots.removeAllViews()
        pages.forEachIndexed { index, dotPage ->
            val target = android.widget.FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                isSelected = index == page
                contentDescription = getString(R.string.onboarding_dot_accessibility,
                    index + 1, getString(dotPage.title).replace('\n', ' '))
                background = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
                    .let { attrs -> attrs.getDrawable(0).also { attrs.recycle() } }
                setOnClickListener { navigate(index) }
            }
            val dot = View(this).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                background = GradientDrawable().apply {
                    setColor(color(if (index == page) item.actionColor else R.color.onboarding_dot_inactive))
                    cornerRadius = dp(4).toFloat()
                }
            }
            target.addView(dot, android.widget.FrameLayout.LayoutParams(dp(if (index == page) 30 else 8), dp(8), Gravity.CENTER))
            dots.addView(target, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        configureFooter()
    }

    private fun configureFooter() {
        // Phần cuối trang Figma đặt cạnh nhau sẽ chuyển thành cột khi phông chữ hoặc chiều rộng khả dụng yêu cầu.
        val actionWidth = dp(if (page == 2) 189 else 178)
        val available = footer.width - footer.paddingLeft - footer.paddingRight
        val textNeeds = next.paint.measureText(next.text.toString()) + dp(40)
        val horizontal = page != 0 && available >= dp(144) + maxOf(actionWidth.toFloat(), textNeeds) + dp(8)
        val orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        footer.orientation = orientation
        footer.setPadding(dp(28), dp(8), dp(28), dp(16))
        val dotParams = LinearLayout.LayoutParams(if (horizontal) 0 else ViewGroup.LayoutParams.WRAP_CONTENT,
            dp(48), if (horizontal) 1f else 0f).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val buttonParams = LinearLayout.LayoutParams(if (horizontal) maxOf(actionWidth, textNeeds.roundToInt())
            else ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Tránh bố trí lại nhiều lần khi listener thay đổi bố cục được gọi.
        val oldDots = dots.layoutParams as LinearLayout.LayoutParams
        val oldNext = next.layoutParams as LinearLayout.LayoutParams
        if (oldDots.width != dotParams.width || oldDots.weight != dotParams.weight || oldDots.gravity != dotParams.gravity) {
            dots.layoutParams = dotParams
        }
        if (oldNext.width != buttonParams.width) next.layoutParams = buttonParams
        dots.gravity = if (horizontal) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
        next.minimumHeight = dp(if (page == 1) 60 else 58)
    }

    @Suppress("DEPRECATION")
    private fun announce(text: CharSequence) {
        title.announceForAccessibility(text)
    }

    private fun navigate(target: Int) {
        if (leaving || transitioning || target !in pages.indices || target == page) return
        stopEntrance()
        val direction = if (target > page) 1 else -1
        if (!motionEnabled()) {
            page = target
            render()
            scroll.scrollTo(0, 0)
            announce(title.text)
            return
        }
        val prevBg = color(pages[page].background)
        // Lưu trang đích ngay để việc tạo lại không làm mất thao tác Tiếp/Quay lại.
        page = target
        val newBg = color(pages[page].background)
        render()
        scroll.scrollTo(0, 0)
        transitioning = true
        next.isEnabled = false
        pageView.translationX = dp(20).toFloat() * direction
        val root = findViewById<View>(R.id.onboarding_root)
        root.setBackgroundColor(prevBg)
        val bgAnim = ValueAnimator.ofArgb(prevBg, newBg).apply {
            addUpdateListener { animator -> root.setBackgroundColor(animator.animatedValue as Int) }
        }
        pageAnimator = AnimatorSet().apply {
            playTogether(
                bgAnim,
                ObjectAnimator.ofFloat(pageView, View.ALPHA, 0.3f, 1f),
                ObjectAnimator.ofFloat(pageView, View.TRANSLATION_X, 0f)
            )
            duration = 220L
            interpolator = DecelerateInterpolator()
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (pageAnimator !== animation) return
                    pageAnimator = null
                    transitioning = false
                    next.isEnabled = true
                    if (!leaving) announce(title.text)
                }
            })
        }
        // Dùng một hiệu ứng xuất hiện đồng bộ, thay vì ẩn nội dung lần nữa sau khi trang mờ dần.
        startEntrance()
        pageAnimator?.start()
    }

    private fun startEntrance() {
        if (!motionEnabled()) return
        artwork.animateEntrance()
        topic.alpha = 0f
        topic.translationY = dp(10).toFloat()
        topic.animate().alpha(1f).translationY(0f).setStartDelay(60L).setDuration(240L).start()
        title.alpha = 0f
        title.animate().alpha(1f).setStartDelay(100L).setDuration(240L).start()
        title.animateEntrance(100L)
        description.alpha = 0f
        description.translationY = dp(10).toFloat()
        description.animate().alpha(1f).translationY(0f).setStartDelay(180L).setDuration(240L).start()
    }

    private fun stopEntrance() {
        artwork.stopAnimations()
        title.stopAnimations()
        listOf(topic, title, description).forEach {
            it.animate().cancel()
            it.alpha = 1f
            it.translationY = 0f
        }
    }

    private fun openAuth(markCompleted: Boolean = true) {
        if (leaving) return
        leaving = true
        if (markCompleted) store.complete()
        val intent = Intent(this, AuthActivity::class.java)
        if (markCompleted && motionEnabled()) {
            val options = ActivityOptions.makeCustomAnimation(
                this, R.anim.screen_slide_up, R.anim.screen_hold
            ).toBundle()
            startActivity(intent, options)
        } else {
            startActivity(intent)
        }
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_PAGE, page)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        if (::pageView.isInitialized) {
            pageAnimator?.removeAllListeners()
            pageAnimator?.cancel()
            pageAnimator = null
            pageView.animate().cancel()
            pageView.alpha = 1f
            pageView.translationX = 0f
            transitioning = false
            next.isEnabled = true
            stopEntrance()
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (::pageView.isInitialized) {
            pageAnimator?.removeAllListeners()
            pageAnimator?.cancel()
            pageAnimator = null
            pageView.animate().cancel()
            stopEntrance()
            scroll.onHorizontalSwipe = null
        }
        super.onDestroy()
    }
}

/** Một TextView gốc có hỗ trợ trợ năng, chỉ được vẽ từng dòng khi xuất hiện. */
class OnboardingTitleView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    AppCompatTextView(context, attrs) {
    private var elapsed = Float.MAX_VALUE
    private var animator: ValueAnimator? = null

    fun animateEntrance(delay: Long) {
        stopAnimations()
        if (!(android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) return
        val duration = 300L + 80L * ((layout?.lineCount ?: 2) - 1).coerceAtLeast(0)
        elapsed = 0f
        invalidate()
        animator = ValueAnimator.ofFloat(0f, duration.toFloat()).apply {
            this.duration = duration
            startDelay = delay
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { elapsed = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val textLayout = layout
        if (elapsed == Float.MAX_VALUE || textLayout == null || !(android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) {
            super.onDraw(canvas)
            return
        }
        for (line in 0 until textLayout.lineCount) {
            val fraction = ((elapsed - line * 80f) / 300f).coerceIn(0f, 1f)
            val offset = (1f - DecelerateInterpolator().getInterpolation(fraction)) * 12f * resources.displayMetrics.density
            val top = totalPaddingTop + textLayout.getLineTop(line).toFloat()
            val bottom = totalPaddingTop + textLayout.getLineBottom(line).toFloat()
            val save = canvas.saveLayerAlpha(0f, top, width.toFloat(), bottom + offset,
                (fraction * 255f).roundToInt())
            canvas.translate(0f, offset)
            canvas.clipRect(0f, top, width.toFloat(), bottom)
            super.onDraw(canvas)
            canvas.restoreToCount(save)
        }
    }

    fun stopAnimations() {
        animator?.cancel()
        animator = null
        elapsed = Float.MAX_VALUE
        invalidate()
    }

    override fun onDetachedFromWindow() {
        stopAnimations()
        super.onDetachedFromWindow()
    }
}

/** Chỉ khóa thao tác kéo rõ ràng theo chiều ngang. Cuộn dọc và khám phá bằng chạm vẫn giữ hành vi gốc. */
class OnboardingScrollView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    NestedScrollView(context, attrs) {
    var onHorizontalSwipe: ((Int) -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private var horizontal = false
    private var vertical = false
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val copy = findViewById<View>(R.id.onboarding_copy)
        val artwork = findViewById<OnboardingArtworkView>(R.id.onboarding_artwork)
        if (copy != null && artwork != null && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            // Dành chỗ cho văn bản gốc theo cỡ chữ thực tế của người dùng trước khi định cỡ hình minh họa.
            // Thực hiện khi đo kích thước cũng xử lý xoay màn hình, chia đôi màn hình và các vùng chèn
            // mà không cần vòng lặp đổi kích thước sau bố cục hoặc khung hình có thao tác nằm ngoài màn hình.
            val width = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
            copy.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            artwork.setHeightBudget(MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom - copy.measuredHeight)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (accessibility.isTouchExplorationEnabled) return super.onInterceptTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y; horizontal = false; vertical = false
            }
            MotionEvent.ACTION_MOVE -> detectDirection(event)
        }
        return horizontal || super.onInterceptTouchEvent(event)
    }

    private fun detectDirection(event: MotionEvent) {
        if (horizontal || vertical || event.pointerCount != 1) return
        val x = abs(event.x - downX)
        val y = abs(event.y - downY)
        if (y > slop && y >= x) vertical = true
        else if (x > slop * 2 && x > y * 1.5f) horizontal = true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (accessibility.isTouchExplorationEnabled) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_MOVE) detectDirection(event)
        if (event.pointerCount > 1) { horizontal = false; vertical = true }
        if (horizontal) {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val delta = event.x - downX
                val threshold = maxOf(56f * resources.displayMetrics.density, width * 0.14f)
                if (abs(delta) >= threshold) onHorizontalSwipe?.invoke(if (delta < 0f) 1 else -1)
                horizontal = false
            } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) horizontal = false
            return true
        }
        return super.onTouchEvent(event)
    }
}
