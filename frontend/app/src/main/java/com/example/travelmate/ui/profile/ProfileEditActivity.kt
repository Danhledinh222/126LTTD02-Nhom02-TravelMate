package com.example.travelmate.ui.profile

import com.example.travelmate.R
import com.example.travelmate.data.repository.ProfileRepository
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class ProfileEditActivity : AppCompatActivity() {
    private lateinit var store: ProfileRepository
    private var existingAvatar: String? = null
    private var draftAvatar: String? = null
    private lateinit var avatarView: ImageView
    private lateinit var nameInput: EditText
    private lateinit var locationInput: EditText
    private lateinit var saveButton: TextView
    private var isSaving: Boolean = false

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null || isSaving) return@registerForActivityResult
        try {
            draftAvatar = copyAvatar(uri)
            SettingsUi.loadAvatar(avatarView, draftAvatar)
        } catch (_: Exception) {
            SettingsUi.message(this, getString(R.string.settings_personal), getString(R.string.settings_photo_failed))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProfileRepository.from(this)
        val restoredScope = savedInstanceState?.getString(KEY_SCOPE)
        // A restored draft belongs to the identity that created it, not the current account.
        if (!store.isScopeCurrent() || (savedInstanceState != null && restoredScope != store.storageScopeKey)) {
            finish()
            return
        }
        // Chỉ lưu ảnh mới chọn trong bản nháp; không gửi lại ảnh hiện có từ cache.
        existingAvatar = store.avatarUri()
        draftAvatar = savedInstanceState?.getString(KEY_AVATAR)

        val content = SettingsUi.page(this, R.string.settings_personal)
        content.addView(SettingsUi.text(this, getString(R.string.settings_editor_description), 14, secondary = true),
            SettingsUi.lp(bottom = 20, context = this))

        val avatarContainer = FrameLayout(this).apply {
            avatarView = SettingsUi.avatar(context, 112).apply {
                id = R.id.profile_edit_avatar
            }
            addView(avatarView, FrameLayout.LayoutParams(SettingsUi.dp(context, 112), SettingsUi.dp(context, 112), Gravity.CENTER))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.settings_ic_edit)
                background = SettingsUi.shape(context, R.color.primary, 18)
                setPadding(SettingsUi.dp(context, 8), SettingsUi.dp(context, 8), SettingsUi.dp(context, 8), SettingsUi.dp(context, 8))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(SettingsUi.dp(context, 34), SettingsUi.dp(context, 34), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                setMargins(SettingsUi.dp(context, 36), 0, 0, 0)
            })
            contentDescription = getString(R.string.settings_change_avatar)
            isFocusable = true
            setOnClickListener { choosePhoto() }
        }
        content.addView(avatarContainer, LinearLayout.LayoutParams(-1, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val changeAvatarButton = SettingsUi.text(this, getString(R.string.settings_change_avatar), 14, true).apply {
            setTextColor(SettingsUi.color(context, R.color.primary))
            gravity = Gravity.CENTER
            setPadding(0, SettingsUi.dp(context, 10), 0, SettingsUi.dp(context, 6))
            setOnClickListener { choosePhoto() }
        }
        content.addView(changeAvatarButton, SettingsUi.lp(top = 4, bottom = 4, context = this))

        val photoNote = SettingsUi.text(this, getString(R.string.settings_photo_note), 12, secondary = true).apply {
            gravity = Gravity.CENTER
        }
        content.addView(photoNote, SettingsUi.lp(bottom = 24, context = this))

        content.addView(fieldLabel(getString(R.string.settings_name_label)))
        val initialName = savedInstanceState?.getString(KEY_NAME) ?: store.name()
        nameInput = inputField(initialName, getString(R.string.settings_name_label))
        content.addView(nameInput, SettingsUi.lp(top = 8, bottom = 18, context = this))

        content.addView(fieldLabel(getString(R.string.settings_email_label)))
        val currentEmail = store.email()
        val emailValue = currentEmail.ifEmpty { getString(R.string.settings_guest_email) }
        val emailView = inputField(emailValue, getString(R.string.settings_email_label)).apply {
            isEnabled = false
            isFocusable = false
            setTextColor(SettingsUi.color(context, R.color.text_secondary))
            background = SettingsUi.shape(context, R.color.background, 16, R.color.border)
        }
        content.addView(emailView, SettingsUi.lp(top = 8, bottom = 6, context = this))
        val emailExplain = SettingsUi.text(this,
            if (currentEmail.isNotEmpty()) getString(R.string.settings_email_readonly) else getString(R.string.settings_email_guest),
            12, secondary = true)
        content.addView(emailExplain, SettingsUi.lp(bottom = 18, context = this))

        content.addView(fieldLabel(getString(R.string.settings_location_label)))
        val initialLocation = savedInstanceState?.getString(KEY_LOCATION) ?: store.location()
        locationInput = inputField(initialLocation, getString(R.string.settings_location_label)).apply {
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { view, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) {
                    // Xong chỉ kết thúc chỉnh sửa; việc lưu vẫn cần nhấn nút riêng.
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                        .hideSoftInputFromWindow(view.windowToken, 0)
                    view.clearFocus()
                    true
                } else false
            }
        }
        nameInput.apply {
            imeOptions = EditorInfo.IME_ACTION_NEXT
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_NEXT) {
                    locationInput.requestFocus()
                    true
                } else false
            }
        }
        content.addView(locationInput, SettingsUi.lp(top = 8, bottom = 28, context = this))

        saveButton = SettingsUi.button(this, getString(R.string.settings_save_profile), true) {
            if (isSaving) return@button
            if (!store.isScopeCurrent()) {
                finish()
                return@button
            }
            val nameText = nameInput.text.toString().trim()
            val locationText = locationInput.text.toString().trim()
            if (nameText.isBlank()) {
                nameInput.error = getString(R.string.settings_blank_name)
                nameInput.requestFocus()
                return@button
            }
            if (locationText.isBlank()) {
                locationInput.error = getString(R.string.settings_blank_location)
                locationInput.requestFocus()
                return@button
            }
            setSavingState(true)
            val avatarToSave = if (store.isFirebaseSessionActive()) draftAvatar else (draftAvatar ?: existingAvatar)
            store.saveProfileAsync(nameText, locationText, avatarToSave) { result ->
                if (isFinishing || isDestroyed) return@saveProfileAsync
                setSavingState(false)
                when (result) {
                    is ProfileRepository.ProfileOpResult.Success -> {
                        android.widget.Toast.makeText(this, R.string.settings_profile_saved, android.widget.Toast.LENGTH_SHORT).show()
                        setResult(RESULT_OK)
                        finish()
                    }
                    is ProfileRepository.ProfileOpResult.Error -> {
                        SettingsUi.message(this, getString(R.string.settings_personal), result.message)
                    }
                }
            }
        }.apply {
            id = R.id.profile_edit_save
        }
        content.addView(saveButton, SettingsUi.lp(top = 8, bottom = 24, context = this))

        SettingsUi.loadAvatar(avatarView, draftAvatar ?: existingAvatar)
    }

    private fun setSavingState(saving: Boolean) {
        isSaving = saving
        if (::saveButton.isInitialized) {
            saveButton.isEnabled = !saving
            saveButton.alpha = if (saving) 0.65f else 1f
            saveButton.text = if (saving) getString(R.string.settings_saving_profile) else getString(R.string.settings_save_profile)
        }
        if (::nameInput.isInitialized) nameInput.isEnabled = !saving
        if (::locationInput.isInitialized) locationInput.isEnabled = !saving
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SCOPE, store.storageScopeKey)
        outState.putString(KEY_AVATAR, draftAvatar)
        if (::nameInput.isInitialized) outState.putString(KEY_NAME, nameInput.text.toString())
        if (::locationInput.isInitialized) outState.putString(KEY_LOCATION, locationInput.text.toString())
    }

    private fun choosePhoto() {
        if (isSaving) return
        try {
            picker.launch("image/*")
        } catch (_: android.content.ActivityNotFoundException) {
            SettingsUi.message(this, getString(R.string.settings_personal), getString(R.string.settings_photo_failed))
        }
    }

    /** Sao chép ngay để không cần quyền truy cập từ trình chọn sau khi tạo lại hoặc khởi động lại. */
    private fun copyAvatar(uri: Uri): String {
        val temporary = File.createTempFile("avatar_import_", null, cacheDir)
        try {
            val input = contentResolver.openInputStream(uri) ?: error("Image unavailable")
            input.use { source ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 20L * 1024 * 1024) { "Image too large" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temporary.path, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Not an image" }
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
            val bitmap = BitmapFactory.decodeFile(temporary.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("Image cannot be decoded")
            val orientation = try {
                ExifInterface(temporary.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } catch (_: Exception) { ExifInterface.ORIENTATION_NORMAL }
            val matrix = Matrix().apply {
                when (orientation) {
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                    ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                    ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                    ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
                    ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
                }
            }
            val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            val avatarDirectory = File(filesDir, "profile_avatars").apply { mkdirs() }
            val destination = File.createTempFile("avatar_", ".jpg", avatarDirectory)
            try {
                destination.outputStream().use { require(oriented.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } catch (exception: Exception) {
                destination.delete()
                throw exception
            } finally {
                if (oriented !== bitmap) oriented.recycle()
                bitmap.recycle()
            }
            return Uri.fromFile(destination).toString()
        } finally {
            temporary.delete()
        }
    }

    private fun fieldLabel(label: String): TextView =
        SettingsUi.text(this, label, 14, bold = true)

    private fun inputField(value: String, hintText: String): EditText = EditText(this).apply {
        setText(value)
        hint = hintText
        contentDescription = hintText
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        isSingleLine = true
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
        textSize = 15f
        typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.inter_regular)
        setTextColor(SettingsUi.color(context, R.color.text_primary))
        setHintTextColor(SettingsUi.color(context, R.color.text_secondary))
        background = SettingsUi.shape(context, R.color.white, 16, R.color.border)
        setPadding(SettingsUi.dp(context, 16), SettingsUi.dp(context, 14), SettingsUi.dp(context, 16), SettingsUi.dp(context, 14))
        includeFontPadding = false
    }

    companion object {
        private const val KEY_SCOPE = "draft_scope"
        private const val KEY_AVATAR = "draft_avatar"
        private const val KEY_NAME = "draft_name"
        private const val KEY_LOCATION = "draft_location"
    }
}
