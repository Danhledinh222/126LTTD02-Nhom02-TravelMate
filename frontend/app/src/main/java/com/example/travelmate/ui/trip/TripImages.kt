package com.example.travelmate.ui.trip

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.LruCache
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.annotation.WorkerThread
import com.example.travelmate.R
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.data.remote.TripRemoteGateway
import com.example.travelmate.domain.model.ManualTrip
import com.example.travelmate.domain.model.TripStop
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Tiện ích chọn/kiểm tra ảnh tải lên và tải ảnh HTTPS bất đồng bộ có giới hạn cho ảnh bìa/điểm dừng.
 * Không dùng thư viện ngoài; luôn giữ fallback drawable nội bộ nếu URL rỗng hoặc tải thất bại.
 */
object TripImages {
    const val MAX_UPLOAD_BYTES: Long = 10L * 1024L * 1024L
    private const val MAX_DECODE_DIMENSION = 1440
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    private val ALLOWED_EXTENSIONS = setOf(".jpg", ".jpeg", ".png", ".webp")
    private val MIME_TO_EXT = mapOf(
        "image/jpeg" to ".jpg",
        "image/jpg" to ".jpg",
        "image/png" to ".png",
        "image/webp" to ".webp"
    )
    private val EXT_TO_MIME = mapOf(
        ".jpg" to "image/jpeg",
        ".jpeg" to "image/jpeg",
        ".png" to "image/png",
        ".webp" to "image/webp"
    )

    private val main = Handler(Looper.getMainLooper())
    private val worker = ThreadPoolExecutor(
        3, 3, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue(256),
        { task -> Thread(task, "trip-image").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    private val memoryCache: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheKb = (maxKb / 10).coerceIn(4 * 1024, 24 * 1024)
        object : LruCache<String, Bitmap>(cacheKb) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    class PreparedUpload internal constructor(
        val file: File,
        val fileName: String,
        val contentType: String
    ) {
        fun toMultipartFile(): TravelMateApiClient.MultipartFile = TravelMateApiClient.MultipartFile(
            fieldName = "file",
            fileName = fileName,
            contentType = contentType,
            openStream = { file.inputStream() }
        )

        fun cleanup() {
            runCatching { file.delete() }
        }
    }

    @WorkerThread
    fun prepareUploadFile(context: Context, uri: Uri): PreparedUpload {
        val app = context.applicationContext
        val resolver = app.contentResolver
        val rawMime = resolver.getType(uri)?.trim()?.lowercase(Locale.ROOT)
        var displayName: String? = null
        var reportedSize: Long = -1L

        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) displayName = c.getString(nameIdx)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) reportedSize = c.getLong(sizeIdx)
                }
            }
        }

        if (reportedSize > MAX_UPLOAD_BYTES) {
            throw IOException("Kích thước ảnh tối đa là 10 MB.")
        }

        val resolvedExt = resolveAllowedExtension(displayName, rawMime, uri)
            ?: throw IOException("Chỉ hỗ trợ ảnh .jpg, .jpeg, .png hoặc .webp.")
        val safeContentType = rawMime?.takeIf { it in MIME_TO_EXT }
            ?: EXT_TO_MIME[resolvedExt]
            ?: "image/jpeg"
        val cleanBaseName = displayName
            ?.substringBeforeLast('.')
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.takeIf { it.isNotBlank() }
            ?: "trip_photo"
        val finalFileName = "$cleanBaseName$resolvedExt"

        val tempFile = File.createTempFile("trip_upload_", resolvedExt, app.cacheDir)
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("Không thể đọc tệp ảnh đã chọn.")
            input.use { source ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(8 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_UPLOAD_BYTES) {
                            throw IOException("Kích thước ảnh tối đa là 10 MB.")
                        }
                        output.write(buffer, 0, read)
                    }
                    if (total == 0L) {
                        throw IOException("Tệp ảnh trống.")
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempFile.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IOException("Tệp đã chọn không phải ảnh hợp lệ.")
            }
            return PreparedUpload(tempFile, finalFileName, safeContentType)
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            throw e
        }
    }

    internal fun resolveAllowedExtension(displayName: String?, mimeType: String?, uri: Uri? = null): String? {
        val fromName = displayName?.trim()?.let { name ->
            val dot = name.lastIndexOf('.')
            if (dot >= 0) name.substring(dot).lowercase(Locale.ROOT) else null
        }
        if (fromName != null) {
            return fromName.takeIf { it in ALLOWED_EXTENSIONS }
        }
        val fromMime = mimeType?.trim()?.lowercase(Locale.ROOT)?.let { mime ->
            MIME_TO_EXT[mime] ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { ".$it" }
        }?.lowercase(Locale.ROOT)
        if (fromMime != null) {
            return fromMime.takeIf { it in ALLOWED_EXTENSIONS }
        }
        val fromPath = uri?.lastPathSegment?.let { seg ->
            val dot = seg.lastIndexOf('.')
            if (dot >= 0) seg.substring(dot).lowercase(Locale.ROOT) else null
        }
        return fromPath?.takeIf { it in ALLOWED_EXTENSIONS }
    }

    fun coverFallback(trip: ManualTrip): Int =
        trip.stops.firstOrNull { it.image != 0 }?.image
            ?: R.drawable.bg_place_placeholder

    @SuppressLint("DiscouragedApi")
    fun stopFallback(context: Context, stop: TripStop, @DrawableRes tripFallback: Int = R.drawable.bg_place_placeholder): Int {
        if (stop.image != 0) return stop.image
        val name = stop.imageName?.trim()?.takeIf { it.isNotEmpty() }
        if (name != null) {
            val resolved = context.resources.getIdentifier(name, "drawable", context.packageName)
            if (resolved != 0) return resolved
        }
        return tripFallback.takeIf { it != 0 } ?: R.drawable.bg_place_placeholder
    }

    fun loadCover(imageView: ImageView, trip: ManualTrip, size: Int = 900) {
        load(imageView, trip.coverImageUrl, coverFallback(trip), size)
    }

    fun loadStop(
        imageView: ImageView,
        stop: TripStop,
        @DrawableRes fallbackRes: Int = R.drawable.bg_place_placeholder,
        size: Int = 320
    ) {
        val resolvedFallback = stopFallback(imageView.context, stop, fallbackRes)
        load(imageView, stop.imageUrl, resolvedFallback, size)
    }

    fun load(imageView: ImageView, url: String?, @DrawableRes fallbackRes: Int, size: Int = 600) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { load(imageView, url, fallbackRes, size) }
            return
        }
        clear(imageView)
        val safeFallback = if (fallbackRes != 0) fallbackRes else R.drawable.bg_place_placeholder
        imageView.setImageResource(safeFallback)

        val trimmed = url?.trim()?.takeIf { TripRemoteGateway.isValidPublicHttpsUrl(it) } ?: return
        val boundedSize = size.coerceIn(64, MAX_DECODE_DIMENSION)
        val cacheKey = "$trimmed@$boundedSize"
        memoryCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { cached ->
            imageView.setImageBitmap(cached)
            return
        }

        val request = RemoteImageRequest(imageView, trimmed, cacheKey, boundedSize, safeFallback)
        imageView.setTag(R.id.trip_image_request_tag, request)
        imageView.addOnAttachStateChangeListener(request)
        request.start()
    }

    fun loadAvatar(
        imageView: ImageView,
        uriOrUrl: String?,
        @DrawableRes fallbackRes: Int = R.drawable.ic_default_avatar,
        size: Int = 256
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { loadAvatar(imageView, uriOrUrl, fallbackRes, size) }
            return
        }
        val safeFallback = if (fallbackRes != 0) fallbackRes else R.drawable.ic_default_avatar
        val trimmed = uriOrUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmed == null) {
            clear(imageView)
            imageView.setImageResource(safeFallback)
            return
        }
        if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            load(imageView, trimmed, safeFallback, size)
            return
        }
        clear(imageView)
        imageView.setImageResource(safeFallback)
        runCatching {
            imageView.setImageURI(Uri.parse(trimmed))
        }
        if (imageView.drawable == null) {
            imageView.setImageResource(safeFallback)
        }
    }

    fun fetchBitmapAsync(url: String?, size: Int = 160, onResult: (Bitmap?) -> Unit) {
        val trimmed = url?.trim()?.takeIf { TripRemoteGateway.isValidPublicHttpsUrl(it) }
        if (trimmed == null) {
            if (Looper.myLooper() == Looper.getMainLooper()) onResult(null) else main.post { onResult(null) }
            return
        }
        val boundedSize = size.coerceIn(64, MAX_DECODE_DIMENSION)
        val cacheKey = "$trimmed@$boundedSize"
        memoryCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { cached ->
            if (Looper.myLooper() == Looper.getMainLooper()) onResult(cached) else main.post { onResult(cached) }
            return
        }
        try {
            worker.execute {
                val bitmap = downloadAndDecode(trimmed, boundedSize)
                if (bitmap != null && !bitmap.isRecycled) {
                    memoryCache.put(cacheKey, bitmap)
                }
                main.post { onResult(bitmap?.takeIf { !it.isRecycled }) }
            }
        } catch (_: RejectedExecutionException) {
            main.post { onResult(null) }
        }
    }

    private fun clear(view: ImageView) {
        (view.getTag(R.id.trip_image_request_tag) as? RemoteImageRequest)?.dispose(view)
        view.setTag(R.id.trip_image_request_tag, null)
    }

    private class RemoteImageRequest(
        view: ImageView,
        private val url: String,
        private val cacheKey: String,
        private val maxSize: Int,
        @param:DrawableRes private val fallbackRes: Int
    ) : View.OnAttachStateChangeListener {
        private val target = WeakReference(view)
        private val owner = findActivity(view.context)?.let { WeakReference(it) }
        private var task: FutureTask<Unit>? = null
        private var generation = 0
        private var pending: Bitmap? = null
        private var hasPending = false
        private var disposed = false

        fun start() {
            if (disposed || task != null || !alive()) return
            val expected = generation
            val job = FutureTask<Unit> {
                val bitmap = downloadAndDecode(url, maxSize)
                if (bitmap != null && !bitmap.isRecycled) {
                    memoryCache.put(cacheKey, bitmap)
                }
                main.post { deliver(expected, bitmap) }
                Unit
            }
            task = job
            try {
                worker.execute(job)
            } catch (_: RejectedExecutionException) {
                task = null
            }
        }

        private fun alive(): Boolean = owner?.get()?.let { !it.isFinishing && !it.isDestroyed } ?: true

        private fun deliver(expected: Int, bitmap: Bitmap?) {
            val view = target.get()
            if (disposed || expected != generation || view == null ||
                view.getTag(R.id.trip_image_request_tag) !== this || !alive()
            ) {
                return
            }
            task = null
            if (!view.isAttachedToWindow) {
                pending = bitmap
                hasPending = true
                return
            }
            if (bitmap != null && !bitmap.isRecycled) {
                view.setImageBitmap(bitmap)
            } else {
                view.setImageResource(fallbackRes)
            }
        }

        override fun onViewAttachedToWindow(v: View) {
            if (v.getTag(R.id.trip_image_request_tag) !== this) return
            if (hasPending) {
                val bmp = pending
                pending = null
                hasPending = false
                deliver(generation, bmp)
            } else if (task == null) {
                start()
            }
        }

        override fun onViewDetachedFromWindow(v: View) {
            cancelWork()
        }

        private fun cancelWork() {
            generation++
            task?.let { it.cancel(true); worker.remove(it) }
            task = null
            pending = null
            hasPending = false
        }

        fun dispose(view: ImageView) {
            disposed = true
            cancelWork()
            view.removeOnAttachStateChangeListener(this)
        }
    }

    private fun findActivity(context: Context): Activity? {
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
    private fun downloadAndDecode(rawUrl: String, maxSize: Int): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            var currentUrl = rawUrl
            var redirects = 0
            while (true) {
                if (Thread.currentThread().isInterrupted) return null
                connection?.disconnect()
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    useCaches = true
                    setRequestProperty("User-Agent", "TravelMate/1.0 (Android)")
                    setRequestProperty("Accept", "image/*")
                }
                val code = connection.responseCode
                if (code in 300..399 && redirects < 2) {
                    val next = connection.getHeaderField("Location")?.trim()
                    if (next != null && TripRemoteGateway.isValidPublicHttpsUrl(next)) {
                        currentUrl = next
                        redirects++
                        continue
                    }
                    return null
                }
                if (code !in 200..299) return null
                break
            }
            val activeConnection = connection ?: return null
            val bytes = activeConnection.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                val out = ByteArrayOutputStream()
                var total = 0L
                while (true) {
                    if (Thread.currentThread().isInterrupted) return null
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_UPLOAD_BYTES) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            if (bytes.isEmpty() || Thread.currentThread().isInterrupted) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight).toLong()
            while ((longest + sample - 1) / sample > maxSize && sample < (1 shl 30)) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
