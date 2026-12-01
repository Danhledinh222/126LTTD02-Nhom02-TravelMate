package com.example.travelmate.data.remote

import com.example.travelmate.data.remote.TripRemoteGateway.MediaUploadResult
import com.example.travelmate.data.remote.TripRemoteGateway.RemoteResult
import org.json.JSONObject
import java.io.IOException

/**
 * Cổng kết nối REST & multipart cho hồ sơ người dùng và ảnh đại diện.
 * Luôn xác thực bằng Firebase ID token thông qua [FirebaseSession] và [TravelMateApiClient].
 */
class ProfileRemoteGateway internal constructor(
    private val apiClient: TravelMateApiClient,
    private val firebaseSession: FirebaseSession
) {
    fun fetchCurrentUser(expectedUid: String): RemoteResult<TravelMateApiClient.BackendUser> =
        executeAuthSync(expectedUid) { token -> apiClient.fetchCurrentUser(token) }

    fun updateProfile(
        expectedUid: String,
        name: String,
        location: String?,
        avatarUrl: String?,
        replaceAvatar: Boolean = true
    ): RemoteResult<TravelMateApiClient.BackendUser> =
        executeAuthSync(expectedUid) { token ->
            apiClient.updateCurrentUser(token, name, location, avatarUrl, replaceAvatar)
        }

    fun uploadAvatar(
        expectedUid: String,
        file: TravelMateApiClient.MultipartFile
    ): RemoteResult<MediaUploadResult> = executeAuthenticated(expectedUid) { token ->
        val response = apiClient.requestMultipart(
            method = "POST",
            path = "${TripRemoteGateway.PATH_MEDIA_IMAGES}?folder=$FOLDER_AVATARS",
            idToken = token,
            file = file
        )
        if (response.statusCode in 200..299) {
            val parsed = parseMediaUploadResponse(response.body)
                ?: return@executeAuthenticated RemoteResult.Error(
                    "Phản hồi tải ảnh đại diện từ máy chủ không hợp lệ.",
                    response.statusCode
                )
            if (!TripRemoteGateway.isValidPublicHttpsUrl(parsed.url)) {
                return@executeAuthenticated RemoteResult.Error(
                    "URL ảnh đại diện trả về từ máy chủ không hợp lệ.",
                    response.statusCode
                )
            }
            RemoteResult.Success(parsed)
        } else {
            mapErrorResponse(response)
        }
    }

    private inline fun executeAuthSync(
        expectedUid: String,
        crossinline call: (String) -> TravelMateApiClient.AuthSyncResult
    ): RemoteResult<TravelMateApiClient.BackendUser> = executeAuthenticated(expectedUid) { token ->
        when (val result = call(token)) {
            is TravelMateApiClient.AuthSyncResult.Success -> RemoteResult.Success(result.user)
            is TravelMateApiClient.AuthSyncResult.Unauthorized -> RemoteResult.Error(
                message = result.message,
                statusCode = 401,
                isUnauthorized = true
            )
            is TravelMateApiClient.AuthSyncResult.Locked -> RemoteResult.Error(
                message = result.message,
                statusCode = 403,
                isUnauthorized = true
            )
            is TravelMateApiClient.AuthSyncResult.Error -> RemoteResult.Error(
                message = result.message,
                statusCode = result.statusCode,
                isNotFound = result.statusCode == 404
            )
        }
    }

    private inline fun <T> executeAuthenticated(
        expectedUid: String,
        crossinline block: (String) -> RemoteResult<T>
    ): RemoteResult<T> {
        if (expectedUid.isBlank() || firebaseSession.currentUid() != expectedUid) {
            return sessionChangedError()
        }
        val initialToken = firebaseSession.getIdTokenBlocking(expectedUid, forceRefresh = false)
            ?: return RemoteResult.Error(
                "Phiên xác thực Firebase không hợp lệ hoặc đã đăng xuất.",
                statusCode = 401,
                isUnauthorized = true
            )
        val firstAttempt = runNetworkCall { block(initialToken) }
        if (firebaseSession.currentUid() != expectedUid) {
            return sessionChangedError()
        }
        if (firstAttempt is RemoteResult.Error && firstAttempt.statusCode == 401) {
            val refreshedToken = firebaseSession.getIdTokenBlocking(expectedUid, forceRefresh = true)
                ?: return firstAttempt
            val retryAttempt = runNetworkCall { block(refreshedToken) }
            if (firebaseSession.currentUid() != expectedUid) {
                return sessionChangedError()
            }
            return retryAttempt
        }
        return firstAttempt
    }

    private inline fun <T> runNetworkCall(crossinline call: () -> RemoteResult<T>): RemoteResult<T> = try {
        call()
    } catch (_: IOException) {
        RemoteResult.Error("Không thể kết nối máy chủ TravelMate. Vui lòng kiểm tra mạng.")
    } catch (e: IllegalStateException) {
        RemoteResult.Error(e.message ?: "Chưa cấu hình địa chỉ máy chủ TravelMate.")
    } catch (e: IllegalArgumentException) {
        RemoteResult.Error(e.message ?: "Yêu cầu tới máy chủ không hợp lệ.")
    } catch (_: Exception) {
        RemoteResult.Error("Đã xảy ra lỗi khi đồng bộ hồ sơ với máy chủ.")
    }

    private fun parseMediaUploadResponse(rawBody: String): MediaUploadResult? = runCatching {
        val json = JSONObject(rawBody)
        val url = optNullableString(json, "url") ?: return null
        val publicId = optNullableString(json, "publicId") ?: ""
        val width = json.optInt("width", 0)
        val height = json.optInt("height", 0)
        val format = optNullableString(json, "format") ?: ""
        val bytes = json.optLong("bytes", 0L)
        MediaUploadResult(
            url = url,
            publicId = publicId,
            width = width,
            height = height,
            format = format,
            bytes = bytes
        )
    }.getOrNull()

    private fun mapErrorResponse(response: TravelMateApiClient.ApiResponse): RemoteResult.Error {
        val status = response.statusCode
        val message = extractProblemMessage(response.body) ?: when (status) {
            401 -> "Phiên xác thực Firebase không hợp lệ hoặc đã hết hạn."
            403 -> "Tài khoản này đã bị khóa hoặc không có quyền thực hiện."
            404 -> "Không tìm thấy hồ sơ người dùng."
            else -> "Không thể xử lý yêu cầu hồ sơ (mã lỗi $status)."
        }
        return RemoteResult.Error(
            message = message,
            statusCode = status,
            isUnauthorized = status == 401 || status == 403,
            isNotFound = status == 404
        )
    }

    private fun extractProblemMessage(rawBody: String): String? = runCatching {
        if (rawBody.isBlank()) return null
        val json = JSONObject(rawBody)
        val detail = optNullableString(json, "detail")
        val error = optNullableString(json, "error")
        val title = optNullableString(json, "title")
        val message = optNullableString(json, "message")
        detail ?: error ?: title ?: message
    }.getOrNull()

    private fun optNullableString(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key, "").trim().takeIf { it.isNotEmpty() }
    }

    private fun sessionChangedError(): RemoteResult.Error = RemoteResult.Error(
        message = "Phiên đăng nhập đã thay đổi. Vui lòng thử lại.",
        statusCode = 401,
        isUnauthorized = true
    )

    companion object {
        const val FOLDER_AVATARS = "avatars"
    }
}
