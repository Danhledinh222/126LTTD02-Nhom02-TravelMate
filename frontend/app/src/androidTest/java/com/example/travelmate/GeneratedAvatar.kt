package com.example.travelmate

import android.app.Activity
import android.app.Instrumentation.ActivityResult
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.widget.ImageView
import androidx.core.content.FileProvider
import androidx.test.runner.intent.IntentStubberRegistry
import org.hamcrest.Description
import org.hamcrest.TypeSafeMatcher
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs

/** The system picker is the only stub. No shared storage, device gallery, or user files are used. */
internal object GeneratedAvatar {
    private const val SIZE = 160
    private val colors = intArrayOf(0xffd82a75.toInt(), 0xff32bc71.toInt(), 0xff2753c5.toInt(), 0xffeead29.toInt())

    fun select(context: Context, clickPicker: () -> Unit) {
        check(!IntentStubberRegistry.isLoaded())
        val dir = File(context.cacheDir, "camera_photos").apply { mkdirs() }
        val file = File.createTempFile("live_avatar_", ".png", dir)
        try {
            val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                val paint = Paint()
                colors.forEachIndexed { i, color ->
                    val x = (SIZE / 2 * (i % 2)).toFloat()
                    val y = (SIZE / 2 * (i / 2)).toFloat()
                    paint.color = color
                    canvas.drawRect(x, y, x + SIZE / 2, y + SIZE / 2, paint)
                }
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            var requested = false
            IntentStubberRegistry.load { intent ->
                // Fail closed: never allow the real picker to open or enumerate external photos.
                check(!requested && intent.action == Intent.ACTION_GET_CONTENT && intent.type == "image/*")
                requested = true
                ActivityResult(Activity.RESULT_OK, Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
            try {
                clickPicker()
                check(requested) { "The profile editor did not request the image picker." }
            } finally { IntentStubberRegistry.reset() }
        } finally { check(file.delete()) { "Generated PNG could not be removed." } }
    }

    fun pixels() = object : TypeSafeMatcher<View>() {
        override fun describeTo(description: Description) { description.appendText("generated four-color avatar bitmap") }
        override fun matchesSafely(view: View): Boolean =
            ((view as? ImageView)?.drawable as? BitmapDrawable)?.bitmap?.let(::matchesBitmap) == true
    }

    fun verifyCloudImage(url: String, root: String, uid: String) {
        require(root.matches(Regex("tm-avatar-[0-9a-f]{32}")) && uid.matches(Regex("[A-Za-z0-9_-]+")))
        check(url.matches(Regex("https://res\\.cloudinary\\.com/kcjavcwx/image/upload/v[0-9]+/$root/avatars/$uid/[A-Za-z0-9_-]+\\.jpg"))) {
            "Persisted URL did not match the exact HTTPS cloud, disposable namespace, avatar folder, and synthetic UID."
        }
        val conn = URL(url).openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            check(conn.responseCode == 200 && conn.contentType?.substringBefore(';') == "image/jpeg")
            val bitmap = conn.inputStream.use { checkNotNull(BitmapFactory.decodeStream(it)) }
            try { check(matchesBitmap(bitmap)) { "Delivered Cloudinary image did not match the fixture." } }
            finally { bitmap.recycle() }
        } finally { conn.disconnect() }
    }

    // The real editor re-encodes as JPEG. Check the center of each quadrant away from JPEG boundaries.
    private fun matchesBitmap(bitmap: Bitmap): Boolean = bitmap.width == SIZE && bitmap.height == SIZE &&
        colors.indices.all { i ->
            val color = bitmap.getPixel(SIZE / 4 + SIZE / 2 * (i % 2), SIZE / 4 + SIZE / 2 * (i / 2))
            val expected = colors[i]
            abs(Color.red(color) - Color.red(expected)) < 10 && abs(Color.green(color) - Color.green(expected)) < 10 &&
                abs(Color.blue(color) - Color.blue(expected)) < 10
        }
}
