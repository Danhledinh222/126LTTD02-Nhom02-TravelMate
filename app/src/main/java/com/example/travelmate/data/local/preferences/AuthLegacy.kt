package com.example.travelmate.data.local.preferences

import android.content.Context
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.AuthAccountEntity
import com.example.travelmate.data.local.entity.AuthSessionEntity
import com.example.travelmate.data.repository.AuthRepository
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

/** Nhập một lần tài khoản và phiên đăng nhập từ SharedPreferences cũ sang Room mà không xóa tệp cũ. */
internal object AuthLegacy {
    internal const val PREFS_AUTH = "travelmate_auth_demo"
    private const val KEY_ACCOUNTS = "accounts"
    private const val KEY_REMEMBERED_EMAIL = "remembered_email"
    private const val KEY_PENDING_RESET = "pending_reset"
    private const val KEY_RESET_EXPIRES = "reset_expires"

    internal fun importAuth(context: Context, database: TravelMateDatabase) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_AUTH, Context.MODE_PRIVATE)
        val allPrefs = prefs.all
        val now = System.currentTimeMillis()
        val accountDao = database.authAccountDao()
        val sessionDao = database.authSessionDao()

        val rawAccounts = allPrefs[KEY_ACCOUNTS] as? String
        val accountsJson = rawAccounts?.let {
            try {
                JSONObject(it)
            } catch (_: JSONException) {
                JSONObject()
            }
        } ?: JSONObject()

        val importedAccounts = linkedMapOf<String, AuthAccountEntity>()
        val keys = accountsJson.keys()
        while (keys.hasNext()) {
            val rawKey = keys.next()
            val email = rawKey.trim().lowercase(Locale.ROOT)
            if (email.isBlank()) continue
            val userObj = accountsJson.optJSONObject(rawKey) ?: continue
            val name = userObj.optNonNullString("name") ?: continue
            val salt = userObj.optNonNullString("salt")?.takeIf { it.isNotBlank() } ?: continue
            val hash = userObj.optNonNullString("hash")?.takeIf { it.isNotBlank() } ?: continue
            importedAccounts[email] = AuthAccountEntity(
                email = email,
                name = name,
                salt = salt,
                passwordHash = hash,
                updatedAt = now
            )
        }

        // Chỉ chèn tài khoản demo mặc định khi chưa có bản lưu nào (kể cả demo đã đổi mật khẩu/tên).
        if (AuthRepository.DEMO_EMAIL !in importedAccounts && accountDao.find(AuthRepository.DEMO_EMAIL) == null) {
            importedAccounts[AuthRepository.DEMO_EMAIL] = AuthAccountEntity(
                email = AuthRepository.DEMO_EMAIL,
                name = AuthRepository.DEMO_NAME,
                salt = AuthRepository.DEMO_SALT,
                passwordHash = AuthRepository.DEMO_HASH,
                updatedAt = now
            )
        }

        val toInsert = importedAccounts.values.filter { accountDao.find(it.email) == null }
        if (toInsert.isNotEmpty()) {
            accountDao.upsertAll(toInsert)
        }

        val knownEmails = importedAccounts.keys + accountDao.getAll().map { it.email }
        val rememberedEmail = (allPrefs[KEY_REMEMBERED_EMAIL] as? String)
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it in knownEmails }
        val rawPendingReset = (allPrefs[KEY_PENDING_RESET] as? String)
            ?.trim()
            ?.lowercase(Locale.ROOT)
        val rawExpires = (allPrefs[KEY_RESET_EXPIRES] as? Number)?.toLong() ?: 0L
        val pendingResetEmail = rawPendingReset?.takeIf {
            it.isNotBlank() && it in knownEmails && now < rawExpires
        }
        val resetExpiresAt = if (pendingResetEmail != null) rawExpires else 0L

        if (sessionDao.find() == null) {
            sessionDao.upsert(
                AuthSessionEntity(
                    id = AuthSessionEntity.SINGLETON_ID,
                    rememberedEmail = rememberedEmail,
                    pendingResetEmail = pendingResetEmail,
                    resetExpiresAt = resetExpiresAt
                )
            )
        }
    }

    private fun JSONObject.optNonNullString(key: String): String? =
        if (has(key) && !isNull(key)) opt(key) as? String else null
}

/** Điểm gọi cấp gói cho LegacyPreferencesImporter.Source.AUTH trong cùng package. */
internal fun importAuth(context: Context, database: TravelMateDatabase) {
    AuthLegacy.importAuth(context, database)
}
