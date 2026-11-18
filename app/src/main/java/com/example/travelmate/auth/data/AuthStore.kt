package com.example.travelmate.auth.data

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Bản demo chỉ hoạt động cục bộ. Không kết nối dịch vụ email, OAuth hoặc xác thực máy chủ. */
class AuthStore(context: Context) {
    private val prefs = context.getSharedPreferences("travelmate_auth_demo", Context.MODE_PRIVATE)

    init {
        val users = accounts()
        if (!users.has(DEMO_EMAIL)) {
            // Chỉ thông tin đăng nhập demo được công bố công khai mới dùng hàm băm tính sẵn. Quá trình khởi tạo
            // không được chạy PBKDF2 trên luồng UI; tài khoản đã lưu (kể cả demo đã đặt lại mật khẩu) được ưu tiên.
            users.put(DEMO_EMAIL, JSONObject().put("name", DEMO_NAME)
                .put("salt", DEMO_SALT).put("hash", DEMO_HASH))
            prefs.edit().putString("accounts", users.toString()).apply()
        }
    }

    fun login(email: String, password: String, remember: Boolean): Boolean {
        val key = normalize(email)
        val user = accounts().optJSONObject(key) ?: return false
        val actual = derive(password, decode(user.getString("salt")))
        if (!MessageDigest.isEqual(actual, decode(user.getString("hash")))) return false
        sessionEmail = key
        guest = false
        prefs.edit().putString("remembered_email", if (remember) key else null).apply()
        return true
    }

    fun register(name: String, email: String, password: String): Boolean {
        val key = normalize(email)
        val users = accounts()
        if (users.has(key)) return false
        if (name.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(key).matches() || !validPassword(password)) return false
        users.put(key, account(name.trim(), password))
        prefs.edit().putString("accounts", users.toString()).apply()
        return true
    }

    /** Chỉ dành cho bản demo: tạo yêu cầu đặt lại cục bộ, không bao giờ gửi email. */
    fun requestReset(email: String): Boolean {
        val key = normalize(email)
        val exists = accounts().has(key)
        prefs.edit().putString("pending_reset", if (exists) key else null)
            .putLong("reset_expires", if (exists) System.currentTimeMillis() + 600_000 else 0).apply()
        return exists
    }

    fun resetPassword(newPassword: String): Boolean {
        if (!validPassword(newPassword) || !hasPendingReset()) return false
        val key = pendingResetEmail() ?: return false
        val users = accounts()
        val user = users.optJSONObject(key) ?: return false
        users.put(key, account(user.getString("name"), newPassword))
        prefs.edit().putString("accounts", users.toString()).remove("pending_reset").remove("reset_expires")
            .remove("remembered_email").apply()
        sessionEmail = null
        guest = false
        return true
    }

    fun hasPendingReset(): Boolean = pendingResetEmail() != null
    fun pendingResetEmail(): String? = prefs.getString("pending_reset", null)?.takeIf {
        System.currentTimeMillis() < prefs.getLong("reset_expires", 0) && accounts().has(it)
    }

    fun enterGuest() {
        sessionEmail = null
        guest = true
        prefs.edit().remove("remembered_email").apply()
    }

    fun currentEmail(): String? = sessionEmail ?: prefs.getString("remembered_email", null)
    fun currentName(): String? = currentEmail()?.let { accounts().optJSONObject(it)?.optString("name") }
    fun isSignedIn(): Boolean = currentName() != null
    fun isGuest(): Boolean = guest && !isSignedIn()

    /** Chỉ cập nhật tên hiển thị; giữ nguyên hàm băm mật khẩu và salt hiện có. */
    fun updateCurrentName(name: String): Boolean {
        if (name.isBlank()) return false
        val key = currentEmail() ?: return false
        val users = accounts()
        val user = users.optJSONObject(key) ?: return false
        user.put("name", name.trim())
        return prefs.edit().putString("accounts", users.toString()).commit()
    }

    fun logout() {
        sessionEmail = null
        guest = false
        prefs.edit().remove("remembered_email").remove("pending_reset").remove("reset_expires").apply()
    }

    private fun normalize(email: String) = email.trim().lowercase(Locale.ROOT)
    private fun accounts(): JSONObject = try { JSONObject(prefs.getString("accounts", "{}") ?: "{}") }
        catch (_: org.json.JSONException) { JSONObject() }

    private fun account(name: String, password: String): JSONObject {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return JSONObject().put("name", name).put("salt", encode(salt)).put("hash", encode(derive(password, salt)))
    }

    private fun derive(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)

    companion object {
        const val DEMO_NAME = "Minh"
        const val DEMO_EMAIL = "minh@travelmate.demo"
        const val DEMO_PASSWORD = "TravelMate123"
        // PBKDF2WithHmacSHA1(DEMO_PASSWORD, salt 16 byte này, 120_000 vòng lặp, 256 bit).
        // Cặp giá trị cố định này CHỈ dành cho mật khẩu demo đã biết, không phải mẫu cho tài khoản thật:
        // việc đăng ký và mọi lần đặt lại mật khẩu vẫn dùng salt ngẫu nhiên mới và PBKDF2 với đầy đủ số vòng lặp.
        private const val DEMO_SALT = "//Qs8O5BlzTji6ekz1zztA=="
        private const val DEMO_HASH = "lHQQ9KPgkfzX0WgT/vUplnRxOjGxulu33sfr1QmtwB4="
        private var sessionEmail: String? = null
        private var guest = false
        fun validPassword(password: String) = password.length >= 8 && password.any { it.isLetter() } && password.any { it.isDigit() }
    }
}
