package com.example.travelmate.data.remote

import android.content.Context
import com.example.travelmate.BuildConfig
import com.example.travelmate.domain.model.DestinationReview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/** Public reviews and account-owned publishing are separate from ReviewRepository's private Room data. */
internal class CommunityReviews(
    private val client: TravelMateApiClient,
    private val session: FirebaseSession
) {
    data class Page(val count: Int, val average: Double?, val items: List<DestinationReview>, val hasMore: Boolean, val demoEnvironment: Boolean)
    data class Draft(val stars: Int, val text: String)
    class RequestFailed(val status: Int? = null) : IOException()

    fun reporter(): FirebaseSession.Identity.Online? = session.activeIdentity() as? FirebaseSession.Identity.Online

    enum class ReportReason(val code: String) { IRRELEVANT("irrelevant"), SPAM("spam"), ABUSE("abuse"), PRIVACY("privacy") }

    suspend fun list(id: String, page: Int = 1, pageSize: Int = 20, stars: Int? = null,
                     viewer: FirebaseSession.Identity.Online? = null): Page = request {
        val filter = stars?.let { "&stars=$it" }.orEmpty()
        val token = viewer?.let(::currentToken).orEmpty()
        val json = JSONObject(send("GET", "${path(id)}?page=$page&pageSize=$pageSize$filter", token))
        if (viewer != null && reporter() !== viewer) throw RequestFailed(401)
        val count = json.getInt("count")
        val average = if (json.isNull("average")) null else json.getDouble("average")
        require(count >= 0 && ((count == 0 && average == null) || (count > 0 && average != null && average in 1.0..5.0)))
        val items = json.getJSONArray("items")
        require(items.length() <= pageSize)
        Page(count, average, List(items.length()) { index ->
            val item = items.getJSONObject(index)
            val author = item.getString("author")
            val rating = item.getInt("stars").also { require(it in 1..5) }
            val date = item.getString("updatedAt").take(10).split('-').reversed().joinToString("/")
            val ref = if (item.isNull("reportRef")) null else {
                (item.opt("reportRef") as? String)?.takeIf(REPORT_REF::matches) ?: throw RequestFailed()
            }
            DestinationReview(author, author.take(1), rating, item.getString("text"), date, reportRef = ref)
        }, json.getBoolean("hasMore"), json.optBoolean("demoEnvironment", false))
    }

    suspend fun mine(id: String, uid: String): Draft? = request {
        JSONObject(send("GET", "${path(id)}/me", token(uid))).optJSONObject("review")?.let {
            Draft(it.getInt("stars").also { stars -> require(stars in 1..5) }, it.getString("text"))
        }.also { if (session.currentUid() != uid) throw RequestFailed(401) }
    }

    suspend fun save(id: String, uid: String, draft: Draft) = request {
        send("PUT", "${path(id)}/me", token(uid), JSONObject().put("stars", draft.stars).put("text", draft.text))
        if (session.currentUid() != uid) throw RequestFailed(401)
    }

    suspend fun report(id: String, viewer: FirebaseSession.Identity.Online, ref: String, reason: ReportReason) = request {
        require(REPORT_REF.matches(ref))
        val token = currentToken(viewer)
        currentCoroutineContext().ensureActive()
        if (reporter() !== viewer) throw RequestFailed(401)
        send("POST", "${path(id)}/report", token, JSONObject().put("reportRef", ref).put("reason", reason.code))
        if (reporter() !== viewer) throw RequestFailed(401)
    }

    private fun currentToken(viewer: FirebaseSession.Identity.Online): String {
        if (reporter() !== viewer) throw RequestFailed(401)
        val value = token(viewer.uid)
        if (reporter() !== viewer) throw RequestFailed(401)
        return value
    }

    private fun token(uid: String) = session.getIdTokenBlocking(uid) ?: throw RequestFailed(401)

    private fun path(id: String): String {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,120}")))
        return "/api/places/${URLEncoder.encode(id, "UTF-8")}/reviews"
    }

    private fun send(method: String, path: String, token: String = "", body: JSONObject? = null): String {
        val response = client.request(method, path, token, body, maxResponseChars = 700_000)
        if (response.statusCode !in 200..299) throw RequestFailed(response.statusCode)
        return response.body
    }

    private suspend fun <T> request(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: RequestFailed) {
            throw e
        } catch (_: Exception) {
            throw RequestFailed()
        }
    }

    companion object {
        private val REPORT_REF = Regex("[A-Za-z0-9_-]{64,4096}")
        @Volatile internal var clientForTest: TravelMateApiClient? = null

        fun from(context: Context) = CommunityReviews(
            (if (BuildConfig.DEBUG) clientForTest else null) ?: TravelMateApiClient.from(context),
            FirebaseSession.from(context)
        )
    }
}
