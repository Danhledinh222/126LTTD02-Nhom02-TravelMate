package com.example.travelmate.ui.journal

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.domain.model.*

import com.example.travelmate.ui.profile.ProfileEditActivity
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.Toast
import androidx.annotation.WorkerThread
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.travelmate.R
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Nhập ảnh lưu trên thiết bị có giới hạn và hiển thị ảnh nhật ký được lấy mẫu theo cách bất đồng bộ. */
object JournalImages {
    private const val MAX_BYTES = 30L * 1024 * 1024
    private const val MAX_DIMENSION = 1600
    private val main = Handler(Looper.getMainLooper())
    // Giới hạn cả số tác vụ chạy đồng thời lẫn hàng đợi. Không giải mã trên luồng gọi/UI.
    private val worker = ThreadPoolExecutor(
        2, 2, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(32),
        { task -> Thread(task, "journal-image").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    /**
     * Gọi ngoài luồng chính. Sao chép tối đa 30MB, lấy mẫu xuống <=1600px, áp dụng đầy đủ EXIF
     * để xoay/lật ảnh và lưu JPEG chuẩn hóa không phụ thuộc quyền truy cập từ picker/camera.
     * Ném lỗi khi thất bại; không sửa hoặc xóa ảnh gốc.
     */
    @WorkerThread
    fun importImage(context: Context, uri: Uri): String {
        val app = context.applicationContext
        val temporary = copyToTemporary(app, uri)
        try {
            val bitmap = decodeFile(temporary, MAX_DIMENSION)
            try {
                val directory = File(app.filesDir, "journal_photos")
                if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create photo directory")
                val destination = File.createTempFile("journal_", ".jpg", directory)
                try {
                    destination.outputStream().use { output ->
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)) throw IOException("Cannot save image")
                    }
                    return Uri.fromFile(destination).toString()
                } catch (exception: Exception) {
                    destination.delete()
                    throw exception
                }
            } finally {
                bitmap.recycle()
            }
        } catch (error: OutOfMemoryError) {
            throw IOException("Image cannot be decoded", error)
        } finally {
            temporary.delete()
        }
    }

    /** Gọi từ luồng UI; việc giải mã luôn chạy trên worker xử lý ảnh có giới hạn. */
    fun load(imageView: ImageView, reference: String, size: Int = 480, onResult: ((Boolean) -> Unit)? = null) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { load(imageView, reference, size, onResult) }
            return
        }
        loadInto(imageView, reference, size.coerceIn(1, MAX_DIMENSION), onResult)
    }

    /** Ảnh toàn màn hình được lấy mẫu (<=1600px), có thao tác đóng dễ tiếp cận và thông báo lỗi. */
    fun show(activity: AppCompatActivity, reference: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { show(activity, reference) }
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val container = FrameLayout(activity).apply { setBackgroundColor(Color.BLACK) }
        val image = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Ảnh nhật ký"
        }
        val progress = ProgressBar(activity)
        val close = ImageButton(activity).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Đóng ảnh"
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            minimumWidth = (48 * resources.displayMetrics.density).toInt()
            minimumHeight = minimumWidth
            setOnClickListener { dialog.dismiss() }
        }
        container.addView(image, FrameLayout.LayoutParams(-1, -1))
        container.addView(progress, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        container.addView(close, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        dialog.setContentView(container)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY) dialog.dismiss()
        }
        activity.lifecycle.addObserver(observer)
        dialog.setOnDismissListener {
            clear(image)
            activity.lifecycle.removeObserver(observer)
        }
        dialog.show()
        val activityRef = WeakReference(activity)
        val dialogRef = WeakReference(dialog)
        val progressRef = WeakReference(progress)
        loadInto(image, reference, MAX_DIMENSION) { success ->
            val owner = activityRef.get()
            val shown = dialogRef.get()
            if (owner != null && !owner.isFinishing && !owner.isDestroyed && shown?.isShowing == true) {
                progressRef.get()?.visibility = View.GONE
                if (!success) {
                    shown.dismiss()
                    Toast.makeText(owner, "Không thể tải ảnh. Ảnh có thể đã bị xóa hoặc quyền truy cập đã hết hạn.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadInto(view: ImageView, reference: String, size: Int, onResult: ((Boolean) -> Unit)? = null) {
        clear(view)
        if (reference.isBlank()) {
            onResult?.invoke(false)
            return
        }
        val request = ImageRequest(view, reference, size, onResult)
        view.setTag(R.id.journal_image_request_tag, request)
        view.addOnAttachStateChangeListener(request)
        request.start()
    }

    private fun clear(view: ImageView) {
        (view.getTag(R.id.journal_image_request_tag) as? ImageRequest)?.dispose(view)
        view.setTag(R.id.journal_image_request_tag, null)
        view.setImageDrawable(null)
    }

    /** Không giữ tham chiếu mạnh tới Activity/View trong tác vụ giải mã đang chờ hoặc đang chạy. */
    private class ImageRequest(
        view: ImageView,
        private val reference: String,
        private val size: Int,
        private val onResult: ((Boolean) -> Unit)?
    ) : View.OnAttachStateChangeListener {
        private val target = WeakReference(view)
        private val owner = activity(view.context)?.let { WeakReference(it) }
        private val app = view.context.applicationContext
        private var task: FutureTask<Unit>? = null
        private var generation = 0
        private var pending: Bitmap? = null
        private var hasPending = false
        private var disposed = false

        fun start() {
            if (disposed || task != null || !alive()) return
            val expected = generation
            val job = FutureTask<Unit> {
                val bitmap = decodeReference(app, reference, size)
                main.post { deliver(expected, bitmap) }
                Unit
            }
            task = job
            try {
                worker.execute(job)
            } catch (_: RejectedExecutionException) {
                task = null
                deliver(expected, null)
            }
        }

        private fun alive(): Boolean = owner?.get()?.let { !it.isFinishing && !it.isDestroyed } ?: (owner == null)

        private fun deliver(expected: Int, bitmap: Bitmap?) {
            val view = target.get()
            if (disposed || expected != generation || view == null ||
                view.getTag(R.id.journal_image_request_tag) !== this || !alive()) {
                bitmap?.recycle()
                return
            }
            task = null
            if (!view.isAttachedToWindow) {
                pending?.recycle()
                pending = bitmap
                hasPending = true
                return
            }
            if (bitmap == null) view.setImageResource(android.R.drawable.ic_menu_report_image)
            else view.setImageBitmap(bitmap)
            onResult?.invoke(bitmap != null)
        }

        override fun onViewAttachedToWindow(v: View) {
            if (v.getTag(R.id.journal_image_request_tag) !== this) return
            if (hasPending) {
                val bitmap = pending
                pending = null
                hasPending = false
                deliver(generation, bitmap)
            } else if (task == null) {
                start()
            }
        }

        override fun onViewDetachedFromWindow(v: View) {
            cancelWork()
            (v as? ImageView)?.setImageDrawable(null)
        }

        private fun cancelWork() {
            generation++
            task?.let { it.cancel(true); worker.remove(it) }
            task = null
            pending?.recycle()
            pending = null
            hasPending = false
        }

        fun dispose(view: ImageView) {
            disposed = true
            cancelWork()
            view.removeOnAttachStateChangeListener(this)
        }
    }

    private fun activity(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val base = current.baseContext
            if (base === current) break
            current = base
        }
        return null
    }

    @WorkerThread
    private fun decodeReference(context: Context, reference: String, size: Int): Bitmap? {
        var temporary: File? = null
        return try {
            if (Thread.currentThread().isInterrupted) return null
            val uri = Uri.parse(reference)
            val file = when (uri.scheme) {
                null -> File(reference)
                "file" -> File(uri.path ?: throw IOException("Missing image path"))
                else -> copyToTemporary(context, uri).also { temporary = it }
            }
            decodeFile(file, size).also {
                if (Thread.currentThread().isInterrupted) { it.recycle(); return null }
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            temporary?.delete()
        }
    }

    /** Sao chép dữ liệu từ content URI một lần trước khi giải mã: provider có thể thay đổi/đời cũ không thể đổi nội dung giữa chừng. */
    private fun copyToTemporary(context: Context, uri: Uri): File {
        val temporary = File.createTempFile("journal_import_", null, context.cacheDir)
        try {
            val resolved = if (uri.scheme == null) Uri.fromFile(File(uri.toString())) else uri
            val input = context.contentResolver.openInputStream(resolved) ?: throw IOException("Image unavailable")
            input.use { source ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw IOException("Image request cancelled")
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_BYTES) throw IOException("Image exceeds 30MB")
                        output.write(buffer, 0, count)
                    }
                }
            }
            return temporary
        } catch (exception: Exception) {
            temporary.delete()
            throw exception
        }
    }

    private fun decodeFile(file: File, size: Int): Bitmap {
        if (!file.isFile || file.length() > MAX_BYTES) throw IOException("Image unavailable or exceeds 30MB")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not an image")
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight).toLong()
        while ((longest + sample - 1) / sample > size && sample < (1 shl 30)) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("Image cannot be decoded")
        try {
            val orientation = try {
                ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            val matrix = Matrix().apply {
                // Ánh xạ hướng ảnh giống ProfileEditActivity, kể cả EXIF ảnh camera bị lật gương.
                when (orientation) {
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                    ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                    ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                    ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
                    ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
                }
                val decodedMax = maxOf(bitmap.width, bitmap.height)
                if (decodedMax > size) {
                    val scale = size.toFloat() / decodedMax
                    postScale(scale, scale)
                }
            }
            val normalized = if (matrix.isIdentity) bitmap else
                Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (normalized !== bitmap) bitmap.recycle()
            return normalized
        } catch (exception: Exception) {
            bitmap.recycle()
            throw exception
        } catch (error: OutOfMemoryError) {
            bitmap.recycle()
            throw error
        }
    }
}
