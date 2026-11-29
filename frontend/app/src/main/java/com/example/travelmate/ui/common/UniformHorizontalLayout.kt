package com.example.travelmate.ui.common

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout

/**
 * LinearLayout nằm ngang đo tất cả view con và tính chiều cao lớn nhất,
 * sau đó buộc mọi view con có cùng chiều cao đó để các thẻ đặt cạnh nhau không
 * bị lệch hoặc không đồng đều chiều cao.
 */
class UniformHorizontalLayout @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (orientation != HORIZONTAL || childCount == 0) return

        var maxHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child != null && child.visibility != GONE) {
                maxHeight = maxOf(maxHeight, child.measuredHeight)
            }
        }

        if (maxHeight > 0) {
            val exactHeightSpec = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.EXACTLY)
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child != null && child.visibility != GONE && child.measuredHeight != maxHeight) {
                    val childWidthSpec = MeasureSpec.makeMeasureSpec(child.measuredWidth, MeasureSpec.EXACTLY)
                    child.measure(childWidthSpec, exactHeightSpec)
                }
            }
            val desiredHeight = maxHeight + paddingTop + paddingBottom
            setMeasuredDimension(measuredWidth, resolveSize(desiredHeight, heightMeasureSpec))
        }
    }
}
