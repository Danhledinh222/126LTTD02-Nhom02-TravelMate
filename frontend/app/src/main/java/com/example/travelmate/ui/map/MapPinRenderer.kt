package com.example.travelmate.ui.map

import com.example.travelmate.ui.map.InlineGoogleMapView
import com.example.travelmate.ui.map.InteractiveMapActivity
import com.example.travelmate.ui.profile.ProfileUi
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory

/**
 * Vẽ marker ảnh đại diện hình tròn có đuôi chỉ vị trí và huy hiệu số/đã ghé thăm tùy chọn
 * cho Google Maps trong InteractiveMapActivity và InlineGoogleMapView.
 */
object MapPinRenderer {

    fun createPhotoPin(
        context: Context,
        imageRes: Int,
        borderColor: Int = ProfileUi.TEAL,
        badgeNumber: Int? = null,
        sizeDp: Float = 46f
    ): BitmapDescriptor {
        return BitmapDescriptorFactory.fromBitmap(createPhotoBitmap(context, imageRes, borderColor, badgeNumber, sizeDp))
    }

    fun createPhotoPin(
        context: Context,
        bitmap: Bitmap?,
        fallbackRes: Int,
        borderColor: Int = ProfileUi.TEAL,
        badgeNumber: Int? = null,
        sizeDp: Float = 46f
    ): BitmapDescriptor {
        val rendered = createPhotoBitmap(context, bitmap, fallbackRes, borderColor, badgeNumber, sizeDp)
        return BitmapDescriptorFactory.fromBitmap(rendered)
    }

    /** Tách khỏi descriptor của SDK để kiểm tra việc cắt ảnh mà không cần bản đồ đang hoạt động. */
    fun createPhotoBitmap(
        context: Context,
        imageRes: Int,
        borderColor: Int = ProfileUi.TEAL,
        badgeNumber: Int? = null,
        sizeDp: Float = 46f
    ): Bitmap = createPhotoBitmap(context, null, imageRes, borderColor, badgeNumber, sizeDp)

    fun createPhotoBitmap(
        context: Context,
        sourceOverride: Bitmap?,
        imageRes: Int,
        borderColor: Int = ProfileUi.TEAL,
        badgeNumber: Int? = null,
        sizeDp: Float = 46f
    ): Bitmap {
        val density = context.resources.displayMetrics.density
        val circleDiameter = (sizeDp * density).toInt().coerceAtLeast(36)
        val tailHeight = (8f * density).toInt().coerceAtLeast(6)
        val badgePadding = if (badgeNumber != null) (4f * density).toInt() else 0

        val width = circleDiameter + badgePadding * 2
        val height = circleDiameter + tailHeight + badgePadding

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val cx = width / 2f
        val cy = badgePadding + circleDiameter / 2f
        val outerRadius = circleDiameter / 2f
        val whiteRingWidth = (2.5f * density).coerceAtLeast(2f)
        val colorRingWidth = (2f * density).coerceAtLeast(1.5f)
        val imageRadius = outerRadius - whiteRingWidth - colorRingWidth

        // 1. Đuôi tam giác chỉ vị trí ở giữa cạnh dưới
        val tailPath = Path().apply {
            val halfBase = (6.5f * density)
            val topY = cy + outerRadius - (2.5f * density)
            val tipY = height.toFloat() - (1f * density)
            moveTo(cx - halfBase, topY)
            lineTo(cx + halfBase, topY)
            lineTo(cx, tipY)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawPath(tailPath, paint)

        val innerTailPath = Path().apply {
            val halfBase = (4.5f * density)
            val topY = cy + outerRadius - (3f * density)
            val tipY = height.toFloat() - (2.5f * density)
            moveTo(cx - halfBase, topY)
            lineTo(cx + halfBase, topY)
            lineTo(cx, tipY)
            close()
        }
        paint.color = borderColor
        canvas.drawPath(innerTailPath, paint)

        // 2. Viền trắng bên ngoài
        paint.color = Color.WHITE
        canvas.drawCircle(cx, cy, outerRadius, paint)

        // 3. Viền màu
        paint.color = borderColor
        canvas.drawCircle(cx, cy, outerRadius - whiteRingWidth, paint)

        // 4. Ảnh tròn được cắt ở giữa
        val sourceBitmap = sourceOverride?.takeIf { !it.isRecycled }
            ?: loadSampledBitmap(context, imageRes, (imageRadius * 2).toInt().coerceAtLeast(32))
        if (sourceBitmap != null) {
            val shader = BitmapShader(sourceBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val matrix = Matrix()
            val targetSize = imageRadius * 2f
            val scale = maxOf(targetSize / sourceBitmap.width.toFloat(), targetSize / sourceBitmap.height.toFloat())
            val dx = cx - (sourceBitmap.width * scale) / 2f
            val dy = cy - (sourceBitmap.height * scale) / 2f
            matrix.setScale(scale, scale)
            matrix.postTranslate(dx, dy)
            shader.setLocalMatrix(matrix)

            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.shader = shader
            }
            canvas.drawCircle(cx, cy, imageRadius, imgPaint)
        } else {
            paint.color = 0xFFDEF2EF.toInt()
            canvas.drawCircle(cx, cy, imageRadius, paint)
        }

        // 5. Huy hiệu số tùy chọn ở góc trên bên phải
        if (badgeNumber != null) {
            val badgeRadius = (10f * density).coerceAtLeast(9f)
            val bx = cx + outerRadius * 0.68f
            val by = cy - outerRadius * 0.68f

            paint.color = Color.WHITE
            canvas.drawCircle(bx, by, badgeRadius, paint)

            paint.color = borderColor
            canvas.drawCircle(bx, by, badgeRadius - (1.8f * density), paint)

            paint.color = Color.WHITE
            paint.textSize = 10.5f * density
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textAlign = Paint.Align.CENTER
            val textY = by - (paint.descent() + paint.ascent()) / 2f
            canvas.drawText(badgeNumber.toString(), bx, textY, paint)
        }

        return output
    }

    private fun loadSampledBitmap(context: Context, resId: Int, reqSize: Int): Bitmap? {
        if (resId == 0) return null
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, resId, options)
            if (options.outWidth > 0 && options.outHeight > 0) {
                var inSampleSize = 1
                while (options.outWidth / (inSampleSize * 2) >= reqSize &&
                    options.outHeight / (inSampleSize * 2) >= reqSize
                ) {
                    inSampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    this.inSampleSize = inSampleSize
                    this.inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeResource(context.resources, resId, decodeOpts)
            } else {
                // Phương án dự phòng cho drawable vector/hình dạng
                val drawable = ContextCompat.getDrawable(context, resId) ?: return null
                val bmp = Bitmap.createBitmap(reqSize, reqSize, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                drawable.setBounds(0, 0, reqSize, reqSize)
                drawable.draw(c)
                bmp
            }
        } catch (_: Exception) {
            null
        }
    }
}
