package com.example.travelmate.data.remote

import android.content.Context
import android.os.Looper
import com.example.travelmate.BuildConfig
import com.example.travelmate.TravelMateApplication
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

/**
 * HTTP client dùng chung cho các API TravelMate có xác thực bằng Firebase ID token.
 */
class TravelMateApiClient internal constructor(
    private val baseUrl: String,
    private val transport: HttpTransport = UrlConnectionHttpTransport()
) {
    /** Kết quả thô trả về từ một lời gọi HTTP tới TravelMate API. */
    data class ApiResponse(
        val statusCode: Int,
        val body: String
    )

    /** Thông tin người dùng khớp với UserResponse của backend. */
    data class BackendUser(
        val uid: String,
        val email: String,
        val name: String,
        val role: String,
        val avatarUrl: String?,
        val isLocked: Boolean,
        val location: String? = null
    )

    /** Kết quả đồng bộ tài khoản qua POST /api/auth/login hoặc GET /api/auth/me. */
    sealed interface AuthSyncResult {
        data class Success(val user: BackendUser) : AuthSyncResult
        data class Locked(val message: String) : AuthSyncResult
        data class Unauthorized(val message: String) : AuthSyncResult
        data class Error(val message: String, val statusCode: Int? = null) : AuthSyncResult
    }

    /** Tệp nhị phân được truyền theo luồng cho yêu cầu multipart/form-data. */
    class MultipartFile(
        val fieldName: String,
        val fileName: String,
        val contentType: String = "application/octet-stream",
        val openStream: () -> InputStream
    )

    internal class ResponseTooLargeException(
        val statusCode: Int
    ) : IOException("Phản hồi từ máy chủ vượt quá giới hạn kích thước.")

    internal interface HttpTransport {
        fun execute(method: String, url: String, idToken: String, body: String?): ApiResponse
        fun executeBounded(
            method: String,
            url: String,
            idToken: String,
            body: String?,
            maxResponseChars: Int
        ): ApiResponse = execute(method, url, idToken, body).also {
            if (it.body.length > maxResponseChars) {
                throw ResponseTooLargeException(it.statusCode)
            }
        }
        fun executeMultipart(
            method: String,
            url: String,
            idToken: String,
            file: MultipartFile,
            fields: Map<String, String>
        ): ApiResponse
    }

    /**
     * Gửi HTTP request đồng bộ tới backend với header Authorization: Bearer <idToken>.
     * Không được gọi trên luồng giao diện (main thread).
     */
    @Throws(IOException::class)
    fun request(
        method: String,
        path: String,
        idToken: String,
        body: JSONObject? = null,
        maxResponseChars: Int? = null
    ): ApiResponse {
        checkNotMainThread()
        val normalizedMethod = method.trim().uppercase(Locale.ROOT)
        require(normalizedMethod.isNotEmpty()) { "Phương thức HTTP không được để trống." }
        val targetUrl = resolveUrl(path)
        val serializedBody = body?.toString()
        return if (maxResponseChars != null) {
            require(maxResponseChars > 0) { "Giới hạn kích thước phản hồi phải lớn hơn 0." }
            transport.executeBounded(
                method = normalizedMethod,
                url = targetUrl,
                idToken = idToken,
                body = serializedBody,
                maxResponseChars = maxResponseChars
            )
        } else {
            transport.execute(
                method = normalizedMethod,
                url = targetUrl,
                idToken = idToken,
                body = serializedBody
            )
        }
    }

    /**
     * Gửi HTTP multipart/form-data theo luồng tới backend với header Authorization: Bearer <idToken>.
     * Luồng đầu vào của [file] luôn được đóng sau khi ghi; không gọi trên luồng giao diện.
     */
    @Throws(IOException::class)
    fun requestMultipart(
        method: String = "POST",
        path: String,
        idToken: String,
        file: MultipartFile,
        fields: Map<String, String> = emptyMap()
    ): ApiResponse {
        checkNotMainThread()
        val normalizedMethod = method.trim().uppercase(Locale.ROOT)
        require(normalizedMethod == "POST" || normalizedMethod == "PUT" || normalizedMethod == "PATCH") {
            "Phương thức multipart phải là POST, PUT hoặc PATCH."
        }
        require(file.fieldName.isNotBlank()) { "Tên trường tệp multipart không được để trống." }
        val targetUrl = resolveUrl(path)
        return transport.executeMultipart(
            method = normalizedMethod,
            url = targetUrl,
            idToken = idToken,
            file = file,
            fields = fields
        )
    }

    /** Đồng bộ hoặc tạo tài khoản trên backend bằng POST /api/auth/login. */
    fun loginWithFirebaseToken(
        idToken: String,
        name: String? = null,
        avatarUrl: String? = null
    ): AuthSyncResult {
        if (idToken.isBlank()) {
            return AuthSyncResult.Unauthorized("Thiếu Firebase ID token.")
        }
        val payload = JSONObject()
        name?.trim()?.takeIf { it.isNotEmpty() }?.let {
            payload.put("name", it.take(MAX_NAME_LENGTH))
        }
        avatarUrl?.trim()
            ?.takeIf { it.startsWith("https://", ignoreCase = true) && it.length <= MAX_AVATAR_URL_LENGTH }
            ?.let { payload.put("avatarUrl", it) }

        return executeAuthRequest("POST", PATH_AUTH_LOGIN, idToken, payload)
    }

    /** Truy vấn thông tin người dùng hiện tại qua GET /api/auth/me. */
    fun fetchCurrentUser(idToken: String): AuthSyncResult {
        if (idToken.isBlank()) {
            return AuthSyncResult.Unauthorized("Thiếu Firebase ID token.")
        }
        return executeAuthRequest("GET", PATH_AUTH_ME, idToken, null)
    }

    /** Cập nhật tên hiển thị, nơi sinh sống và ảnh đại diện người dùng hiện tại qua PUT /api/auth/me. */
    fun updateCurrentUser(
        idToken: String,
        name: String,
        location: String? = null,
        avatarUrl: String? = null,
        replaceAvatar: Boolean = true
    ): AuthSyncResult {
        if (idToken.isBlank()) {
            return AuthSyncResult.Unauthorized("Thiếu Firebase ID token.")
        }
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            return AuthSyncResult.Error("Tên hiển thị không được để trống.")
        }
        val trimmedLocation = location?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_LOCATION_LENGTH)
        val trimmedAvatar = avatarUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (replaceAvatar && trimmedAvatar != null &&
            (!trimmedAvatar.startsWith("https://", ignoreCase = true) || trimmedAvatar.length > MAX_AVATAR_URL_LENGTH)
        ) {
            return AuthSyncResult.Error("Ảnh đại diện phải là URL HTTPS hợp lệ.")
        }
        val payload = JSONObject().apply {
            put("name", trimmedName.take(MAX_NAME_LENGTH))
            put("location", trimmedLocation ?: JSONObject.NULL)
            if (replaceAvatar) {
                put("avatarUrl", trimmedAvatar ?: JSONObject.NULL)
            }
        }
        return executeAuthRequest("PUT", PATH_AUTH_ME, idToken, payload)
    }

    private fun executeAuthRequest(
        method: String,
        path: String,
        idToken: String,
        payload: JSONObject?
    ): AuthSyncResult = try {
        val response = request(method, path, idToken, payload)
        parseAuthResponse(response)
    } catch (_: IOException) {
        AuthSyncResult.Error("Không thể kết nối máy chủ TravelMate. Vui lòng kiểm tra mạng hoặc URL API.")
    } catch (e: IllegalStateException) {
        AuthSyncResult.Error(e.message ?: "Chưa cấu hình địa chỉ máy chủ TravelMate.")
    } catch (e: IllegalArgumentException) {
        AuthSyncResult.Error(e.message ?: "Đường dẫn API không hợp lệ.")
    } catch (_: Exception) {
        AuthSyncResult.Error("Đã xảy ra lỗi khi đồng bộ tài khoản với máy chủ.")
    }

    private fun parseAuthResponse(response: ApiResponse): AuthSyncResult {
        val status = response.statusCode
        if (status in 200..299) {
            val user = parseUserResponse(response.body)
                ?: return AuthSyncResult.Error("Phản hồi tài khoản từ máy chủ không hợp lệ.", status)
            if (user.isLocked) {
                return AuthSyncResult.Locked("Tài khoản này đã bị quản trị viên khóa.")
            }
            return AuthSyncResult.Success(user)
        }

        val problemMessage = extractProblemMessage(response.body)
        return when (status) {
            403 -> AuthSyncResult.Locked(
                problemMessage ?: "Tài khoản này đã bị quản trị viên khóa."
            )
            401 -> AuthSyncResult.Unauthorized(
                problemMessage ?: "Phiên xác thực Firebase không hợp lệ hoặc đã hết hạn."
            )
            else -> AuthSyncResult.Error(
                problemMessage ?: "Không thể xác thực với máy chủ TravelMate (mã lỗi $status).",
                status
            )
        }
    }

    private fun parseUserResponse(rawBody: String): BackendUser? = runCatching {
        val json = JSONObject(rawBody)
        val uid = json.opt("uid") as? String ?: return null
        if (uid.isBlank() || uid.length > 128 || uid != uid.trim()) return null
        val email = json.optString("email", "").trim()
        val name = json.optString("name", "").trim()
        val role = if (json.opt("role") == "admin") "admin" else "user"
        val avatarUrl = if (json.isNull("avatarUrl")) {
            null
        } else {
            json.optString("avatarUrl", "").trim().takeIf { it.isNotEmpty() }
        }
        val location = if (!json.has("location") || json.isNull("location")) {
            null
        } else {
            json.optString("location", "").trim().takeIf { it.isNotEmpty() }
        }
        val isLocked = json.optBoolean("isLocked", false)
        BackendUser(
            uid = uid,
            email = email,
            name = name,
            role = role,
            avatarUrl = avatarUrl,
            isLocked = isLocked,
            location = location
        )
    }.getOrNull()

    private fun extractProblemMessage(rawBody: String): String? = runCatching {
        if (rawBody.isBlank()) return null
        val json = JSONObject(rawBody)
        val detail = if (json.isNull("detail")) "" else json.optString("detail", "").trim()
        val title = if (json.isNull("title")) "" else json.optString("title", "").trim()
        val message = if (json.isNull("message")) "" else json.optString("message", "").trim()
        detail.ifEmpty { title }.ifEmpty { message }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun resolveUrl(path: String): String {
        val trimmedPath = path.trim()
        // Không chuyển Bearer token tới host khác, kể cả qua một đường dẫn tuyệt đối.
        require(trimmedPath.isNotEmpty() && !trimmedPath.startsWith("//") &&
            ':' !in trimmedPath.substringBefore('?') && '\\' !in trimmedPath && '#' !in trimmedPath) {
            "Đường dẫn API phải tương đối với TRAVELMATE_API_BASE_URL."
        }
        val cleanBase = baseUrl.trim().trimEnd('/')
        val origin = runCatching { URL(cleanBase) }.getOrNull()
        check(origin != null && origin.protocol in setOf("http", "https") &&
            origin.host.isNotBlank() && origin.userInfo == null && origin.query == null && origin.ref == null) {
            "TRAVELMATE_API_BASE_URL không hợp lệ."
        }
        check(origin.protocol == "https" || (BuildConfig.DEBUG && origin.host in LOCAL_HOSTS)) {
            "Máy chủ TravelMate phải dùng HTTPS, trừ địa chỉ phát triển cục bộ trong bản debug."
        }
        val normalizedPath = if (trimmedPath.startsWith("/")) trimmedPath else "/$trimmedPath"
        return "$cleanBase$normalizedPath"
    }

    private fun checkNotMainThread() {
        val onMainThread = runCatching {
            val mainLooper = Looper.getMainLooper()
            mainLooper != null && Looper.myLooper() == mainLooper
        }.getOrDefault(false)
        check(!onMainThread) { "Không được gọi TravelMateApiClient.request trên luồng giao diện." }
    }

    private class UrlConnectionHttpTransport : HttpTransport {
        override fun execute(method: String, url: String, idToken: String, body: String?): ApiResponse =
            executeInternal(method, url, idToken, body, maxResponseChars = null)

        override fun executeBounded(
            method: String,
            url: String,
            idToken: String,
            body: String?,
            maxResponseChars: Int
        ): ApiResponse = executeInternal(method, url, idToken, body, maxResponseChars = maxResponseChars)

        private fun executeInternal(
            method: String,
            url: String,
            idToken: String,
            body: String?,
            maxResponseChars: Int?
        ): ApiResponse {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                // Give the planner's bounded 20-second upstream call time to return a backend response.
                readTimeout = if (url.endsWith(PlannerGateway.PATH_PLANNER_GENERATE)) 30_000 else READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", "application/json")
                if (idToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $idToken")
                    setRequestProperty("Cache-Control", "no-store")
                    setRequestProperty("Pragma", "no-cache")
                }
                if (body != null) {
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    doOutput = true
                } else if (method == "POST" || method == "PUT" || method == "PATCH") {
                    doOutput = true
                    setFixedLengthStreamingMode(0)
                }
            }
            return try {
                if (body != null) {
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    try {
                        // Stream admin mutation bodies once; don't let HttpURLConnection buffer and replay them.
                        if ((method == "POST" || method == "PUT") &&
                            (connection.url.path.endsWith(AdminGateway.PATH_ADMIN_USERS) ||
                                connection.url.path.contains("${AdminGateway.PATH_ADMIN_USERS}/") ||
                                connection.url.path.endsWith(AdminGateway.PATH_ADMIN_PLACES) ||
                                connection.url.path.contains("${AdminGateway.PATH_ADMIN_PLACES}/"))
                        ) {
                            connection.setFixedLengthStreamingMode(bytes.size)
                        }
                        connection.outputStream.use { it.write(bytes) }
                    } finally {
                        bytes.fill(0)
                    }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val responseBody = if (maxResponseChars != null) {
                    readBoundedText(stream, maxResponseChars, code)
                } else {
                    stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                }
                ApiResponse(statusCode = code, body = responseBody)
            } finally {
                connection.disconnect()
            }
        }

        private fun readBoundedText(
            stream: InputStream?,
            maxResponseChars: Int,
            statusCode: Int
        ): String {
            if (stream == null) return ""
            return stream.bufferedReader(Charsets.UTF_8).use { reader ->
                val text = StringBuilder()
                val buffer = CharArray(4096)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    text.append(buffer, 0, count)
                    if (text.length > maxResponseChars) {
                        throw ResponseTooLargeException(statusCode)
                    }
                }
                text.toString()
            }
        }

        override fun executeMultipart(
            method: String,
            url: String,
            idToken: String,
            file: MultipartFile,
            fields: Map<String, String>
        ): ApiResponse {
            val boundary = "----TravelMateBoundary${UUID.randomUUID().toString().replace("-", "")}"
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = MULTIPART_READ_TIMEOUT_MS
                useCaches = false
                doOutput = true
                setChunkedStreamingMode(0)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                if (idToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $idToken")
                }
            }
            return try {
                file.openStream().use { input ->
                    BufferedOutputStream(connection.outputStream).use { out ->
                        for ((fieldKey, fieldValue) in fields) {
                            if (fieldKey.isBlank()) continue
                            val safeField = sanitizeQuotedParam(fieldKey)
                            out.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
                            out.write(
                                "Content-Disposition: form-data; name=\"$safeField\"\r\n"
                                    .toByteArray(Charsets.UTF_8)
                            )
                            out.write("Content-Type: text/plain; charset=UTF-8\r\n\r\n".toByteArray(Charsets.UTF_8))
                            out.write(fieldValue.toByteArray(Charsets.UTF_8))
                            out.write("\r\n".toByteArray(Charsets.UTF_8))
                        }
                        val safeName = sanitizeQuotedParam(file.fieldName)
                        val safeFileName = sanitizeQuotedParam(file.fileName.ifBlank { "upload.bin" })
                        val safeContentType = sanitizeHeaderValue(
                            file.contentType.ifBlank { "application/octet-stream" }
                        )
                        out.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
                        out.write(
                            "Content-Disposition: form-data; name=\"$safeName\"; filename=\"$safeFileName\"\r\n"
                                .toByteArray(Charsets.UTF_8)
                        )
                        out.write("Content-Type: $safeContentType\r\n\r\n".toByteArray(Charsets.UTF_8))
                        input.copyTo(out, MULTIPART_BUFFER_BYTES)
                        out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                ApiResponse(statusCode = code, body = responseBody)
            } finally {
                connection.disconnect()
            }
        }

        private fun sanitizeQuotedParam(value: String): String =
            value.replace("\r", "").replace("\n", "").replace("\"", "_")

        private fun sanitizeHeaderValue(value: String): String =
            value.replace("\r", "").replace("\n", "").trim().ifEmpty { "application/octet-stream" }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MULTIPART_READ_TIMEOUT_MS = 60_000
        private const val MULTIPART_BUFFER_BYTES = 8 * 1024
        private const val MAX_NAME_LENGTH = 150
        private const val MAX_LOCATION_LENGTH = 150
        private const val MAX_AVATAR_URL_LENGTH = 500
        const val PATH_AUTH_LOGIN = "/api/auth/login"
        const val PATH_AUTH_ME = "/api/auth/me"
        private val LOCAL_HOSTS = setOf("10.0.2.2", "10.0.3.2", "localhost", "127.0.0.1")

        @Volatile
        private var fallbackInstance: TravelMateApiClient? = null

        fun from(context: Context): TravelMateApiClient {
            val appContext = context.applicationContext
            val app = appContext as? TravelMateApplication
            if (app != null) return app.container.apiClient
            return fallbackInstance ?: synchronized(this) {
                fallbackInstance ?: TravelMateApiClient(BuildConfig.TRAVELMATE_API_BASE_URL).also {
                    fallbackInstance = it
                }
            }
        }
    }
}
