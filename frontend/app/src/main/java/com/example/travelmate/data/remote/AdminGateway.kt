package com.example.travelmate.data.remote

import android.content.Context
import com.example.travelmate.core.util.TripDates
import com.example.travelmate.data.repository.CatalogRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Tổng quan quản trị Wave 1 từ backend. */
data class AdminOverview(
    val userCount: Int,
    val lockedUserCount: Int,
    val placeCount: Int,
    val categories: List<AdminCategoryCount>
)

data class AdminCategoryCount(val code: String, val count: Int)

/** Vai trò tài khoản hợp lệ khi quản trị viên tạo tài khoản qua backend. */
enum class AdminAccountRole(val wireValue: String) {
    USER("user"),
    ADMIN("admin")
}

/** Kết quả kiểm tra đầu vào biểu mẫu tạo tài khoản trước khi gửi máy chủ. */
enum class AdminAccountValidationError {
    INVALID_EMAIL,
    INVALID_PASSWORD,
    INVALID_NAME
}

sealed interface NewAdminAccountResult {
    data class Valid(val account: NewAdminAccount) : NewAdminAccountResult
    data class Invalid(val error: AdminAccountValidationError) : NewAdminAccountResult
}

/**
 * Thông tin tạo tài khoản đã được kiểm tra.
 * Mật khẩu được giữ trong mảng ký tự để có thể xóa ngay sau khi đóng gói yêu cầu hoặc hủy thao tác.
 */
class NewAdminAccount private constructor(
    val email: String,
    private val password: CharArray,
    val name: String,
    val role: AdminAccountRole
) {
    private val lock = Any()

    @Volatile
    private var passwordCleared = false

    internal fun hasPendingPassword(): Boolean = synchronized(lock) {
        !passwordCleared && password.isNotEmpty()
    }

    fun clearPassword() {
        synchronized(lock) {
            password.fill('\u0000')
            passwordCleared = true
        }
    }

    internal fun consumePayload(): JSONObject {
        synchronized(lock) {
            if (passwordCleared || password.isEmpty()) {
                throw AdminSessionException("Mật khẩu khởi tạo đã được xóa trước khi gửi yêu cầu.")
            }
            val rawPassword = String(password)
            return try {
                JSONObject().apply {
                    put("email", email)
                    put("password", rawPassword)
                    put("name", name)
                    put("role", role.wireValue)
                }
            } finally {
                password.fill('\u0000')
                passwordCleared = true
            }
        }
    }

    companion object {
        private const val MIN_PASSWORD_LENGTH = 8
        private const val MAX_PASSWORD_LENGTH = 128
        private const val MAX_EMAIL_LENGTH = 256
        private const val MAX_EMAIL_LOCAL_PART_LENGTH = 64
        private const val MAX_NAME_LENGTH = 150
        private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

        /**
         * Kiểm tra dữ liệu biểu mẫu và sao chép mật khẩu vào [NewAdminAccount].
         * Mảng [password] đầu vào luôn được xóa trắng trước khi hàm kết thúc.
         */
        fun validated(
            email: String,
            password: CharArray,
            name: String,
            role: AdminAccountRole
        ): NewAdminAccountResult {
            return try {
                val trimmedEmail = email.trim()
                if (!isValidEmail(trimmedEmail)) {
                    return NewAdminAccountResult.Invalid(AdminAccountValidationError.INVALID_EMAIL)
                }
                val trimmedName = name.trim()
                if (trimmedName.isEmpty() || trimmedName.length > MAX_NAME_LENGTH ||
                    trimmedName.any { it.isISOControl() }
                ) {
                    return NewAdminAccountResult.Invalid(AdminAccountValidationError.INVALID_NAME)
                }
                if (!isValidInitialPassword(password)) {
                    return NewAdminAccountResult.Invalid(AdminAccountValidationError.INVALID_PASSWORD)
                }
                NewAdminAccountResult.Valid(
                    NewAdminAccount(
                        email = trimmedEmail.lowercase(Locale.ROOT),
                        password = password.copyOf(),
                        name = trimmedName,
                        role = role
                    )
                )
            } finally {
                password.fill('\u0000')
            }
        }

        internal fun isValidEmail(email: String): Boolean {
            if (email.length !in 3..MAX_EMAIL_LENGTH) return false
            if (email.any { it.isISOControl() || it.isWhitespace() } || !EMAIL_REGEX.matches(email)) return false
            val atIndex = email.indexOf('@')
            if (atIndex <= 0 || atIndex > MAX_EMAIL_LOCAL_PART_LENGTH || atIndex != email.lastIndexOf('@')) return false
            val domain = email.substring(atIndex + 1)
            return domain.contains('.') &&
                !domain.startsWith('.') &&
                !domain.endsWith('.') &&
                !domain.contains("..")
        }

        internal fun isValidInitialPassword(password: CharArray): Boolean {
            if (password.size !in MIN_PASSWORD_LENGTH..MAX_PASSWORD_LENGTH) return false
            if (password.any { it.isISOControl() }) return false
            var hasLetter = false
            var hasDigit = false
            for (ch in password) {
                if (ch.isLetter()) hasLetter = true
                if (ch.isDigit()) hasDigit = true
                if (hasLetter && hasDigit) return true
            }
            return false
        }
    }
}

/** Tài khoản vừa được backend xác nhận tạo thành công (HTTP 201). */
data class CreatedAdminAccount(
    val uid: String,
    val email: String,
    val name: String,
    val role: AdminAccountRole
)

enum class AdminAccountCreateErrorReason(val defaultMessage: String) {
    DUPLICATE_EMAIL("Email này đã được sử dụng cho một tài khoản khác."),
    VALIDATION("Thông tin tạo tài khoản không hợp lệ. Vui lòng kiểm tra lại."),
    RECOVERY_REQUIRED("Cần đối soát kết quả trước khi thử lại."),
    UNAVAILABLE("Dịch vụ tạo tài khoản tạm thời không khả dụng.")
}

/** Lỗi nghiệp vụ hoặc dịch vụ đã được làm sạch khi tạo tài khoản từ máy chủ. */
class AdminAccountCreateException internal constructor(
    val reason: AdminAccountCreateErrorReason,
    val recoveryId: String? = null
) : IOException(reason.defaultMessage)

/** Địa điểm trong danh mục quản trị thật từ backend (/api/admin/places). */
data class AdminPlace(
    val id: String,
    val name: String,
    val description: String,
    val category: String,
    val regionId: String,
    val regionName: String,
    val countryCode: String,
    val latitude: Double,
    val longitude: Double,
    val sourceUrl: String,
    val verifiedOn: String,
    val imageUrl: String? = null,
    val imageSourceUrl: String? = null,
    val imageCredit: String? = null,
    val imageLicense: String? = null,
    val isHidden: Boolean,
    val version: String
)

/** Trang danh sách địa điểm quản trị từ backend. */
data class AdminPlacePage(
    val items: List<AdminPlace>,
    val page: Int,
    val pageSize: Int,
    val hasMore: Boolean
)

/** Dữ liệu biểu mẫu tạo hoặc cập nhật địa điểm quản trị. */
data class AdminPlaceDraft(
    val id: String? = null,
    val name: String,
    val description: String,
    val category: String,
    val regionId: String,
    val regionName: String,
    val countryCode: String = "VN",
    val latitude: Double,
    val longitude: Double,
    val sourceUrl: String,
    val verifiedOn: String,
    val imageUrl: String? = null,
    val imageSourceUrl: String? = null,
    val imageCredit: String? = null,
    val imageLicense: String? = null
) {
    companion object {
        val CANONICAL_CATEGORIES: List<String> = listOf("beach", "nature", "food", "culture")
        private const val MAX_ID_LENGTH = 120
        private const val MAX_NAME_LENGTH = 200
        private const val MAX_DESCRIPTION_LENGTH = 2000
        private const val MAX_REGION_ID_LENGTH = 100
        private const val MAX_REGION_NAME_LENGTH = 150
        private const val MAX_IMAGE_CREDIT_LENGTH = 200
        private const val MAX_IMAGE_LICENSE_LENGTH = 120
        private const val MIN_VERIFIED_ON = "2000-01-01"
        internal val PLACE_ID_REGEX = Regex("^[a-z0-9][a-z0-9_-]{1,119}$")
        internal val REGION_ID_REGEX = Regex("^[a-z0-9][a-z0-9_-]{0,99}$")
        internal val COUNTRY_CODE_REGEX = Regex("^[A-Z]{2}$")

        fun validate(
            id: String?,
            name: String,
            description: String,
            category: String,
            regionId: String,
            regionName: String,
            countryCode: String,
            latitudeRaw: String,
            longitudeRaw: String,
            sourceUrl: String,
            verifiedOn: String,
            imageUrl: String?,
            imageSourceUrl: String?,
            imageCredit: String?,
            imageLicense: String?,
            allowId: Boolean = true
        ): AdminPlaceValidationResult {
            val normalizedId = if (allowId) {
                val trimmed = id?.trim()?.takeIf { it.isNotEmpty() }
                if (trimmed != null && (trimmed.length > MAX_ID_LENGTH || !PLACE_ID_REGEX.matches(trimmed))) {
                    return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_ID)
                }
                trimmed
            } else {
                null
            }

            val trimmedName = name.trim()
            if (trimmedName.isEmpty() || trimmedName.length > MAX_NAME_LENGTH || hasControlChars(trimmedName)) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_NAME)
            }

            val trimmedDescription = description.trim()
            if (trimmedDescription.isEmpty() ||
                trimmedDescription.length > MAX_DESCRIPTION_LENGTH ||
                hasControlChars(trimmedDescription, allowNewlines = true)
            ) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_DESCRIPTION)
            }

            val normalizedCategory = category.trim().lowercase(Locale.ROOT)
            if (normalizedCategory !in CANONICAL_CATEGORIES) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_CATEGORY)
            }

            val trimmedRegionId = regionId.trim()
            if (trimmedRegionId.isEmpty() ||
                trimmedRegionId.length > MAX_REGION_ID_LENGTH ||
                !REGION_ID_REGEX.matches(trimmedRegionId)
            ) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_REGION_ID)
            }

            val trimmedRegionName = regionName.trim()
            if (trimmedRegionName.isEmpty() ||
                trimmedRegionName.length > MAX_REGION_NAME_LENGTH ||
                hasControlChars(trimmedRegionName)
            ) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_REGION_NAME)
            }

            val normalizedCountryCode = countryCode.trim().uppercase(Locale.ROOT)
            if (!COUNTRY_CODE_REGEX.matches(normalizedCountryCode)) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_COUNTRY_CODE)
            }

            val lat = latitudeRaw.trim().toDoubleOrNull()
            val lng = longitudeRaw.trim().toDoubleOrNull()
            if (lat == null || lng == null ||
                !lat.isFinite() || !lng.isFinite() ||
                lat !in -90.0..90.0 || lng !in -180.0..180.0 ||
                (lat == 0.0 && lng == 0.0)
            ) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_COORDINATES)
            }

            val trimmedSourceUrl = sourceUrl.trim()
            if (!TripRemoteGateway.isValidPublicHttpsUrl(trimmedSourceUrl)) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_SOURCE_URL)
            }

            val trimmedVerifiedOn = verifiedOn.trim()
            val todayUtc = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(Date())
            if (trimmedVerifiedOn !in MIN_VERIFIED_ON..todayUtc || TripDates.parse(trimmedVerifiedOn) == null) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_VERIFIED_ON)
            }

            val normalizedImageUrl = imageUrl?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedImageSourceUrl = imageSourceUrl?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedImageCredit = imageCredit?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedImageLicense = imageLicense?.trim()?.takeIf { it.isNotEmpty() }

            val presentImageFields = listOf(
                normalizedImageUrl,
                normalizedImageSourceUrl,
                normalizedImageCredit,
                normalizedImageLicense
            ).count { it != null }

            if (presentImageFields in 1..3) {
                return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INCOMPLETE_IMAGE_ATTRIBUTION)
            }
            if (presentImageFields == 4) {
                if (!TripRemoteGateway.isValidPublicHttpsUrl(normalizedImageUrl)) {
                    return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_IMAGE_URL)
                }
                if (!TripRemoteGateway.isValidPublicHttpsUrl(normalizedImageSourceUrl)) {
                    return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_IMAGE_SOURCE_URL)
                }
                if (normalizedImageCredit!!.length > MAX_IMAGE_CREDIT_LENGTH ||
                    hasControlChars(normalizedImageCredit)
                ) {
                    return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_IMAGE_CREDIT)
                }
                if (normalizedImageLicense!!.length > MAX_IMAGE_LICENSE_LENGTH ||
                    hasControlChars(normalizedImageLicense)
                ) {
                    return AdminPlaceValidationResult.Invalid(AdminPlaceValidationError.INVALID_IMAGE_LICENSE)
                }
            }

            return AdminPlaceValidationResult.Valid(
                AdminPlaceDraft(
                    id = normalizedId,
                    name = trimmedName,
                    description = trimmedDescription,
                    category = normalizedCategory,
                    regionId = trimmedRegionId,
                    regionName = trimmedRegionName,
                    countryCode = normalizedCountryCode,
                    latitude = lat,
                    longitude = lng,
                    sourceUrl = trimmedSourceUrl,
                    verifiedOn = trimmedVerifiedOn,
                    imageUrl = normalizedImageUrl,
                    imageSourceUrl = normalizedImageSourceUrl,
                    imageCredit = normalizedImageCredit,
                    imageLicense = normalizedImageLicense
                )
            )
        }

        private fun hasControlChars(value: String, allowNewlines: Boolean = false): Boolean =
            value.any { ch ->
                ch.isISOControl() && (!allowNewlines || (ch != '\n' && ch != '\r' && ch != '\t'))
            }
    }
}

/** Kết quả kiểm tra đầu vào biểu mẫu địa điểm phía client. */
enum class AdminPlaceValidationError {
    INVALID_ID,
    INVALID_NAME,
    INVALID_DESCRIPTION,
    INVALID_CATEGORY,
    INVALID_REGION_ID,
    INVALID_REGION_NAME,
    INVALID_COUNTRY_CODE,
    INVALID_COORDINATES,
    INVALID_SOURCE_URL,
    INVALID_VERIFIED_ON,
    INCOMPLETE_IMAGE_ATTRIBUTION,
    INVALID_IMAGE_URL,
    INVALID_IMAGE_SOURCE_URL,
    INVALID_IMAGE_CREDIT,
    INVALID_IMAGE_LICENSE
}

sealed interface AdminPlaceValidationResult {
    data class Valid(val draft: AdminPlaceDraft) : AdminPlaceValidationResult
    data class Invalid(val error: AdminPlaceValidationError) : AdminPlaceValidationResult
}

/** Bộ lọc trạng thái hiển thị của địa điểm quản trị. */
enum class AdminPlaceVisibilityFilter(val wireValue: String) {
    ALL("all"),
    ACTIVE("active"),
    HIDDEN("hidden")
}

/** Mã nguyên nhân đã được làm sạch cho các thao tác quản trị địa điểm. */
enum class AdminPlaceErrorReason(val defaultMessage: String) {
    VALIDATION("Thông tin địa điểm không hợp lệ. Vui lòng kiểm tra lại."),
    DUPLICATE_ID("Mã địa điểm này đã tồn tại trên hệ thống."),
    VERSION_CONFLICT("Địa điểm đã được cập nhật bởi phiên khác. Vui lòng tải lại bản mới nhất."),
    NOT_FOUND("Không tìm thấy địa điểm trên máy chủ."),
    UNAVAILABLE("Dịch vụ quản lý địa điểm tạm thời không khả dụng. Vui lòng thử lại sau.")
}

/** Lỗi nghiệp vụ hoặc dịch vụ đã được làm sạch khi gọi API địa điểm quản trị. */
class AdminPlaceApiException internal constructor(
    val statusCode: Int,
    val reason: AdminPlaceErrorReason
) : IOException(reason.defaultMessage)

/** Trạng thái tài khoản người dùng được quản lý bởi quản trị viên (/api/admin/users). */
enum class AdminUserStatus(val wireValue: String) {
    ACTIVE("active"),
    LOCKED("locked"),
    DELETED("deleted");

    companion object {
        fun fromWire(value: String): AdminUserStatus? = entries.firstOrNull { it.wireValue == value }
    }
}

/** Bộ lọc vai trò khi liệt kê tài khoản quản trị. */
enum class AdminUserRoleFilter(val wireValue: String) {
    ALL("all"),
    USER("user"),
    ADMIN("admin")
}

/** Bộ lọc trạng thái khi liệt kê tài khoản quản trị. */
enum class AdminUserStatusFilter(val wireValue: String) {
    ALL("all"),
    ACTIVE("active"),
    LOCKED("locked"),
    DELETED("deleted")
}

/** Hồ sơ tài khoản thật từ máy chủ (/api/admin/users). */
data class AdminManagedUser(
    val uid: String,
    val email: String,
    val name: String,
    val location: String?,
    val role: String,
    val status: AdminUserStatus,
    val version: String
)

/** Trang danh sách tài khoản quản trị từ backend. */
data class AdminManagedUserPage(
    val items: List<AdminManagedUser>,
    val page: Int,
    val pageSize: Int,
    val hasMore: Boolean
)

/** Kết quả kiểm tra đầu vào biểu mẫu cập nhật hồ sơ tài khoản phía client. */
enum class AdminUserProfileValidationError {
    INVALID_NAME,
    INVALID_LOCATION
}

sealed interface AdminUserProfileValidationResult {
    data class Valid(val draft: AdminUserProfileDraft) : AdminUserProfileValidationResult
    data class Invalid(val error: AdminUserProfileValidationError) : AdminUserProfileValidationResult
}

/** Dữ liệu cập nhật hồ sơ SQL của tài khoản (không thay đổi email/UID/mật khẩu Firebase). */
data class AdminUserProfileDraft(
    val name: String,
    val location: String?
) {
    companion object {
        private const val MAX_NAME_LENGTH = 150
        private const val MAX_LOCATION_LENGTH = 200

        fun validate(name: String, location: String?): AdminUserProfileValidationResult {
            val trimmedName = name.trim()
            if (trimmedName.isEmpty() || trimmedName.length > MAX_NAME_LENGTH || trimmedName.any { it.isISOControl() }) {
                return AdminUserProfileValidationResult.Invalid(AdminUserProfileValidationError.INVALID_NAME)
            }
            val trimmedLocation = location?.trim()?.takeIf { it.isNotEmpty() }
            if (trimmedLocation != null &&
                (trimmedLocation.length > MAX_LOCATION_LENGTH || trimmedLocation.any { it.isISOControl() })
            ) {
                return AdminUserProfileValidationResult.Invalid(AdminUserProfileValidationError.INVALID_LOCATION)
            }
            return AdminUserProfileValidationResult.Valid(AdminUserProfileDraft(trimmedName, trimmedLocation))
        }
    }
}

/** Mã nguyên nhân đã được làm sạch cho các thao tác quản lý tài khoản. */
enum class AdminUserErrorReason(val defaultMessage: String) {
    VALIDATION("Thông tin cập nhật tài khoản không hợp lệ. Vui lòng kiểm tra lại."),
    NOT_FOUND("Không tìm thấy tài khoản trên máy chủ."),
    VERSION_CONFLICT("Tài khoản đã được thay đổi ở phiên khác. Vui lòng tải lại bản mới nhất."),
    SELF_PROTECTED("Không thể tự thay đổi vai trò, khóa hoặc xóa chính tài khoản đang đăng nhập."),
    LAST_ADMIN("Không thể khóa, xóa hoặc hạ quyền quản trị viên đang hoạt động cuối cùng."),
    STATE_CONFLICT("Thao tác không hợp lệ với trạng thái hiện tại của tài khoản."),
    UNAVAILABLE("Dịch vụ quản lý tài khoản tạm thời không khả dụng. Vui lòng thử lại sau.")
}

/** Lỗi nghiệp vụ hoặc dịch vụ đã được làm sạch khi gọi API quản lý tài khoản. */
class AdminUserApiException internal constructor(
    val statusCode: Int,
    val reason: AdminUserErrorReason
) : IOException(reason.defaultMessage)

/** Backend từ chối phiên xác thực (401) hoặc quyền quản trị (403). */
class AdminRejectedException internal constructor(val statusCode: Int) : IOException(
    if (statusCode == 401) "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại."
    else "Tài khoản không có quyền quản trị hoặc đã bị khóa."
) {
    val isUnauthorized: Boolean
        get() = statusCode == 401

    val isForbidden: Boolean
        get() = statusCode == 403
}

/** Yêu cầu không có phiên Firebase phù hợp hoặc phiên đã thay đổi. */
class AdminSessionException internal constructor(message: String) : IOException(message)

/** Cổng dữ liệu quản trị dùng phiên Firebase thật, không đọc hay lưu dữ liệu cục bộ. */
class AdminGateway internal constructor(
    private val apiClient: TravelMateApiClient,
    private val firebaseSession: FirebaseSession,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onCatalogChanged: () -> Unit = {}
) {
    private enum class ErrorMode {
        OVERVIEW,
        CREATE_USER,
        MANAGED_USER,
        PLACE
    }

    private sealed interface OptionalString {
        data class Valid(val value: String?) : OptionalString
        object Invalid : OptionalString
    }

    @Throws(IOException::class)
    suspend fun overview(uid: String): AdminOverview = request(
        expectedUid = uid,
        method = "GET",
        path = PATH_ADMIN_OVERVIEW,
        maxResponseChars = MAX_OVERVIEW_RESPONSE_CHARS,
        errorMode = ErrorMode.OVERVIEW,
        parse = ::parseOverview
    )

    /** Gửi đúng một yêu cầu tạo tài khoản bằng phiên quản trị đã xác nhận trên màn hình. */
    @Throws(IOException::class)
    internal suspend fun createUser(
        admin: FirebaseSession.Identity.Online,
        account: NewAdminAccount
    ): CreatedAdminAccount {
        try {
            return request(
                expectedUid = admin.uid,
                expectedIdentity = admin,
                requireAdminRole = true,
                method = "POST",
                path = PATH_ADMIN_USERS,
                maxResponseChars = MAX_CREATE_USER_RESPONSE_CHARS,
                successStatus = 201,
                errorMode = ErrorMode.CREATE_USER,
                bodyProvider = account::consumePayload,
                parse = { raw -> parseCreatedAccount(raw, account, admin.uid) }
            )
        } finally {
            account.clearPassword()
        }
    }

    /** Truy vấn danh sách tài khoản quản trị có tìm kiếm, lọc vai trò, trạng thái và phân trang. */
    @Throws(IOException::class)
    internal suspend fun listUsers(
        admin: FirebaseSession.Identity.Online,
        query: String? = null,
        role: AdminUserRoleFilter = AdminUserRoleFilter.ALL,
        status: AdminUserStatusFilter = AdminUserStatusFilter.ALL,
        page: Int = 1,
        pageSize: Int = 20
    ): AdminManagedUserPage {
        if (page !in 1..MAX_PAGE || pageSize !in 1..MAX_PAGE_SIZE) {
            throw AdminUserApiException(400, AdminUserErrorReason.VALIDATION)
        }
        val normalizedQuery = query?.trim()?.takeIf { it.isNotEmpty() }
        if (normalizedQuery != null &&
            (normalizedQuery.length > MAX_USER_QUERY_LENGTH || hasDisallowedControlChars(normalizedQuery))
        ) {
            throw AdminUserApiException(400, AdminUserErrorReason.VALIDATION)
        }
        val params = buildList {
            normalizedQuery?.let { add("q=${encodeQuery(it)}") }
            add("role=${role.wireValue}")
            add("status=${status.wireValue}")
            add("page=$page")
            add("pageSize=$pageSize")
        }.joinToString("&")
        return request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "GET",
            path = "$PATH_ADMIN_USERS?$params",
            maxResponseChars = MAX_USERS_PAGE_RESPONSE_CHARS,
            successStatus = 200,
            errorMode = ErrorMode.MANAGED_USER,
            parse = { raw -> parseAdminManagedUserPage(raw)?.takeIf { it.page == page && it.pageSize == pageSize } }
        )
    }

    /** Lấy chi tiết một tài khoản quản trị theo đúng Firebase UID. */
    @Throws(IOException::class)
    internal suspend fun getUser(
        admin: FirebaseSession.Identity.Online,
        uid: String
    ): AdminManagedUser {
        val validUid = requireValidUserUid(uid)
        return request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "GET",
            path = adminUserPath(validUid),
            maxResponseChars = MAX_USER_RESPONSE_CHARS,
            successStatus = 200,
            errorMode = ErrorMode.MANAGED_USER,
            parse = { raw -> parseAdminManagedUser(raw)?.takeIf { it.uid == validUid } }
        )
    }

    /** Cập nhật thông tin hồ sơ SQL (tên hiển thị, địa điểm) kèm khóa phiên bản lạc quan. */
    @Throws(IOException::class)
    internal suspend fun updateUserProfile(
        admin: FirebaseSession.Identity.Online,
        uid: String,
        version: String,
        draft: AdminUserProfileDraft
    ): AdminManagedUser {
        val validUid = requireValidUserUid(uid)
        val normalizedVersion = requireValidUserVersion(version)
        val validated = (AdminUserProfileDraft.validate(draft.name, draft.location)
            as? AdminUserProfileValidationResult.Valid)?.draft
            ?: throw AdminUserApiException(400, AdminUserErrorReason.VALIDATION)
        return request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "PUT",
            path = adminUserPath(validUid),
            maxResponseChars = MAX_USER_RESPONSE_CHARS,
            successStatus = 200,
            errorMode = ErrorMode.MANAGED_USER,
            bodyProvider = {
                JSONObject().apply {
                    put("name", validated.name)
                    put("location", validated.location ?: JSONObject.NULL)
                    put("version", normalizedVersion)
                }
            },
            parse = { raw -> parseAdminManagedUser(raw)?.takeIf { it.uid == validUid } }
        )
    }

    /** Cập nhật vai trò tài khoản (user/admin) kèm xác nhận nâng quyền admin và kiểm soát phiên bản. */
    @Throws(IOException::class)
    internal suspend fun updateUserRole(
        admin: FirebaseSession.Identity.Online,
        uid: String,
        role: AdminAccountRole,
        confirmAdmin: Boolean,
        version: String
    ): AdminManagedUser {
        val validUid = requireValidUserUid(uid)
        val normalizedVersion = requireValidUserVersion(version)
        return request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "PUT",
            path = adminUserPath(validUid, "/role"),
            maxResponseChars = MAX_USER_RESPONSE_CHARS,
            successStatus = 200,
            errorMode = ErrorMode.MANAGED_USER,
            bodyProvider = {
                JSONObject().apply {
                    put("role", role.wireValue)
                    put("confirmAdmin", confirmAdmin)
                    put("version", normalizedVersion)
                }
            },
            parse = { raw -> parseAdminManagedUser(raw)?.takeIf { it.uid == validUid && it.role == role.wireValue } }
        )
    }

    /** Cập nhật trạng thái tài khoản (active/locked/deleted) kèm kiểm soát phiên bản. */
    @Throws(IOException::class)
    internal suspend fun updateUserStatus(
        admin: FirebaseSession.Identity.Online,
        uid: String,
        status: AdminUserStatus,
        version: String
    ): AdminManagedUser {
        val validUid = requireValidUserUid(uid)
        val normalizedVersion = requireValidUserVersion(version)
        return request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "PUT",
            path = adminUserPath(validUid, "/status"),
            maxResponseChars = MAX_USER_RESPONSE_CHARS,
            successStatus = 200,
            errorMode = ErrorMode.MANAGED_USER,
            bodyProvider = {
                JSONObject().apply {
                    put("status", status.wireValue)
                    put("version", normalizedVersion)
                }
            },
            parse = { raw -> parseAdminManagedUser(raw)?.takeIf { it.uid == validUid && it.status == status } }
        )
    }

    /** Truy vấn danh sách địa điểm quản trị có lọc từ khóa, danh mục, khu vực, trạng thái hiển thị và phân trang. */
    @Throws(IOException::class)
    internal suspend fun listPlaces(
        admin: FirebaseSession.Identity.Online,
        query: String? = null,
        category: String? = null,
        regionId: String? = null,
        visibility: AdminPlaceVisibilityFilter = AdminPlaceVisibilityFilter.ALL,
        page: Int = 1,
        pageSize: Int = 20
    ): AdminPlacePage {
        if (page !in 1..MAX_PAGE || pageSize !in 1..MAX_PAGE_SIZE) {
            throw AdminPlaceApiException(400, AdminPlaceErrorReason.VALIDATION)
        }
        val params = buildList {
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { add("q=${encodeQuery(it)}") }
            category?.trim()?.takeIf { it.isNotEmpty() }?.let { add("category=${encodeQuery(it)}") }
            regionId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("regionId=${encodeQuery(it)}") }
            add("visibility=${visibility.wireValue}")
            add("page=$page")
            add("pageSize=$pageSize")
        }.joinToString("&")
        return request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "GET",
            path = "$PATH_ADMIN_PLACES?$params",
            maxResponseChars = MAX_PLACES_PAGE_RESPONSE_CHARS,
            successStatus = 200,
            errorMode = ErrorMode.PLACE,
            parse = { raw -> parseAdminPlacePage(raw)?.takeIf { it.page == page && it.pageSize == pageSize } }
        )
    }

    /** Lấy chi tiết một địa điểm quản trị theo mã. */
    @Throws(IOException::class)
    internal suspend fun getPlace(
        admin: FirebaseSession.Identity.Online,
        id: String
    ): AdminPlace {
        val normalizedId = requireValidPathId(id)
        return request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "GET",
            path = "$PATH_ADMIN_PLACES/$normalizedId",
            maxResponseChars = MAX_PLACE_RESPONSE_CHARS,
            successStatus = 200,
            errorMode = ErrorMode.PLACE,
            parse = { raw -> parseAdminPlace(raw)?.takeIf { it.id == normalizedId } }
        )
    }

    /** Tạo mới một địa điểm trong danh mục quản trị và làm mới bộ nhớ đệm danh mục công khai. */
    @Throws(IOException::class)
    internal suspend fun createPlace(
        admin: FirebaseSession.Identity.Online,
        draft: AdminPlaceDraft
    ): AdminPlace {
        val place = request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "POST",
            path = PATH_ADMIN_PLACES,
            maxResponseChars = MAX_PLACE_RESPONSE_CHARS,
            successStatus = 201,
            errorMode = ErrorMode.PLACE,
            bodyProvider = { buildPlacePayload(draft, includeId = true, version = null) },
            parse = { raw -> parseAdminPlace(raw)?.takeIf { draft.id.isNullOrBlank() || it.id == draft.id.trim() } }
        )
        onCatalogChanged()
        return place
    }

    /** Cập nhật toàn phần một địa điểm kèm khóa phiên bản lạc quan (optimistic concurrency). */
    @Throws(IOException::class)
    internal suspend fun updatePlace(
        admin: FirebaseSession.Identity.Online,
        id: String,
        version: String,
        draft: AdminPlaceDraft
    ): AdminPlace {
        val normalizedId = requireValidPathId(id)
        val normalizedVersion = requireValidVersion(version)
        val place = request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "PUT",
            path = "$PATH_ADMIN_PLACES/$normalizedId",
            maxResponseChars = MAX_PLACE_RESPONSE_CHARS,
            successStatus = 200,
            errorMode = ErrorMode.PLACE,
            bodyProvider = { buildPlacePayload(draft, includeId = false, version = normalizedVersion) },
            parse = { raw -> parseAdminPlace(raw)?.takeIf { it.id == normalizedId } }
        )
        onCatalogChanged()
        return place
    }

    /** Ẩn hoặc khôi phục hiển thị một địa điểm kèm kiểm soát phiên bản. */
    @Throws(IOException::class)
    internal suspend fun setPlaceVisibility(
        admin: FirebaseSession.Identity.Online,
        id: String,
        isHidden: Boolean,
        version: String
    ): AdminPlace {
        val normalizedId = requireValidPathId(id)
        val normalizedVersion = requireValidVersion(version)
        val place = request(
            expectedUid = admin.uid,
            expectedIdentity = admin,
            requireAdminRole = true,
            method = "PUT",
            path = "$PATH_ADMIN_PLACES/$normalizedId/visibility",
            maxResponseChars = MAX_PLACE_RESPONSE_CHARS,
            successStatus = 200,
            errorMode = ErrorMode.PLACE,
            bodyProvider = {
                JSONObject().apply {
                    put("isHidden", isHidden)
                    put("version", normalizedVersion)
                }
            },
            parse = { raw -> parseAdminPlace(raw)?.takeIf { it.id == normalizedId && it.isHidden == isHidden } }
        )
        onCatalogChanged()
        return place
    }

    private suspend fun <T : Any> request(
        expectedUid: String,
        expectedIdentity: FirebaseSession.Identity.Online? = null,
        requireAdminRole: Boolean = false,
        method: String,
        path: String,
        maxResponseChars: Int,
        successStatus: Int? = null,
        errorMode: ErrorMode = ErrorMode.OVERVIEW,
        bodyProvider: (() -> JSONObject)? = null,
        parse: (String) -> T?
    ): T {
        val (session, response) = withContext(ioDispatcher) {
            val session = (firebaseSession.activeIdentity() as? FirebaseSession.Identity.Online)
                ?.takeIf {
                    expectedUid.isNotBlank() &&
                        it.uid == expectedUid &&
                        (expectedIdentity == null || it === expectedIdentity) &&
                        (!requireAdminRole || it.role == ROLE_ADMIN)
                }
                ?: throw AdminSessionException("Không có phiên Firebase phù hợp để thực hiện thao tác quản trị.")
            val token = getToken(session, expectedIdentity, forceRefresh = false)
                ?: throw AdminSessionException("Không thể xác thực phiên Firebase. Vui lòng thử lại.")
            val payload = bodyProvider?.invoke()
            requireCurrent(session, expectedIdentity)
            var response = send(session, expectedIdentity, method, path, token, maxResponseChars, payload)
            // Không tự động phát lại các thao tác ghi khi mở rộng cổng quản trị.
            if (response.statusCode == 401 && method.equals("GET", ignoreCase = true)) {
                val refreshed = getToken(session, expectedIdentity, forceRefresh = true)
                if (refreshed != null) {
                    response = send(session, expectedIdentity, method, path, refreshed, maxResponseChars, payload)
                }
            }
            session to response
        }

        requireCurrent(session, expectedIdentity)
        val isSuccess = if (successStatus != null) {
            response.statusCode == successStatus
        } else {
            response.statusCode in 200..299
        }
        if (isSuccess) {
            val result = withContext(ioDispatcher) { parse(response.body) }
            requireCurrent(session, expectedIdentity)
            return result ?: throw IOException("Dữ liệu quản trị từ máy chủ không hợp lệ.")
        }
        return when (response.statusCode) {
            401, 403 -> throw AdminRejectedException(response.statusCode)
            404 -> when (errorMode) {
                ErrorMode.PLACE -> throw AdminPlaceApiException(404, AdminPlaceErrorReason.NOT_FOUND)
                ErrorMode.MANAGED_USER -> throw AdminUserApiException(404, AdminUserErrorReason.NOT_FOUND)
                ErrorMode.CREATE_USER -> throw AdminAccountCreateException(AdminAccountCreateErrorReason.UNAVAILABLE)
                ErrorMode.OVERVIEW -> throw IOException("Không thể tải dữ liệu quản trị từ máy chủ. Vui lòng thử lại.")
            }
            409 -> when (errorMode) {
                ErrorMode.PLACE -> {
                    val code = withContext(ioDispatcher) { parseProblemCode(response.body) }
                    requireCurrent(session, expectedIdentity)
                    val reason = when (code) {
                        PROBLEM_CODE_PLACE_ID_CONFLICT -> AdminPlaceErrorReason.DUPLICATE_ID
                        PROBLEM_CODE_PLACE_VERSION_CONFLICT -> AdminPlaceErrorReason.VERSION_CONFLICT
                        else -> AdminPlaceErrorReason.UNAVAILABLE
                    }
                    throw AdminPlaceApiException(409, reason)
                }
                ErrorMode.MANAGED_USER -> {
                    val code = withContext(ioDispatcher) { parseProblemCode(response.body) }
                    requireCurrent(session, expectedIdentity)
                    val reason = when (code) {
                        PROBLEM_CODE_USER_VERSION_CONFLICT -> AdminUserErrorReason.VERSION_CONFLICT
                        PROBLEM_CODE_USER_SELF_PROTECTED -> AdminUserErrorReason.SELF_PROTECTED
                        PROBLEM_CODE_USER_LAST_ADMIN -> AdminUserErrorReason.LAST_ADMIN
                        PROBLEM_CODE_USER_STATE_CONFLICT -> AdminUserErrorReason.STATE_CONFLICT
                        else -> AdminUserErrorReason.UNAVAILABLE
                    }
                    throw AdminUserApiException(409, reason)
                }
                ErrorMode.CREATE_USER -> throw AdminAccountCreateException(AdminAccountCreateErrorReason.DUPLICATE_EMAIL)
                ErrorMode.OVERVIEW -> throw IOException("Không thể tải dữ liệu quản trị từ máy chủ. Vui lòng thử lại.")
            }
            400, 422 -> when (errorMode) {
                ErrorMode.PLACE -> throw AdminPlaceApiException(response.statusCode, AdminPlaceErrorReason.VALIDATION)
                ErrorMode.MANAGED_USER -> throw AdminUserApiException(response.statusCode, AdminUserErrorReason.VALIDATION)
                ErrorMode.CREATE_USER -> throw AdminAccountCreateException(AdminAccountCreateErrorReason.VALIDATION)
                ErrorMode.OVERVIEW -> throw IOException("Không thể tải dữ liệu quản trị từ máy chủ. Vui lòng thử lại.")
            }
            else -> when (errorMode) {
                ErrorMode.PLACE -> throw AdminPlaceApiException(response.statusCode, AdminPlaceErrorReason.UNAVAILABLE)
                ErrorMode.MANAGED_USER -> throw AdminUserApiException(response.statusCode, AdminUserErrorReason.UNAVAILABLE)
                ErrorMode.CREATE_USER -> {
                    val problem = if (response.statusCode == 503) parseObject(response.body) else null
                    val reference = (problem?.opt("recoveryId") as? String)?.takeIf {
                        problem.opt("code") == "provisioning_recovery_required" && it.matches(Regex("[0-9a-f]{32}"))
                    }
                    if (reference != null) throw AdminAccountCreateException(AdminAccountCreateErrorReason.RECOVERY_REQUIRED, reference)
                    throw AdminAccountCreateException(AdminAccountCreateErrorReason.UNAVAILABLE)
                }
                ErrorMode.OVERVIEW -> throw IOException("Không thể tải dữ liệu quản trị từ máy chủ. Vui lòng thử lại.")
            }
        }
    }

    private suspend fun getToken(
        session: FirebaseSession.Identity.Online,
        expectedIdentity: FirebaseSession.Identity.Online?,
        forceRefresh: Boolean
    ): String? {
        requireCurrent(session, expectedIdentity)
        val token = try {
            firebaseSession.getIdTokenBlocking(session.uid, forceRefresh)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        requireCurrent(session, expectedIdentity)
        return token
    }

    private suspend fun send(
        session: FirebaseSession.Identity.Online,
        expectedIdentity: FirebaseSession.Identity.Online?,
        method: String,
        path: String,
        token: String,
        maxResponseChars: Int,
        body: JSONObject?
    ): TravelMateApiClient.ApiResponse {
        requireCurrent(session, expectedIdentity)
        val response = try {
            apiClient.request(method, path, token, body, maxResponseChars)
        } catch (e: CancellationException) {
            throw e
        } catch (e: TravelMateApiClient.ResponseTooLargeException) {
            requireCurrent(session, expectedIdentity)
            // Giữ mã trạng thái từ chối/nghiệp vụ ngay cả khi máy chủ gửi nội dung lỗi quá lớn.
            when (val status = e.statusCode) {
                400, 401, 403, 404, 409, 422, 429, in 500..599 ->
                    return TravelMateApiClient.ApiResponse(status, "")
                else -> throw IOException("Phản hồi quản trị từ máy chủ vượt quá giới hạn.")
            }
        } catch (_: Exception) {
            requireCurrent(session, expectedIdentity)
            // Không trả nội dung thô, URL, thông tin xác thực hoặc nguyên nhân của lỗi vận chuyển.
            throw IOException("Không thể kết nối máy chủ TravelMate. Vui lòng thử lại.")
        }
        requireCurrent(session, expectedIdentity)
        return response
    }

    private suspend fun requireCurrent(
        session: FirebaseSession.Identity.Online,
        expectedIdentity: FirebaseSession.Identity.Online?
    ) {
        currentCoroutineContext().ensureActive()
        // So sánh cả phiên, không chỉ UID: đăng xuất rồi đăng nhập lại cùng UID vẫn là phiên khác.
        val current = firebaseSession.activeIdentity()
        if (current !== session || (expectedIdentity != null && current !== expectedIdentity)) {
            throw AdminSessionException("Phiên đăng nhập đã thay đổi trong lúc thực hiện thao tác quản trị.")
        }
    }

    private fun requireValidPathId(id: String): String {
        val trimmed = id.trim()
        if (!AdminPlaceDraft.PLACE_ID_REGEX.matches(trimmed)) {
            throw AdminPlaceApiException(400, AdminPlaceErrorReason.VALIDATION)
        }
        return trimmed
    }

    private fun requireValidVersion(version: String): String {
        val trimmed = version.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_VERSION_LENGTH || hasDisallowedControlChars(trimmed)) {
            throw AdminPlaceApiException(400, AdminPlaceErrorReason.VALIDATION)
        }
        return trimmed
    }

    private fun requireValidUserUid(uid: String): String {
        if (uid.isBlank() || uid.length > MAX_UID_LENGTH || hasDisallowedControlChars(uid)) {
            throw AdminUserApiException(400, AdminUserErrorReason.VALIDATION)
        }
        return uid
    }

    private fun adminUserPath(uid: String, suffix: String = ""): String {
        val needsExactQuery = uid == "." || uid == ".." ||
            '/' in uid || '\\' in uid || '%' in uid ||
            uid != uid.trim() || uid.equals("by-uid", ignoreCase = true)
        return if (needsExactQuery) {
            "$PATH_ADMIN_USERS/by-uid/exact$suffix?uid=${encodeQuery(uid)}"
        } else {
            "$PATH_ADMIN_USERS/${encodePathSegment(uid)}$suffix"
        }
    }

    private fun requireValidUserVersion(version: String): String {
        val trimmed = version.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_VERSION_LENGTH || hasDisallowedControlChars(trimmed)) {
            throw AdminUserApiException(400, AdminUserErrorReason.VALIDATION)
        }
        return trimmed
    }

    private fun encodePathSegment(segment: String): String {
        val bytes = segment.toByteArray(Charsets.UTF_8)
        val encoded = StringBuilder(bytes.size)
        for (byte in bytes) {
            val code = byte.toInt() and 0xFF
            val isUnreserved = (code in 'A'.code..'Z'.code) ||
                (code in 'a'.code..'z'.code) ||
                (code in '0'.code..'9'.code) ||
                code == '-'.code || code == '.'.code || code == '_'.code || code == '~'.code
            if (isUnreserved) {
                encoded.append(code.toChar())
            } else {
                encoded.append('%')
                encoded.append(HEX_DIGITS[code ushr 4])
                encoded.append(HEX_DIGITS[code and 0x0F])
            }
        }
        return encoded.toString()
    }

    private fun buildPlacePayload(
        draft: AdminPlaceDraft,
        includeId: Boolean,
        version: String?
    ): JSONObject {
        val validated = AdminPlaceDraft.validate(draft.id, draft.name, draft.description, draft.category,
            draft.regionId, draft.regionName, draft.countryCode, draft.latitude.toString(), draft.longitude.toString(),
            draft.sourceUrl, draft.verifiedOn, draft.imageUrl, draft.imageSourceUrl, draft.imageCredit, draft.imageLicense,
            allowId = includeId)
        val fields = (validated as? AdminPlaceValidationResult.Valid)?.draft
            ?: throw AdminPlaceApiException(400, AdminPlaceErrorReason.VALIDATION)
        return JSONObject().apply {
            fields.id?.let { put("id", it) }
            put("name", fields.name)
            put("description", fields.description)
            put("category", fields.category)
            put("regionId", fields.regionId)
            put("regionName", fields.regionName)
            put("countryCode", fields.countryCode)
            put("latitude", fields.latitude)
            put("longitude", fields.longitude)
            put("sourceUrl", fields.sourceUrl)
            put("verifiedOn", fields.verifiedOn)
            fields.imageUrl?.let { put("imageUrl", it) }
            fields.imageSourceUrl?.let { put("imageSourceUrl", it) }
            fields.imageCredit?.let { put("imageCredit", it) }
            fields.imageLicense?.let { put("imageLicense", it) }
            version?.let { put("version", it) }
        }
    }

    internal fun parseOverview(body: String): AdminOverview? {
        val root = parseObject(body) ?: return null
        val userCount = root.readCount("userCount") ?: return null
        val lockedUserCount = root.readCount("lockedUserCount") ?: return null
        if (lockedUserCount > userCount) return null
        val placeCount = root.readCount("placeCount") ?: return null
        val items = root.optJSONArray("categories") ?: return null
        if (items.length() > MAX_CATEGORIES) return null
        val codes = HashSet<String>()
        val categories = buildList(items.length()) {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: return null
                val code = item.opt("code") as? String ?: return null
                if (!CATEGORY_CODE.matches(code) || !codes.add(code.lowercase(Locale.ROOT))) return null
                val count = item.readCount("count") ?: return null
                add(AdminCategoryCount(code, count))
            }
        }
        return AdminOverview(userCount, lockedUserCount, placeCount, categories)
    }

    internal fun parseCreatedAccount(
        body: String,
        requested: NewAdminAccount,
        adminUid: String
    ): CreatedAdminAccount? {
        val root = parseObject(body) ?: return null
        if (root.length() != 4) return null
        val uid = root.opt("uid") as? String ?: return null
        if (uid.isBlank() || uid != uid.trim() || uid.length > MAX_UID_LENGTH ||
            uid.any { it.isISOControl() } || uid == adminUid
        ) return null
        val email = root.opt("email") as? String ?: return null
        if (email.any { it.isISOControl() } || !email.equals(requested.email, ignoreCase = true)) return null
        val name = root.opt("name") as? String ?: return null
        if (name.any { it.isISOControl() } || name != requested.name) return null
        val roleWire = root.opt("role") as? String ?: return null
        if (roleWire != requested.role.wireValue) return null
        return CreatedAdminAccount(
            uid = uid,
            email = email,
            name = name,
            role = requested.role
        )
    }

    internal fun parseAdminManagedUserPage(body: String): AdminManagedUserPage? {
        val root = AdminPlaceJson.parse(body) ?: return null
        val itemsArray = root.optJSONArray("items") ?: return null
        if (itemsArray.length() > MAX_PAGE_SIZE) return null
        val page = root.readPositiveInt("page") ?: return null
        val pageSize = root.readPositiveInt("pageSize")?.takeIf { it <= MAX_PAGE_SIZE } ?: return null
        val hasMore = root.opt("hasMore") as? Boolean ?: return null
        if (itemsArray.length() > pageSize) return null
        val uids = HashSet<String>()
        val items = buildList(itemsArray.length()) {
            for (index in 0 until itemsArray.length()) {
                val obj = itemsArray.optJSONObject(index) ?: return null
                val user = parseAdminManagedUserObject(obj) ?: return null
                if (!uids.add(user.uid)) return null
                add(user)
            }
        }
        return AdminManagedUserPage(
            items = items,
            page = page,
            pageSize = pageSize,
            hasMore = hasMore
        )
    }

    internal fun parseAdminManagedUser(body: String): AdminManagedUser? {
        val root = AdminPlaceJson.parse(body) ?: return null
        return parseAdminManagedUserObject(root)
    }

    private fun parseAdminManagedUserObject(obj: JSONObject): AdminManagedUser? {
        val uid = (obj.opt("uid") as? String)?.takeIf {
            it.isNotBlank() && it.length <= MAX_UID_LENGTH && !hasDisallowedControlChars(it)
        } ?: return null
        val email = obj.readRequiredString("email", MAX_EMAIL_LENGTH) ?: return null
        val name = obj.readRequiredString("name", MAX_USER_NAME_LENGTH) ?: return null
        val location = when (val result = obj.readOptionalString("location", MAX_USER_LOCATION_LENGTH)) {
            OptionalString.Invalid -> return null
            is OptionalString.Valid -> result.value
        }
        val role = (obj.opt("role") as? String)?.takeIf {
            it.length <= MAX_USER_ROLE_LENGTH && !hasDisallowedControlChars(it)
        } ?: return null
        val statusWire = obj.readRequiredString("status", MAX_USER_STATUS_LENGTH) ?: return null
        val status = AdminUserStatus.fromWire(statusWire) ?: return null
        val version = obj.readRequiredString("version", MAX_VERSION_LENGTH) ?: return null
        return AdminManagedUser(
            uid = uid,
            email = email,
            name = name,
            location = location,
            role = role,
            status = status,
            version = version
        )
    }

    internal fun parseAdminPlacePage(body: String): AdminPlacePage? {
        val root = AdminPlaceJson.parse(body) ?: return null
        val itemsArray = root.optJSONArray("items") ?: return null
        if (itemsArray.length() > MAX_PAGE_SIZE) return null
        val page = root.readPositiveInt("page") ?: return null
        val pageSize = root.readPositiveInt("pageSize")?.takeIf { it <= MAX_PAGE_SIZE } ?: return null
        val hasMore = root.opt("hasMore") as? Boolean ?: return null
        if (itemsArray.length() > pageSize) return null
        val ids = HashSet<String>()
        val items = buildList(itemsArray.length()) {
            for (index in 0 until itemsArray.length()) {
                val obj = itemsArray.optJSONObject(index) ?: return null
                val place = parseAdminPlaceObject(obj) ?: return null
                if (!ids.add(place.id)) return null
                add(place)
            }
        }
        return AdminPlacePage(
            items = items,
            page = page,
            pageSize = pageSize,
            hasMore = hasMore
        )
    }

    internal fun parseAdminPlace(body: String): AdminPlace? {
        val root = AdminPlaceJson.parse(body) ?: return null
        return parseAdminPlaceObject(root)
    }

    private fun parseAdminPlaceObject(obj: JSONObject): AdminPlace? {
        val id = obj.readRequiredString("id", MAX_PLACE_ID_LENGTH) ?: return null
        if (!AdminPlaceDraft.PLACE_ID_REGEX.matches(id)) return null
        val name = obj.readRequiredString("name", MAX_PLACE_NAME_LENGTH) ?: return null
        val description = obj.readRequiredString("description", MAX_PLACE_DESCRIPTION_LENGTH, allowNewlines = true) ?: return null
        val category = obj.readRequiredString("category", MAX_CATEGORY_LENGTH) ?: return null
        if (category !in AdminPlaceDraft.CANONICAL_CATEGORIES) return null
        val regionId = obj.readRequiredString("regionId", MAX_REGION_ID_LENGTH) ?: return null
        if (!AdminPlaceDraft.REGION_ID_REGEX.matches(regionId)) return null
        val regionName = obj.readRequiredString("regionName", MAX_REGION_NAME_LENGTH) ?: return null
        val countryCode = obj.readRequiredString("countryCode", MAX_COUNTRY_CODE_LENGTH) ?: return null
        if (!AdminPlaceDraft.COUNTRY_CODE_REGEX.matches(countryCode)) return null
        val latitude = obj.readRequiredDouble("latitude") ?: return null
        val longitude = obj.readRequiredDouble("longitude") ?: return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || (latitude == 0.0 && longitude == 0.0)) {
            return null
        }
        val sourceUrl = obj.readRequiredString("sourceUrl", TripRemoteGateway.MAX_URL_LENGTH) ?: return null
        if (!TripRemoteGateway.isValidPublicHttpsUrl(sourceUrl)) return null
        val verifiedOn = obj.readRequiredString("verifiedOn", MAX_VERIFIED_ON_LENGTH) ?: return null
        if (TripDates.parse(verifiedOn) == null) return null

        val imageUrl = when (val result = obj.readOptionalString("imageUrl", TripRemoteGateway.MAX_URL_LENGTH)) {
            OptionalString.Invalid -> return null
            is OptionalString.Valid -> result.value?.also {
                if (!TripRemoteGateway.isValidPublicHttpsUrl(it)) return null
            }
        }
        val imageSourceUrl = when (val result = obj.readOptionalString("imageSourceUrl", TripRemoteGateway.MAX_URL_LENGTH)) {
            OptionalString.Invalid -> return null
            is OptionalString.Valid -> result.value?.also {
                if (!TripRemoteGateway.isValidPublicHttpsUrl(it)) return null
            }
        }
        val imageCredit = when (val result = obj.readOptionalString("imageCredit", MAX_IMAGE_CREDIT_LENGTH)) {
            OptionalString.Invalid -> return null
            is OptionalString.Valid -> result.value
        }
        val imageLicense = when (val result = obj.readOptionalString("imageLicense", MAX_IMAGE_LICENSE_LENGTH)) {
            OptionalString.Invalid -> return null
            is OptionalString.Valid -> result.value
        }
        if (listOf(imageUrl, imageSourceUrl, imageCredit, imageLicense).count { it != null } in 1..3) return null
        val isHidden = obj.opt("isHidden") as? Boolean ?: return null
        val version = obj.readRequiredString("version", MAX_VERSION_LENGTH) ?: return null

        return AdminPlace(
            id = id,
            name = name,
            description = description,
            category = category,
            regionId = regionId,
            regionName = regionName,
            countryCode = countryCode,
            latitude = latitude,
            longitude = longitude,
            sourceUrl = sourceUrl,
            verifiedOn = verifiedOn,
            imageUrl = imageUrl,
            imageSourceUrl = imageSourceUrl,
            imageCredit = imageCredit,
            imageLicense = imageLicense,
            isHidden = isHidden,
            version = version
        )
    }

    internal fun parseProblemCode(body: String): String? {
        val root = AdminPlaceJson.parse(body) ?: return null
        return (root.opt("code") as? String)?.takeIf {
            it.isNotEmpty() && it.length <= MAX_PROBLEM_CODE_LENGTH && !hasDisallowedControlChars(it)
        }
    }

    private fun parseObject(body: String): JSONObject? {
        return try {
            val input = JSONTokener(body)
            val value = input.nextValue() as? JSONObject
            value.takeIf { input.nextClean() == '\u0000' }
        } catch (_: JSONException) {
            null
        }
    }

    private fun JSONObject.readCount(key: String): Int? = when (val value = opt(key)) {
        is Int -> value.takeIf { it >= 0 }
        is Long -> value.takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.toInt()
        else -> null
    }

    private fun JSONObject.readPositiveInt(key: String): Int? = when (val value = opt(key)) {
        is Int -> value.takeIf { it >= 1 }
        is Long -> value.takeIf { it in 1L..Int.MAX_VALUE.toLong() }?.toInt()
        else -> null
    }

    private fun JSONObject.readRequiredDouble(key: String): Double? = when (val value = opt(key)) {
        is Double -> value.takeIf { it.isFinite() }
        is Float -> value.toDouble().takeIf { it.isFinite() }
        is Int -> value.toDouble()
        is Long -> value.toDouble()
        is Number -> value.toDouble().takeIf { it.isFinite() }
        else -> null
    }

    private fun JSONObject.readRequiredString(
        key: String,
        maxLength: Int,
        allowNewlines: Boolean = false
    ): String? {
        val raw = opt(key) as? String ?: return null
        return raw.takeIf {
            it.isNotBlank() && it == it.trim() && it.length <= maxLength && !hasDisallowedControlChars(it, allowNewlines)
        }
    }

    private fun JSONObject.readOptionalString(key: String, maxLength: Int): OptionalString {
        if (!has(key) || isNull(key)) return OptionalString.Valid(null)
        val raw = opt(key) as? String ?: return OptionalString.Invalid
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return OptionalString.Valid(null)
        if (trimmed.length > maxLength || hasDisallowedControlChars(trimmed)) return OptionalString.Invalid
        return OptionalString.Valid(trimmed)
    }

    private fun hasDisallowedControlChars(value: String, allowNewlines: Boolean = false): Boolean =
        value.any { ch ->
            ch.isISOControl() && (!allowNewlines || (ch != '\n' && ch != '\r' && ch != '\t'))
        }

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val PATH_ADMIN_OVERVIEW = "/api/admin/overview"
        const val PATH_ADMIN_USERS = "/api/admin/users"
        const val PATH_ADMIN_PLACES = "/api/admin/places"
        internal const val MAX_OVERVIEW_RESPONSE_CHARS = 32_768
        internal const val MAX_CREATE_USER_RESPONSE_CHARS = 8_192
        internal const val MAX_USER_RESPONSE_CHARS = 16_384
        internal const val MAX_USERS_PAGE_RESPONSE_CHARS = 262_144
        internal const val MAX_PLACE_RESPONSE_CHARS = 32_768
        internal const val MAX_PLACES_PAGE_RESPONSE_CHARS = 262_144
        private const val MAX_CATEGORIES = 256
        private const val MAX_UID_LENGTH = 128
        private const val MAX_EMAIL_LENGTH = 256
        private const val MAX_USER_NAME_LENGTH = 150
        private const val MAX_USER_LOCATION_LENGTH = 200
        private const val MAX_USER_ROLE_LENGTH = 64
        private const val MAX_USER_STATUS_LENGTH = 16
        private const val MAX_USER_QUERY_LENGTH = 200
        private const val MAX_PAGE = 1000
        private const val MAX_PAGE_SIZE = 100
        private const val MAX_PLACE_ID_LENGTH = 120
        private const val MAX_PLACE_NAME_LENGTH = 200
        private const val MAX_PLACE_DESCRIPTION_LENGTH = 4000
        private const val MAX_CATEGORY_LENGTH = 64
        private const val MAX_REGION_ID_LENGTH = 100
        private const val MAX_REGION_NAME_LENGTH = 200
        private const val MAX_COUNTRY_CODE_LENGTH = 8
        private const val MAX_VERIFIED_ON_LENGTH = 32
        private const val MAX_IMAGE_CREDIT_LENGTH = 300
        private const val MAX_IMAGE_LICENSE_LENGTH = 200
        private const val MAX_VERSION_LENGTH = 128
        private const val MAX_PROBLEM_CODE_LENGTH = 64
        private const val PROBLEM_CODE_PLACE_ID_CONFLICT = "place_id_conflict"
        private const val PROBLEM_CODE_PLACE_VERSION_CONFLICT = "place_version_conflict"
        private const val PROBLEM_CODE_USER_VERSION_CONFLICT = "admin_user_version_conflict"
        private const val PROBLEM_CODE_USER_SELF_PROTECTED = "admin_user_self_protected"
        private const val PROBLEM_CODE_USER_LAST_ADMIN = "admin_user_last_admin"
        private const val PROBLEM_CODE_USER_STATE_CONFLICT = "admin_user_state_conflict"
        private const val ROLE_ADMIN = "admin"
        private const val HEX_DIGITS = "0123456789ABCDEF"
        private val CATEGORY_CODE = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")

        fun from(context: Context): AdminGateway {
            val appContext = context.applicationContext
            val catalog = CatalogRepository.from(appContext)
            return AdminGateway(
                apiClient = TravelMateApiClient.from(appContext),
                firebaseSession = FirebaseSession.from(appContext),
                onCatalogChanged = { catalog.invalidateCache() }
            )
        }
    }
}
