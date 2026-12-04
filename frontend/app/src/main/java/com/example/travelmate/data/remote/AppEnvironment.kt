package com.example.travelmate.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/** The backend profile, not the signed-in account or the build's API URL. */
internal enum class AppEnvironment {
    STANDARD, LOCAL_DEMO, UNKNOWN;

    companion object {
        suspend fun fetch(client: TravelMateApiClient): AppEnvironment = withContext(Dispatchers.IO) {
            try {
                val response = client.request("GET", "/api/environment", idToken = "", maxResponseChars = 1024)
                if (response.statusCode != 200) UNKNOWN else when (JSONObject(response.body).opt("demoEnvironment")) {
                    true -> LOCAL_DEMO
                    false -> STANDARD
                    else -> UNKNOWN
                }
            } catch (_: IOException) {
                UNKNOWN
            } catch (_: org.json.JSONException) {
                UNKNOWN
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: IllegalStateException) { // Invalid API URL in this build.
                UNKNOWN
            }
        }
    }
}
