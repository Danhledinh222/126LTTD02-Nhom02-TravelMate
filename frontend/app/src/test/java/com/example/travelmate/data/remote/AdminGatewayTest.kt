package com.example.travelmate.data.remote

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject

class AdminGatewayTest {
    private companion object {
        const val UID = "uid-admin"
        const val PLACE_IMAGE_URL = "https://res.cloudinary.com/test-cloud/image/upload/v1/travelmate/places/uid-admin/hoan_kiem.jpg"
        const val BODY = """{"userCount":5,"lockedUserCount":1,"placeCount":2,"categories":[{"code":"beach","count":2},{"code":"food","count":0}]}"""
    }

    private class Auth : AuthGateway {
        var user: FirebaseUserInfo? = FirebaseUserInfo(UID, "admin@example.org", "Admin", null)
        val refreshes = mutableListOf<Boolean>()
        var token: (Boolean) -> String? = { if (it) "refreshed" else "initial" }
        override fun currentUser() = user
        override fun getIdTokenBlocking(expectedUid: String, forceRefresh: Boolean): String? {
            assertEquals(UID, expectedUid)
            refreshes += forceRefresh
            return token(forceRefresh)
        }
        override fun isConfigured() = true
        override fun signInWithEmail(email: String, password: String): Nothing = error("unused")
        override fun createUserWithEmail(name: String, email: String, password: String): Nothing = error("unused")
        override fun signInWithGoogleIdToken(idToken: String): Nothing = error("unused")
        override fun sendPasswordResetEmail(email: String): Nothing = error("unused")
        override fun updateDisplayName(name: String): Nothing = error("unused")
        override fun signOut(): Unit = error("unused")
    }

    private class Fixture : TravelMateApiClient.HttpTransport {
        val auth = Auth()
        val identity = FirebaseSession.Identity.Online(UID, "admin@example.org", "Admin", "admin")
        val session = FirebaseSession(auth) { false }.apply { switchTo(identity) }
        val catalogInvalidations = AtomicInteger()
        val gateway = AdminGateway(
            TravelMateApiClient("https://api.example.org", this),
            session,
            onCatalogChanged = { catalogInvalidations.incrementAndGet() }
        )
        val sentTokens = mutableListOf<String>()
        var expectedMethod = "GET"
        var expectedUrl = "https://api.example.org/api/admin/overview"
        var capturedBody: String? = null
        var response = TravelMateApiClient.ApiResponse(200, BODY)
        var handle: () -> TravelMateApiClient.ApiResponse = { response }
        override fun execute(method: String, url: String, idToken: String, body: String?): TravelMateApiClient.ApiResponse {
            assertEquals(expectedMethod, method)
            assertEquals(expectedUrl, url)
            if (expectedMethod == "GET") assertNull(body)
            capturedBody = body
            sentTokens += idToken
            return handle()
        }
        override fun executeMultipart(method: String, url: String, idToken: String,
            file: TravelMateApiClient.MultipartFile, fields: Map<String, String>): Nothing = error("unused")
    }

    private inline fun <reified E : Throwable> failure(block: () -> Unit): E {
        try {
            block()
        } catch (e: Throwable) {
            if (e is E) return e
            throw e
        }
        throw AssertionError("Expected ${E::class.java.simpleName}")
    }

    @Test fun getsFreshOverviewWithExpectedUidTokenAndNoLocalFallback() = runBlocking {
        val f = Fixture()
        assertEquals(AdminOverview(5, 1, 2, listOf(AdminCategoryCount("beach", 2), AdminCategoryCount("food", 0))),
            f.gateway.overview(UID))
        f.response = TravelMateApiClient.ApiResponse(503, "internal-detail")
        val e = failure<IOException> { f.gateway.overview(UID) }
        assertFalse(e is AdminRejectedException)
        assertFalse(e.message.orEmpty().contains("internal-detail"))
        assertEquals(listOf("initial", "initial"), f.sentTokens)
    }

    @Test fun rejectsMalformedOversizedAndInconsistentPayloads() = runBlocking {
        val f = Fixture()
        val invalid = listOf("", "not json", "[]", "{}", "$BODY trailing", BODY.replace("5,", "\"5\","),
            BODY.replace("5,", "5.1,"), BODY.replace("5,", "2147483648,"), BODY.replace("5,", "-1,"),
            BODY.replace("5,", "0,"), BODY.replace("categories", "other"), BODY.replace("food", "beach"),
            BODY.replace("food", "Beach"), BODY.replace("food", "bad\\ncode"),
            BODY.replace("\"count\":0", "\"count\":-1"),
            BODY + " ".repeat(AdminGateway.MAX_OVERVIEW_RESPONSE_CHARS))
        for (body in invalid) {
            f.response = TravelMateApiClient.ApiResponse(200, body)
            failure<IOException> { f.gateway.overview(UID) }
        }
    }

    @Test fun unauthorizedGetCanRetryOnceWithFreshFirebaseToken() = runBlocking {
        val f = Fixture()
        f.handle = { if (f.sentTokens.last() == "initial") TravelMateApiClient.ApiResponse(401, "") else f.response }
        assertEquals(5, f.gateway.overview(UID).userCount)
        assertEquals(listOf(false, true), f.auth.refreshes)
        assertEquals(listOf("initial", "refreshed"), f.sentTokens)
    }

    @Test fun currentSessionServerRejectionsAreTypedAndNeverEchoServerDetails() = runBlocking {
        for (status in listOf(401, 403)) {
            val f = Fixture()
            f.response = TravelMateApiClient.ApiResponse(status, "private-detail".repeat(6000))
            val e = failure<AdminRejectedException> { f.gateway.overview(UID) }
            assertEquals(status, e.statusCode)
            assertEquals(status == 401, e.isUnauthorized)
            assertEquals(status == 403, e.isForbidden)
            assertFalse(e.message.orEmpty().contains("private-detail"))
            assertNull(e.cause)
            assertEquals(if (status == 401) listOf(false, true) else listOf(false), f.auth.refreshes)
        }
    }

    @Test fun requiresMatchingNonAnonymousFirebaseIdentityAndNonblankToken() = runBlocking {
        val f = Fixture()
        for (uid in listOf("", " UID ", "uid-other")) failure<AdminSessionException> { f.gateway.overview(uid) }
        for (identity in listOf(FirebaseSession.Identity.SignedOut, FirebaseSession.Identity.Demo("Demo"))) {
            f.session.switchTo(identity)
            failure<AdminSessionException> { f.gateway.overview(UID) }
        }
        f.session.switchTo(f.identity)
        val user = f.auth.user!!
        for (sdkUser in listOf(null, user.copy(uid = "uid-other"), user.copy(isAnonymous = true))) {
            f.auth.user = sdkUser
            failure<AdminSessionException> { f.gateway.overview(UID) }
        }
        assertTrue(f.auth.refreshes.isEmpty())
        f.auth.user = user
        for (token in listOf(null, "", " ")) {
            f.auth.token = { token }
            failure<AdminSessionException> { f.gateway.overview(UID) }
        }
        assertEquals(listOf(false, false, false), f.auth.refreshes)
        assertTrue(f.sentTokens.isEmpty())
    }

    @Test fun tokenFetchFailureIsSanitizedButCancellationIsPreserved() = runBlocking {
        val f = Fixture()
        f.auth.token = { throw IOException("private token detail") }
        val error = failure<AdminSessionException> { f.gateway.overview(UID) }
        assertTrue(generateSequence<Throwable>(error) { it.cause }.none {
            it.message.orEmpty().contains("private token detail")
        })
        assertTrue(f.sentTokens.isEmpty())

        f.auth.token = { throw CancellationException("cancel token fetch") }
        failure<CancellationException> { f.gateway.overview(UID) }
        assertTrue(f.sentTokens.isEmpty())
    }

    @Test fun unauthorizedGetWithoutFreshTokenDoesNotReplay() = runBlocking {
        for (missingToken in listOf(null, "", " ")) {
            val f = Fixture()
            f.response = TravelMateApiClient.ApiResponse(401, "private server detail")
            f.auth.token = { forceRefresh -> if (forceRefresh) missingToken else "initial" }
            assertEquals(401, failure<AdminRejectedException> { f.gateway.overview(UID) }.statusCode)
            assertEquals(listOf(false, true), f.auth.refreshes)
            assertEquals(listOf("initial"), f.sentTokens)
        }
    }

    @Test fun sessionChangeDuringTokenFetchPreventsHttpRequest() = runBlocking {
        val f = Fixture()
        f.auth.token = { f.session.switchTo(FirebaseSession.Identity.SignedOut); "stale-token" }
        failure<AdminSessionException> { f.gateway.overview(UID) }
        assertTrue(f.sentTokens.isEmpty())
    }

    @Test fun sessionChangeDuringHttpDiscardsSuccessAndDoesNotRejectReplacementSession() = runBlocking {
        for (status in listOf(200, 401, 403)) {
            val f = Fixture()
            f.handle = {
                f.session.switchTo(f.identity.copy()) // Even a new session for the same Firebase UID is not the old session.
                TravelMateApiClient.ApiResponse(status, BODY)
            }
            failure<AdminSessionException> { f.gateway.overview(UID) }
            assertEquals(listOf("initial"), f.sentTokens)
        }
    }

    @Test fun sanitizesTransportErrorButPreservesCancellation() = runBlocking {
        val f = Fixture()
        f.handle = { throw IOException("private transport detail") }
        val e = failure<IOException> { f.gateway.overview(UID) }
        assertFalse(e.message.orEmpty().contains("private transport detail"))
        // Coroutine stack recovery may wrap the sanitized exception in another IOException.
        assertTrue(generateSequence<Throwable>(e) { it.cause }.all {
            !it.message.orEmpty().contains("private transport detail")
        })
        f.handle = { throw CancellationException("cancelled") }
        failure<CancellationException> { f.gateway.overview(UID) }
        Unit
    }

    @Test fun createSendsExactFieldsAndConsumesPasswordBeforeTransport() = runBlocking {
        for (role in AdminAccountRole.entries) {
            val f = createFixture()
            val input = "Initial123".toCharArray()
            val account = (NewAdminAccount.validated(" New@Example.org ", input, " New User ", role)
                as NewAdminAccountResult.Valid).account
            assertTrue(input.all { it == '\u0000' })
            f.handle = {
                assertFalse(account.hasPendingPassword())
                val body = JSONObject(f.capturedBody!!)
                assertEquals(setOf("email", "password", "name", "role"), body.keys().asSequence().toSet())
                assertEquals("new@example.org", body.getString("email"))
                assertEquals("Initial123", body.getString("password"))
                assertEquals("New User", body.getString("name"))
                assertEquals(role.wireValue, body.getString("role"))
                TravelMateApiClient.ApiResponse(201, createdBody(role))
            }
            assertEquals(CreatedAdminAccount("new-uid", "new@example.org", "New User", role),
                f.gateway.createUser(f.identity, account))
            failure<AdminSessionException> { f.gateway.createUser(f.identity, account) }
            assertEquals(listOf("initial"), f.sentTokens)
        }
    }

    @Test fun createRejectsUnexpectedStatusAndInvalid201Bodies() = runBlocking {
        val body = createdBody()
        val wrongBodies = listOf("", "[]", "{}", "$body trailing", body.dropLast(1) + ",\"extra\":0}",
            body.replace("new-uid", ""), body.replace("new-uid", UID), body.replace("\"new-uid\"", "1"),
            body.replace("new@example.org", "other@example.org"), body.replace("New User", "Others"),
            createdBody(AdminAccountRole.ADMIN), body + " ".repeat(AdminGateway.MAX_CREATE_USER_RESPONSE_CHARS))
        for (response in listOf(200, 202, 204, 302).map { TravelMateApiClient.ApiResponse(it, body) } +
            wrongBodies.map { TravelMateApiClient.ApiResponse(201, it) }) {
            val f = createFixture().apply { this.response = response }
            val account = newAccount()
            failure<IOException> { f.gateway.createUser(f.identity, account) }
            assertFalse(account.hasPendingPassword())
            assertEquals(listOf("initial"), f.sentTokens)
        }
    }

    @Test fun createRejectionsAndFailuresAreSanitizedAndNeverRetried() = runBlocking {
        val responses = mapOf(400 to AdminAccountCreateErrorReason.VALIDATION,
            422 to AdminAccountCreateErrorReason.VALIDATION, 409 to AdminAccountCreateErrorReason.DUPLICATE_EMAIL,
            429 to AdminAccountCreateErrorReason.UNAVAILABLE, 503 to AdminAccountCreateErrorReason.UNAVAILABLE)
        for (status in listOf(401, 403) + responses.keys) {
            val f = createFixture().apply {
                response = TravelMateApiClient.ApiResponse(status, "private-detail".repeat(1000))
            }
            val error = failure<IOException> { f.gateway.createUser(f.identity, newAccount()) }
            if (status == 401 || status == 403) assertEquals(status, (error as AdminRejectedException).statusCode)
            else assertEquals(responses[status], (error as AdminAccountCreateException).reason)
            assertFalse(error.message.orEmpty().contains("private-detail"))
            assertEquals(listOf(false), f.auth.refreshes)
            assertEquals(listOf("initial"), f.sentTokens)
        }
        val f = createFixture().apply { handle = { throw IOException("private-detail") } }
        val account = newAccount()
        val error = failure<IOException> { f.gateway.createUser(f.identity, account) }
        assertTrue(generateSequence<Throwable>(error) { it.cause }.none { it.message.orEmpty().contains("private-detail") })
        assertFalse(account.hasPendingPassword())
        assertEquals(listOf("initial"), f.sentTokens)
    }

    @Test fun recoveryShowsOnlyValidatedReferenceAndDoesNotReplay() = runBlocking {
        val reference = "73c7c10e17d9470f8a50be0b259ca32e"
        for (value in listOf(reference, "invalid private detail")) {
            val f = createFixture().apply {
                response = TravelMateApiClient.ApiResponse(503, JSONObject().put("code", "provisioning_recovery_required")
                    .put("recoveryId", value).put("detail", "private detail").toString())
            }
            val error = failure<AdminAccountCreateException> { f.gateway.createUser(f.identity, newAccount()) }
            assertEquals(if (value == reference) reference else null, error.recoveryId)
            assertFalse(error.message.orEmpty().contains("private detail"))
            assertEquals(listOf("initial"), f.sentTokens)
        }
    }

    @Test fun createRequiresExactAdminSessionBeforeAndAfterTransport() = runBlocking {
        val f = createFixture()
        f.session.switchTo(f.identity.copy())
        val stale = newAccount()
        failure<AdminSessionException> { f.gateway.createUser(f.identity, stale) }
        assertFalse(stale.hasPendingPassword())
        val regular = f.identity.copy(role = "user")
        f.session.switchTo(regular)
        failure<AdminSessionException> { f.gateway.createUser(regular, newAccount()) }
        assertTrue(f.auth.refreshes.isEmpty())
        assertTrue(f.sentTokens.isEmpty())
        f.session.switchTo(f.identity)
        f.handle = {
            f.session.switchTo(f.identity.copy())
            TravelMateApiClient.ApiResponse(201, createdBody())
        }
        failure<AdminSessionException> { f.gateway.createUser(f.identity, newAccount()) }
        assertEquals(listOf("initial"), f.sentTokens)
    }

    @Test fun clearingPasswordDuringTokenFetchPreventsCreate() = runBlocking {
        val f = createFixture()
        val account = newAccount()
        f.auth.token = { account.clearPassword(); "initial" }
        failure<AdminSessionException> { f.gateway.createUser(f.identity, account) }
        assertTrue(f.sentTokens.isEmpty())
    }

    @Test fun loopbackCreateDoesNotFollowRedirectOrReplayAfterUnauthorized() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = AtomicInteger()
        val redirects = AtomicInteger()
        server.createContext("/api/admin/users") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            val status = if (requests.incrementAndGet() == 1) 401 else 307
            exchange.responseHeaders.set("Location", "/redirected")
            exchange.sendResponseHeaders(status, -1)
            exchange.close()
        }
        server.createContext("/redirected") { exchange ->
            redirects.incrementAndGet()
            exchange.sendResponseHeaders(500, -1)
            exchange.close()
        }
        server.start()
        try {
            val fixture = Fixture()
            val gateway = AdminGateway(TravelMateApiClient("http://127.0.0.1:${server.address.port}"), fixture.session)
            assertEquals(401, failure<AdminRejectedException> { gateway.createUser(fixture.identity, newAccount()) }.statusCode)
            assertEquals(1, requests.get())
            failure<IOException> { gateway.createUser(fixture.identity, newAccount()) }
            assertEquals(2, requests.get())
            assertEquals(0, redirects.get())
            assertEquals(listOf(false, false), fixture.auth.refreshes)
        } finally {
            server.stop(0)
        }
    }

    private fun createFixture() = Fixture().apply {
        expectedMethod = "POST"
        expectedUrl = "https://api.example.org/api/admin/users"
    }

    private fun newAccount() = (NewAdminAccount.validated("new@example.org", "Initial123".toCharArray(),
        "New User", AdminAccountRole.USER) as NewAdminAccountResult.Valid).account

    private fun createdBody(role: AdminAccountRole = AdminAccountRole.USER) =
        """{"uid":"new-uid","email":"new@example.org","name":"New User","role":"${role.wireValue}"}"""

    @Test fun loopbackTransportSetsBearerAndNoStoreHeaders() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var authorization: String? = null
        var cacheControl: String? = null
        server.createContext("/api/admin/overview") { exchange ->
            authorization = exchange.requestHeaders.getFirst("Authorization")
            cacheControl = exchange.requestHeaders.getFirst("Cache-Control")
            val bytes = BODY.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val gateway = AdminGateway(TravelMateApiClient("http://127.0.0.1:${server.address.port}"), Fixture().session)
            assertEquals(5, gateway.overview(UID).userCount)
            assertEquals("Bearer initial", authorization)
            assertEquals("no-store", cacheControl)
        } finally {
            server.stop(0)
        }
    }

    @Test fun listPlacesEncodesFiltersParsesPageAndRetriesGetAfter401() = runBlocking {
        val f = Fixture().apply {
            expectedMethod = "GET"
            expectedUrl = "https://api.example.org/api/admin/places?q=H%E1%BB%93+G%C6%B0%C6%A1m&category=culture&regionId=ha_noi&visibility=hidden&page=2&pageSize=15"
            handle = {
                if (sentTokens.last() == "initial") {
                    TravelMateApiClient.ApiResponse(401, "")
                } else {
                    TravelMateApiClient.ApiResponse(200, placePageBody(hasMore = true, page = 2, pageSize = 15))
                }
            }
        }
        val page = f.gateway.listPlaces(
            admin = f.identity,
            query = " Hồ Gươm ",
            category = "culture",
            regionId = "ha_noi",
            visibility = AdminPlaceVisibilityFilter.HIDDEN,
            page = 2,
            pageSize = 15
        )
        assertEquals(2, page.page)
        assertEquals(15, page.pageSize)
        assertTrue(page.hasMore)
        assertEquals(1, page.items.size)
        assertEquals("hoan_kiem", page.items.single().id)
        assertEquals("Hồ Hoàn Kiếm", page.items.single().name)
        assertEquals(true, page.items.single().isHidden)
        assertEquals("2026-11-30T08:00:00.0000000Z", page.items.single().version)
        assertEquals(listOf(false, true), f.auth.refreshes)
        assertEquals(listOf("initial", "refreshed"), f.sentTokens)
        assertEquals(0, f.catalogInvalidations.get())
    }

    @Test fun getPlaceFetchesSinglePlaceAndMaps404ToNotFound() = runBlocking {
        val f = Fixture().apply {
            expectedMethod = "GET"
            expectedUrl = "https://api.example.org/api/admin/places/hoan_kiem"
            response = TravelMateApiClient.ApiResponse(200, placeBody(isHidden = false))
        }
        val place = f.gateway.getPlace(f.identity, "hoan_kiem")
        assertEquals("hoan_kiem", place.id)
        assertFalse(place.isHidden)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/hoan_kiem.jpg", place.imageUrl)
        assertEquals(0, f.catalogInvalidations.get())

        f.response = TravelMateApiClient.ApiResponse(404, """{"title":"Không tìm thấy","detail":"internal-id"}""")
        val notFound = failure<AdminPlaceApiException> { f.gateway.getPlace(f.identity, "hoan_kiem") }
        assertEquals(404, notFound.statusCode)
        assertEquals(AdminPlaceErrorReason.NOT_FOUND, notFound.reason)
        assertFalse(notFound.message.orEmpty().contains("internal-id"))
    }

    @Test fun importedPlaceKeepsPartialAttributionDuringOrdinaryEdit() = runBlocking {
        val importedBody = JSONObject(placeBody()).apply {
            put("category", "city")
            put("categoryName", "Thành phố")
            put("imageCredit", JSONObject.NULL)
        }
        val f = Fixture().apply {
            expectedUrl = "https://api.example.org/api/admin/places/hoan_kiem"
            response = TravelMateApiClient.ApiResponse(200, importedBody.toString())
        }
        val imported = f.gateway.getPlace(f.identity, "hoan_kiem")
        assertEquals("city", imported.category)
        assertEquals("Thành phố", imported.categoryName)
        assertFalse(imported.isHomeFeatured)
        assertNull(imported.imageCredit)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/hoan_kiem.jpg", imported.imageUrl)
        assertEquals("https://commons.wikimedia.org/wiki/File:Hoan_Kiem.jpg", imported.imageSourceUrl)
        assertEquals("CC BY-SA 4.0", imported.imageLicense)

        f.expectedMethod = "PUT"
        f.response = TravelMateApiClient.ApiResponse(200,
            importedBody.put("version", "v2").put("name", "Tên đã sửa").toString())
        val updated = f.gateway.updatePlace(f.identity, imported.id, imported.version,
            sampleDraft().copy(name = "Tên đã sửa", category = imported.category, imageUrl = imported.imageUrl,
                imageSourceUrl = imported.imageSourceUrl, imageCredit = imported.imageCredit, imageLicense = imported.imageLicense),
            existingPlace = imported)
        assertEquals("v2", updated.version)
        assertEquals("Tên đã sửa", updated.name)
        assertNull(updated.imageCredit)
        val sent = JSONObject(f.capturedBody!!)
        assertEquals("Tên đã sửa", sent.getString("name"))
        assertEquals(imported.imageUrl, sent.getString("imageUrl"))
        assertEquals(imported.imageSourceUrl, sent.getString("imageSourceUrl"))
        assertEquals(imported.imageLicense, sent.getString("imageLicense"))
        assertFalse(sent.has("imageCredit"))
        assertEquals(1, f.catalogInvalidations.get())
    }

    @Test fun createPlaceAcceptsDynamicCategoryAndUploadedPhotoWithoutAttribution() = runBlocking {
        val f = Fixture().apply {
            expectedMethod = "POST"
            expectedUrl = "https://api.example.org/api/admin/places"
            response = TravelMateApiClient.ApiResponse(201, JSONObject(placeBody()).apply {
                put("category", "city")
                put("imageUrl", PLACE_IMAGE_URL)
                remove("imageSourceUrl")
                remove("imageCredit")
                remove("imageLicense")
            }.toString())
        }
        val created = f.gateway.createPlace(f.identity, sampleDraft().copy(category = "city",
            imageSourceUrl = null, imageCredit = null, imageLicense = null))
        assertEquals("city", created.category)
        assertEquals(PLACE_IMAGE_URL, created.imageUrl)
        val sent = JSONObject(f.capturedBody!!)
        assertEquals("city", sent.getString("category"))
        assertEquals(PLACE_IMAGE_URL, sent.getString("imageUrl"))
        assertFalse(sent.has("imageSourceUrl"))
        assertFalse(sent.has("imageCredit"))
        assertFalse(sent.has("imageLicense"))
        assertEquals(1, f.catalogInvalidations.get())
    }

    @Test fun createPlaceSendsOptionalIdAndInvalidatesCatalogOn201() = runBlocking {
        val f = Fixture().apply {
            expectedMethod = "POST"
            expectedUrl = "https://api.example.org/api/admin/places"
            response = TravelMateApiClient.ApiResponse(201, placeBody(isHidden = false))
        }
        val createdWithId = f.gateway.createPlace(f.identity, sampleDraft(id = "hoan_kiem"))
        assertEquals("hoan_kiem", createdWithId.id)
        val sentWithId = JSONObject(f.capturedBody!!)
        assertEquals("hoan_kiem", sentWithId.getString("id"))
        assertEquals("Hồ Hoàn Kiếm", sentWithId.getString("name"))
        assertEquals("culture", sentWithId.getString("category"))
        assertEquals("VN", sentWithId.getString("countryCode"))
        assertFalse(sentWithId.has("version"))
        assertEquals(1, f.catalogInvalidations.get())

        val createdAutoId = f.gateway.createPlace(f.identity, sampleDraft(id = null, withImage = false))
        assertEquals("hoan_kiem", createdAutoId.id)
        val sentAutoId = JSONObject(f.capturedBody!!)
        assertFalse(sentAutoId.has("id"))
        assertFalse(sentAutoId.has("imageUrl"))
        assertFalse(sentAutoId.has("imageSourceUrl"))
        assertFalse(sentAutoId.has("imageCredit"))
        assertFalse(sentAutoId.has("imageLicense"))
        assertEquals(2, f.catalogInvalidations.get())
    }

    @Test fun updatePlaceOmitsIdIncludesVersionAndInvalidatesCatalogOn200() = runBlocking {
        val f = Fixture().apply {
            expectedMethod = "PUT"
            expectedUrl = "https://api.example.org/api/admin/places/hoan_kiem"
            response = TravelMateApiClient.ApiResponse(200, placeBody(version = "2026-11-30T09:00:00.0000000Z"))
        }
        val updated = f.gateway.updatePlace(
            admin = f.identity,
            id = "hoan_kiem",
            version = "2026-11-30T08:00:00.0000000Z",
            draft = sampleDraft(id = "should_not_be_sent")
        )
        assertEquals("2026-11-30T09:00:00.0000000Z", updated.version)
        val body = JSONObject(f.capturedBody!!)
        assertFalse(body.has("id"))
        assertEquals("2026-11-30T08:00:00.0000000Z", body.getString("version"))
        assertEquals("Hồ Hoàn Kiếm", body.getString("name"))
        assertEquals(1, f.catalogInvalidations.get())
    }

    @Test fun setPlaceVisibilitySendsIsHiddenAndVersionAndInvalidatesCatalog() = runBlocking {
        val f = Fixture().apply {
            expectedMethod = "PUT"
            expectedUrl = "https://api.example.org/api/admin/places/hoan_kiem/visibility"
            response = TravelMateApiClient.ApiResponse(200, placeBody(isHidden = true, version = "2026-11-30T10:00:00.0000000Z"))
        }
        val hidden = f.gateway.setPlaceVisibility(
            admin = f.identity,
            id = "hoan_kiem",
            isHidden = true,
            version = "2026-11-30T08:00:00.0000000Z"
        )
        assertTrue(hidden.isHidden)
        val body = JSONObject(f.capturedBody!!)
        assertEquals(setOf("isHidden", "version"), body.keys().asSequence().toSet())
        assertTrue(body.getBoolean("isHidden"))
        assertEquals("2026-11-30T08:00:00.0000000Z", body.getString("version"))
        assertEquals(1, f.catalogInvalidations.get())
    }

    @Test fun placeEndpointsStrictlyRejectMalformedOversizedAndUnexpectedStatusPayloads() = runBlocking {
        val validPlace = placeBody()
        val invalidPlaces = listOf(
            "",
            "[]",
            "{}",
            "$validPlace trailing",
            validPlace.replace("\"category\"", "category"),
            validPlace.replace("\"isHidden\":true", "\"isHidden\":true,\"isHidden\":false"),
            JSONObject(validPlace).put("category", "Bad category").toString(),
            JSONObject(validPlace).put("id", "..").toString(),
            JSONObject(validPlace).put("countryCode", "VNM").toString(),
            JSONObject(validPlace).put("imageUrl", JSONObject.NULL).toString(),
            JSONObject(validPlace).put("imageCredit", 1).toString(),
            JSONObject(validPlace).apply { remove("isHomeFeatured") }.toString(),
            JSONObject(validPlace).put("isHomeFeatured", "false").toString(),
            validPlace.replace(""""latitude":21.0289""", """"latitude":"21.0289""""),
            validPlace.replace(""""latitude":21.0289,"longitude":105.8525""", """"latitude":0.0,"longitude":0.0"""),
            validPlace.replace(""""latitude":21.0289""", """"latitude":91.0"""),
            validPlace.replace("https://vi.wikipedia.org/wiki/Ho_Hoan_Kiem", "http://vi.wikipedia.org/wiki/Ho_Hoan_Kiem"),
            validPlace.replace("https://upload.wikimedia.org/wikipedia/commons/hoan_kiem.jpg", "https://localhost/pic.jpg"),
            validPlace.replace("2026-04-01", "2026-02-30"),
            validPlace.replace(""""isHidden":true""", """"isHidden":"true""""),
            validPlace.replace(""""version":"2026-11-30T08:00:00.0000000Z"""", """"version":"" """),
            validPlace + " ".repeat(AdminGateway.MAX_PLACE_RESPONSE_CHARS)
        )
        for (body in invalidPlaces) {
            val f = Fixture().apply {
                expectedMethod = "GET"
                expectedUrl = "https://api.example.org/api/admin/places/hoan_kiem"
                response = TravelMateApiClient.ApiResponse(200, body)
            }
            failure<IOException> { f.gateway.getPlace(f.identity, "hoan_kiem") }
        }

        val validPage = placePageBody()
        val invalidPages = listOf(
            "",
            "[]",
            "$validPage trailing",
            validPage.replace(""""page":1""", """"page":0"""),
            JSONObject(validPage).put("page", 2).toString(),
            JSONObject(validPage).put("pageSize", 10).toString(),
            """{"items":[$validPlace,$validPlace],"page":1,"pageSize":20,"hasMore":false}""",
            validPage.replace(""""pageSize":20""", """"pageSize":101"""),
            validPage.replace(""""hasMore":false""", """"hasMore":"false""""),
            """{"items":[$validPlace,$validPlace],"page":1,"pageSize":1,"hasMore":false}""",
            validPage + " ".repeat(AdminGateway.MAX_PLACES_PAGE_RESPONSE_CHARS)
        )
        for (body in invalidPages) {
            val f = Fixture().apply {
                expectedMethod = "GET"
                expectedUrl = "https://api.example.org/api/admin/places?visibility=all&page=1&pageSize=20"
                response = TravelMateApiClient.ApiResponse(200, body)
            }
            failure<IOException> { f.gateway.listPlaces(f.identity) }
        }

        // Create requires 201 (not 200); update requires 200 (not 201).
        val wrongCreate = Fixture().apply {
            expectedMethod = "POST"
            expectedUrl = "https://api.example.org/api/admin/places"
            response = TravelMateApiClient.ApiResponse(200, validPlace)
        }
        failure<IOException> { wrongCreate.gateway.createPlace(wrongCreate.identity, sampleDraft()) }
        assertEquals(0, wrongCreate.catalogInvalidations.get())

        val wrongUpdate = Fixture().apply {
            expectedMethod = "PUT"
            expectedUrl = "https://api.example.org/api/admin/places/hoan_kiem"
            response = TravelMateApiClient.ApiResponse(201, validPlace)
        }
        failure<IOException> { wrongUpdate.gateway.updatePlace(wrongUpdate.identity, "hoan_kiem", "v1", sampleDraft()) }
        assertEquals(0, wrongUpdate.catalogInvalidations.get())
    }

    @Test fun placeMutationsMapErrorsSanitizeDetailsAndNeverReplayAfter401() = runBlocking {
        val cases = listOf(
            Triple(400, """{"detail":"secret-400"}""", AdminPlaceErrorReason.VALIDATION),
            Triple(422, """{"detail":"secret-422"}""", AdminPlaceErrorReason.VALIDATION),
            Triple(404, """{"detail":"secret-404"}""", AdminPlaceErrorReason.NOT_FOUND),
            Triple(409, """{"code":"place_id_conflict","detail":"secret-dup"}""", AdminPlaceErrorReason.DUPLICATE_ID),
            Triple(409, """{"code":"place_version_conflict","detail":"secret-ver"}""", AdminPlaceErrorReason.VERSION_CONFLICT),
            Triple(409, """{"code":"unknown_conflict","detail":"secret-unk"}""", AdminPlaceErrorReason.UNAVAILABLE),
            Triple(409, "not-json-secret", AdminPlaceErrorReason.UNAVAILABLE),
            Triple(429, "secret-rate-limit", AdminPlaceErrorReason.UNAVAILABLE),
            Triple(503, "secret-503".repeat(5000), AdminPlaceErrorReason.UNAVAILABLE)
        )
        for ((status, body, expectedReason) in cases) {
            val f = Fixture().apply {
                expectedMethod = "PUT"
                expectedUrl = "https://api.example.org/api/admin/places/hoan_kiem"
                response = TravelMateApiClient.ApiResponse(status, body)
            }
            val error = failure<AdminPlaceApiException> {
                f.gateway.updatePlace(f.identity, "hoan_kiem", "v1", sampleDraft())
            }
            assertEquals(status, error.statusCode)
            assertEquals(expectedReason, error.reason)
            assertFalse(error.message.orEmpty().contains("secret"))
            assertEquals(0, f.catalogInvalidations.get())
            assertEquals(listOf(false), f.auth.refreshes)
            assertEquals(listOf("initial"), f.sentTokens)
        }

        // Verify 401 and 403 reject without replaying POST/PUT mutations.
        for (status in listOf(401, 403)) {
            val fCreate = Fixture().apply {
                expectedMethod = "POST"
                expectedUrl = "https://api.example.org/api/admin/places"
                response = TravelMateApiClient.ApiResponse(status, "secret-auth".repeat(4000))
            }
            val eCreate = failure<AdminRejectedException> { fCreate.gateway.createPlace(fCreate.identity, sampleDraft()) }
            assertEquals(status, eCreate.statusCode)
            assertFalse(eCreate.message.orEmpty().contains("secret-auth"))
            assertEquals(listOf(false), fCreate.auth.refreshes)
            assertEquals(listOf("initial"), fCreate.sentTokens)
            assertEquals(0, fCreate.catalogInvalidations.get())

            val fVis = Fixture().apply {
                expectedMethod = "PUT"
                expectedUrl = "https://api.example.org/api/admin/places/hoan_kiem/visibility"
                response = TravelMateApiClient.ApiResponse(status, "secret-vis")
            }
            val eVis = failure<AdminRejectedException> {
                fVis.gateway.setPlaceVisibility(fVis.identity, "hoan_kiem", true, "v1")
            }
            assertEquals(status, eVis.statusCode)
            assertEquals(listOf(false), fVis.auth.refreshes)
            assertEquals(listOf("initial"), fVis.sentTokens)
            assertEquals(0, fVis.catalogInvalidations.get())
        }
    }

    @Test fun placeEndpointsRequireExactAdminSessionBeforeAndAfterTransport() = runBlocking {
        // Stale copy of same UID and non-admin user must be rejected before token fetch.
        val f = Fixture().apply {
            expectedMethod = "POST"
            expectedUrl = "https://api.example.org/api/admin/places"
            response = TravelMateApiClient.ApiResponse(201, placeBody())
        }
        f.session.switchTo(f.identity.copy())
        failure<AdminSessionException> { f.gateway.listPlaces(f.identity) }
        failure<AdminSessionException> { f.gateway.getPlace(f.identity, "hoan_kiem") }
        failure<AdminSessionException> { f.gateway.createPlace(f.identity, sampleDraft()) }
        failure<AdminSessionException> { f.gateway.updatePlace(f.identity, "hoan_kiem", "v1", sampleDraft()) }
        failure<AdminSessionException> { f.gateway.setPlaceVisibility(f.identity, "hoan_kiem", true, "v1") }

        val regular = f.identity.copy(role = "user")
        f.session.switchTo(regular)
        failure<AdminSessionException> { f.gateway.listPlaces(regular) }
        failure<AdminSessionException> { f.gateway.createPlace(regular, sampleDraft()) }
        assertTrue(f.auth.refreshes.isEmpty())
        assertTrue(f.sentTokens.isEmpty())

        // A replacement for the same UID during token acquisition must not reach HTTP.
        f.session.switchTo(f.identity)
        f.auth.token = { f.session.switchTo(f.identity.copy()); "initial" }
        failure<AdminSessionException> { f.gateway.createPlace(f.identity, sampleDraft()) }
        assertTrue(f.sentTokens.isEmpty())
        f.auth.token = { "initial" }

        // Session change during HTTP discards 201 and does not invalidate catalog.
        f.session.switchTo(f.identity)
        f.handle = {
            f.session.switchTo(f.identity.copy())
            TravelMateApiClient.ApiResponse(201, placeBody())
        }
        failure<AdminSessionException> { f.gateway.createPlace(f.identity, sampleDraft()) }
        assertEquals(listOf("initial"), f.sentTokens)
        assertEquals(0, f.catalogInvalidations.get())
    }

    @Test fun loopbackPlaceMutationsDoNotReplayAfter401OrFollowRedirect() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val postCalls = AtomicInteger()
        val putCalls = AtomicInteger()
        val visCalls = AtomicInteger()
        val redirects = AtomicInteger()

        server.createContext("/api/admin/places") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            val path = exchange.requestURI.path
            val status = when {
                exchange.requestMethod == "POST" && path == "/api/admin/places" ->
                    if (postCalls.incrementAndGet() == 1) 401 else 307
                exchange.requestMethod == "PUT" && path == "/api/admin/places/hoan_kiem" ->
                    if (putCalls.incrementAndGet() == 1) 401 else 307
                exchange.requestMethod == "PUT" && path == "/api/admin/places/hoan_kiem/visibility" ->
                    if (visCalls.incrementAndGet() == 1) 401 else 307
                else -> 500
            }
            exchange.responseHeaders.set("Location", "/redirected")
            exchange.sendResponseHeaders(status, -1)
            exchange.close()
        }
        server.createContext("/redirected") { exchange ->
            redirects.incrementAndGet()
            exchange.sendResponseHeaders(500, -1)
            exchange.close()
        }
        server.start()
        try {
            val fixture = Fixture()
            val gateway = AdminGateway(TravelMateApiClient("http://127.0.0.1:${server.address.port}"), fixture.session)
            assertEquals(401, failure<AdminRejectedException> { gateway.createPlace(fixture.identity, sampleDraft()) }.statusCode)
            assertEquals(1, postCalls.get())
            failure<AdminPlaceApiException> { gateway.createPlace(fixture.identity, sampleDraft()) }
            assertEquals(2, postCalls.get())

            assertEquals(401, failure<AdminRejectedException> {
                gateway.updatePlace(fixture.identity, "hoan_kiem", "v1", sampleDraft())
            }.statusCode)
            assertEquals(1, putCalls.get())
            failure<AdminPlaceApiException> { gateway.updatePlace(fixture.identity, "hoan_kiem", "v1", sampleDraft()) }
            assertEquals(2, putCalls.get())

            assertEquals(401, failure<AdminRejectedException> {
                gateway.setPlaceVisibility(fixture.identity, "hoan_kiem", true, "v1")
            }.statusCode)
            assertEquals(1, visCalls.get())
            failure<AdminPlaceApiException> { gateway.setPlaceVisibility(fixture.identity, "hoan_kiem", true, "v1") }
            assertEquals(2, visCalls.get())

            assertEquals(0, redirects.get())
            assertTrue(fixture.auth.refreshes.all { !it })
        } finally {
            server.stop(0)
        }
    }

    @Test fun draftValidationEnforcesCoordinatesHttpsDatesAndCompleteAttributionWhenSupplied() {
        val validNoImage = AdminPlaceDraft.validate(
            id = "",
            name = " Hồ Hoàn Kiếm ",
            description = "Biểu tượng lịch sử trung tâm Hà Nội.",
            category = "culture",
            regionId = "ha_noi",
            regionName = "Hà Nội",
            countryCode = "vn",
            latitudeRaw = "21.0289",
            longitudeRaw = "105.8525",
            sourceUrl = "https://vi.wikipedia.org/wiki/Ho_Hoan_Kiem",
            verifiedOn = "2026-04-01",
            imageUrl = "",
            imageSourceUrl = null,
            imageCredit = " ",
            imageLicense = null
        )
        assertTrue(validNoImage is AdminPlaceValidationResult.Valid)
        val draft = (validNoImage as AdminPlaceValidationResult.Valid).draft
        assertNull(draft.id)
        assertEquals("VN", draft.countryCode)
        assertNull(draft.imageUrl)

        val validWithImage = AdminPlaceDraft.validate(
            id = "hoan_kiem",
            name = "Hồ Hoàn Kiếm",
            description = "Biểu tượng lịch sử trung tâm Hà Nội.",
            category = "beach",
            regionId = "ha_noi",
            regionName = "Hà Nội",
            countryCode = "VN",
            latitudeRaw = "21.0289",
            longitudeRaw = "105.8525",
            sourceUrl = "https://vi.wikipedia.org/wiki/Ho_Hoan_Kiem",
            verifiedOn = "2026-04-01",
            imageUrl = PLACE_IMAGE_URL,
            imageSourceUrl = "https://commons.wikimedia.org/wiki/File:Hoan_Kiem.jpg",
            imageCredit = "Wikimedia Contributor",
            imageLicense = "CC BY-SA 4.0"
        )
        assertTrue(validWithImage is AdminPlaceValidationResult.Valid)

        fun assertInvalid(
            expected: AdminPlaceValidationError,
            id: String? = "hoan_kiem",
            name: String = "Hồ Hoàn Kiếm",
            description: String = "Mô tả hợp lệ.",
            category: String = "culture",
            regionId: String = "ha_noi",
            regionName: String = "Hà Nội",
            countryCode: String = "VN",
            lat: String = "21.0289",
            lng: String = "105.8525",
            sourceUrl: String = "https://vi.wikipedia.org/wiki/Ho_Hoan_Kiem",
            verifiedOn: String = "2026-04-01",
            imageUrl: String? = null,
            imageSourceUrl: String? = null,
            imageCredit: String? = null,
            imageLicense: String? = null
        ) {
            val result = AdminPlaceDraft.validate(
                id, name, description, category, regionId, regionName, countryCode,
                lat, lng, sourceUrl, verifiedOn, imageUrl, imageSourceUrl, imageCredit, imageLicense
            )
            assertEquals(AdminPlaceValidationResult.Invalid(expected), result)
        }

        assertInvalid(AdminPlaceValidationError.INVALID_ID, id = "Bad ID")
        assertInvalid(AdminPlaceValidationError.INVALID_NAME, name = " ")
        assertInvalid(AdminPlaceValidationError.INVALID_DESCRIPTION, description = "")
        assertInvalid(AdminPlaceValidationError.INVALID_CATEGORY, category = "bad category")
        assertInvalid(AdminPlaceValidationError.INVALID_REGION_ID, regionId = "Ha Noi")
        assertInvalid(AdminPlaceValidationError.INVALID_REGION_NAME, regionName = "")
        assertInvalid(AdminPlaceValidationError.INVALID_COUNTRY_CODE, countryCode = "VNM")
        assertInvalid(AdminPlaceValidationError.INVALID_COORDINATES, lat = "0", lng = "0")
        assertInvalid(AdminPlaceValidationError.INVALID_COORDINATES, lat = "NaN", lng = "105.8")
        assertInvalid(AdminPlaceValidationError.INVALID_COORDINATES, lat = "91", lng = "105.8")
        assertInvalid(AdminPlaceValidationError.INVALID_SOURCE_URL, sourceUrl = "http://example.org/place")
        assertInvalid(AdminPlaceValidationError.INVALID_SOURCE_URL, sourceUrl = "https://localhost/place")
        assertInvalid(AdminPlaceValidationError.INVALID_VERIFIED_ON, verifiedOn = "2026-02-30")
        assertInvalid(AdminPlaceValidationError.INVALID_VERIFIED_ON, verifiedOn = "1999-12-31")
        assertInvalid(AdminPlaceValidationError.INVALID_VERIFIED_ON, verifiedOn = "9999-12-31")
        assertInvalid(
            AdminPlaceValidationError.INCOMPLETE_IMAGE_ATTRIBUTION,
            imageUrl = PLACE_IMAGE_URL,
            imageCredit = "Author"
        )
        assertInvalid(
            AdminPlaceValidationError.INCOMPLETE_IMAGE_ATTRIBUTION,
            imageCredit = "Author"
        )
        assertInvalid(
            AdminPlaceValidationError.INVALID_IMAGE_URL,
            imageUrl = "https://upload.wikimedia.org/wikipedia/commons/hoan_kiem.jpg"
        )
        assertInvalid(
            AdminPlaceValidationError.INVALID_IMAGE_URL,
            imageUrl = "http://upload.wikimedia.org/pic.jpg",
            imageSourceUrl = "https://commons.wikimedia.org/wiki/File:Pic.jpg",
            imageCredit = "Author",
            imageLicense = "CC BY-SA 4.0"
        )
    }

    private fun sampleDraft(id: String? = "hoan_kiem", withImage: Boolean = true) = AdminPlaceDraft(
        id = id,
        name = "Hồ Hoàn Kiếm",
        description = "Biểu tượng lịch sử trung tâm Hà Nội.",
        category = "culture",
        regionId = "ha_noi",
        regionName = "Hà Nội",
        countryCode = "VN",
        latitude = 21.0289,
        longitude = 105.8525,
        sourceUrl = "https://vi.wikipedia.org/wiki/Ho_Hoan_Kiem",
        verifiedOn = "2026-04-01",
        imageUrl = if (withImage) PLACE_IMAGE_URL else null,
        imageSourceUrl = if (withImage) "https://commons.wikimedia.org/wiki/File:Hoan_Kiem.jpg" else null,
        imageCredit = if (withImage) "Wikimedia Contributor" else null,
        imageLicense = if (withImage) "CC BY-SA 4.0" else null
    )

    private fun placeBody(
        isHidden: Boolean = true,
        version: String = "2026-11-30T08:00:00.0000000Z"
    ) = """{"id":"hoan_kiem","name":"Hồ Hoàn Kiếm","description":"Biểu tượng lịch sử trung tâm Hà Nội.","category":"culture","regionId":"ha_noi","regionName":"Hà Nội","countryCode":"VN","latitude":21.0289,"longitude":105.8525,"sourceUrl":"https://vi.wikipedia.org/wiki/Ho_Hoan_Kiem","verifiedOn":"2026-04-01","imageUrl":"https://upload.wikimedia.org/wikipedia/commons/hoan_kiem.jpg","imageSourceUrl":"https://commons.wikimedia.org/wiki/File:Hoan_Kiem.jpg","imageCredit":"Wikimedia Contributor","imageLicense":"CC BY-SA 4.0","isHidden":$isHidden,"isHomeFeatured":false,"version":"$version"}"""

    private fun placePageBody(
        hasMore: Boolean = false,
        page: Int = 1,
        pageSize: Int = 20
    ) = """{"items":[${placeBody()}],"page":$page,"pageSize":$pageSize,"hasMore":$hasMore}"""

    @Test fun listUsersEncodesFiltersParsesLegacyRolesAndRetriesGetAfter401() = runBlocking {
        val f = Fixture().apply {
            expectedMethod = "GET"
            expectedUrl = "https://api.example.org/api/admin/users?q=Nguy%E1%BB%85n+An&role=admin&status=deleted&page=2&pageSize=15"
            handle = {
                if (sentTokens.last() == "initial") {
                    TravelMateApiClient.ApiResponse(401, "")
                } else {
                    TravelMateApiClient.ApiResponse(200, managedUserPageBody(hasMore = true, page = 2, pageSize = 15))
                }
            }
        }
        val page = f.gateway.listUsers(
            admin = f.identity,
            query = " Nguyễn An ",
            role = AdminUserRoleFilter.ADMIN,
            status = AdminUserStatusFilter.DELETED,
            page = 2,
            pageSize = 15
        )
        assertEquals(2, page.page)
        assertEquals(15, page.pageSize)
        assertTrue(page.hasMore)
        assertEquals(1, page.items.size)
        val user = page.items.single()
        assertEquals("uid-target", user.uid)
        assertEquals("target@example.org", user.email)
        assertEquals("Target User", user.name)
        assertEquals("Đà Nẵng", user.location)
        assertEquals("LEGACY_ROLE", user.role)
        assertEquals(AdminUserStatus.DELETED, user.status)
        assertEquals("2026-12-01T08:00:00.0000000Z", user.version)
        assertEquals(listOf(false, true), f.auth.refreshes)
        assertEquals(listOf("initial", "refreshed"), f.sentTokens)
    }

    @Test fun getUserEncodesSpecialUidRoutesExactQueryFallbackAndMaps404() = runBlocking {
        val specialUid = "uid:alpha+1@test"
        val f = Fixture().apply {
            expectedMethod = "GET"
            expectedUrl = "https://api.example.org/api/admin/users/uid%3Aalpha%2B1%40test"
            response = TravelMateApiClient.ApiResponse(200, managedUserBody(uid = specialUid, location = null))
        }
        val user = f.gateway.getUser(f.identity, specialUid)
        assertEquals(specialUid, user.uid)
        assertNull(user.location)

        f.response = TravelMateApiClient.ApiResponse(404, """{"detail":"secret-uid"}""")
        val notFound = failure<AdminUserApiException> { f.gateway.getUser(f.identity, specialUid) }
        assertEquals(404, notFound.statusCode)
        assertEquals(AdminUserErrorReason.NOT_FOUND, notFound.reason)
        assertFalse(notFound.message.orEmpty().contains("secret-uid"))

        val exactCases = listOf(
            "a/b" to "a%2Fb",
            "a\\b" to "a%5Cb",
            ".." to "..",
            "by-uid" to "by-uid",
            "uid%2F1" to "uid%252F1",
            "uid-space " to "uid-space+"
        )
        for ((uid, encoded) in exactCases) {
            val fGet = Fixture().apply {
                expectedMethod = "GET"
                expectedUrl = "https://api.example.org/api/admin/users/by-uid/exact?uid=$encoded"
                response = TravelMateApiClient.ApiResponse(200, managedUserBody(uid = uid, location = null))
            }
            assertEquals(uid, fGet.gateway.getUser(fGet.identity, uid).uid)

            val fRole = Fixture().apply {
                expectedMethod = "PUT"
                expectedUrl = "https://api.example.org/api/admin/users/by-uid/exact/role?uid=$encoded"
                response = TravelMateApiClient.ApiResponse(200, managedUserBody(uid = uid, role = "admin", version = "v2"))
            }
            assertEquals("admin", fRole.gateway.updateUserRole(fRole.identity, uid, AdminAccountRole.ADMIN, true, "v1").role)

            val fStatus = Fixture().apply {
                expectedMethod = "PUT"
                expectedUrl = "https://api.example.org/api/admin/users/by-uid/exact/status?uid=$encoded"
                response = TravelMateApiClient.ApiResponse(200, managedUserBody(uid = uid, status = "locked", version = "v3"))
            }
            assertEquals(AdminUserStatus.LOCKED, fStatus.gateway.updateUserStatus(fStatus.identity, uid, AdminUserStatus.LOCKED, "v2").status)
        }

        for (badUid in listOf("", "   ", "bad\nuid", "x".repeat(129))) {
            val bad = failure<AdminUserApiException> { f.gateway.getUser(f.identity, badUid) }
            assertEquals(400, bad.statusCode)
            assertEquals(AdminUserErrorReason.VALIDATION, bad.reason)
        }
    }

    @Test fun updateUserProfileRoleAndStatusSendExactPayloads() = runBlocking {
        val fProfile = Fixture().apply {
            expectedMethod = "PUT"
            expectedUrl = "https://api.example.org/api/admin/users/uid-target"
            response = TravelMateApiClient.ApiResponse(200, managedUserBody(name = "Renamed", location = null, version = "v2"))
        }
        val updatedProfile = fProfile.gateway.updateUserProfile(
            admin = fProfile.identity,
            uid = "uid-target",
            version = "v1",
            draft = AdminUserProfileDraft(" Renamed ", "  ")
        )
        assertEquals("Renamed", updatedProfile.name)
        assertNull(updatedProfile.location)
        val profileBody = JSONObject(fProfile.capturedBody!!)
        assertEquals(setOf("name", "location", "version"), profileBody.keys().asSequence().toSet())
        assertEquals("Renamed", profileBody.getString("name"))
        assertTrue(profileBody.isNull("location"))
        assertEquals("v1", profileBody.getString("version"))

        val fRole = Fixture().apply {
            expectedMethod = "PUT"
            expectedUrl = "https://api.example.org/api/admin/users/uid-target/role"
            response = TravelMateApiClient.ApiResponse(200, managedUserBody(role = "admin", version = "v3"))
        }
        val promoted = fRole.gateway.updateUserRole(
            admin = fRole.identity,
            uid = "uid-target",
            role = AdminAccountRole.ADMIN,
            confirmAdmin = true,
            version = "v2"
        )
        assertEquals("admin", promoted.role)
        val roleBody = JSONObject(fRole.capturedBody!!)
        assertEquals(setOf("role", "confirmAdmin", "version"), roleBody.keys().asSequence().toSet())
        assertEquals("admin", roleBody.getString("role"))
        assertTrue(roleBody.getBoolean("confirmAdmin"))
        assertEquals("v2", roleBody.getString("version"))

        val fStatus = Fixture().apply {
            expectedMethod = "PUT"
            expectedUrl = "https://api.example.org/api/admin/users/uid-target/status"
            response = TravelMateApiClient.ApiResponse(200, managedUserBody(status = "locked", version = "v4"))
        }
        val locked = fStatus.gateway.updateUserStatus(
            admin = fStatus.identity,
            uid = "uid-target",
            status = AdminUserStatus.LOCKED,
            version = "v3"
        )
        assertEquals(AdminUserStatus.LOCKED, locked.status)
        val statusBody = JSONObject(fStatus.capturedBody!!)
        assertEquals(setOf("status", "version"), statusBody.keys().asSequence().toSet())
        assertEquals("locked", statusBody.getString("status"))
        assertEquals("v3", statusBody.getString("version"))
    }

    @Test fun managedUserEndpointsRejectMalformedOversizedAndMismatchedPayloads(): Unit = runBlocking {
        val valid = managedUserBody()
        val invalidUsers = listOf(
            "",
            "[]",
            "{}",
            "$valid trailing",
            valid.replace("\"uid\"", "uid"),
            JSONObject(valid).put("uid", "different-uid").toString(),
            JSONObject(valid).put("uid", "").toString(),
            JSONObject(valid).put("email", "   ").toString(),
            JSONObject(valid).put("name", "").toString(),
            JSONObject(valid).put("status", "archived").toString(),
            JSONObject(valid).put("version", "").toString(),
            JSONObject(valid).put("location", "x".repeat(201)).toString(),
            valid + " ".repeat(AdminGateway.MAX_USER_RESPONSE_CHARS)
        )
        for (body in invalidUsers) {
            val f = Fixture().apply {
                expectedMethod = "GET"
                expectedUrl = "https://api.example.org/api/admin/users/uid-target"
                response = TravelMateApiClient.ApiResponse(200, body)
            }
            failure<IOException> { f.gateway.getUser(f.identity, "uid-target") }
        }

        val validPage = managedUserPageBody()
        val invalidPages = listOf(
            "",
            "[]",
            "$validPage trailing",
            JSONObject(validPage).put("page", 2).toString(),
            JSONObject(validPage).put("pageSize", 10).toString(),
            """{"items":[$valid,$valid],"page":1,"pageSize":20,"hasMore":false}""",
            """{"items":[$valid],"page":1,"pageSize":101,"hasMore":false}""",
            validPage.replace(""""hasMore":false""", """"hasMore":"false""""),
            validPage + " ".repeat(AdminGateway.MAX_USERS_PAGE_RESPONSE_CHARS)
        )
        for (body in invalidPages) {
            val f = Fixture().apply {
                expectedMethod = "GET"
                expectedUrl = "https://api.example.org/api/admin/users?role=all&status=all&page=1&pageSize=20"
                response = TravelMateApiClient.ApiResponse(200, body)
            }
            failure<IOException> { f.gateway.listUsers(f.identity) }
        }

        val wrongStatus = Fixture().apply {
            expectedMethod = "PUT"
            expectedUrl = "https://api.example.org/api/admin/users/uid-target/status"
            response = TravelMateApiClient.ApiResponse(201, managedUserBody(status = "locked"))
        }
        failure<IOException> { wrongStatus.gateway.updateUserStatus(wrongStatus.identity, "uid-target", AdminUserStatus.LOCKED, "v1") }
    }

    @Test fun managedUserMutationsMapConflictCodesSanitizeDetailsAndNeverReplayAfter401() = runBlocking {
        val cases = listOf(
            Triple(400, """{"detail":"secret-400"}""", AdminUserErrorReason.VALIDATION),
            Triple(422, """{"detail":"secret-422"}""", AdminUserErrorReason.VALIDATION),
            Triple(404, """{"detail":"secret-404"}""", AdminUserErrorReason.NOT_FOUND),
            Triple(409, """{"code":"admin_user_version_conflict","detail":"secret-ver"}""", AdminUserErrorReason.VERSION_CONFLICT),
            Triple(409, """{"code":"admin_user_self_protected","detail":"secret-self"}""", AdminUserErrorReason.SELF_PROTECTED),
            Triple(409, """{"code":"admin_user_last_admin","detail":"secret-last"}""", AdminUserErrorReason.LAST_ADMIN),
            Triple(409, """{"code":"admin_user_state_conflict","detail":"secret-state"}""", AdminUserErrorReason.STATE_CONFLICT),
            Triple(409, """{"code":"unknown_code","detail":"secret-unk"}""", AdminUserErrorReason.UNAVAILABLE),
            Triple(409, "raw-secret", AdminUserErrorReason.UNAVAILABLE),
            Triple(503, "secret-503".repeat(4000), AdminUserErrorReason.UNAVAILABLE)
        )
        for ((status, body, expectedReason) in cases) {
            val f = Fixture().apply {
                expectedMethod = "PUT"
                expectedUrl = "https://api.example.org/api/admin/users/uid-target/status"
                response = TravelMateApiClient.ApiResponse(status, body)
            }
            val error = failure<AdminUserApiException> {
                f.gateway.updateUserStatus(f.identity, "uid-target", AdminUserStatus.LOCKED, "v1")
            }
            assertEquals(status, error.statusCode)
            assertEquals(expectedReason, error.reason)
            assertFalse(error.message.orEmpty().contains("secret"))
            assertEquals(listOf(false), f.auth.refreshes)
            assertEquals(listOf("initial"), f.sentTokens)
        }

        for (status in listOf(401, 403)) {
            val f = Fixture().apply {
                expectedMethod = "PUT"
                expectedUrl = "https://api.example.org/api/admin/users/uid-target/role"
                response = TravelMateApiClient.ApiResponse(status, "secret-auth".repeat(4000))
            }
            val error = failure<AdminRejectedException> {
                f.gateway.updateUserRole(f.identity, "uid-target", AdminAccountRole.USER, false, "v1")
            }
            assertEquals(status, error.statusCode)
            assertFalse(error.message.orEmpty().contains("secret-auth"))
            assertEquals(listOf(false), f.auth.refreshes)
            assertEquals(listOf("initial"), f.sentTokens)
        }
    }

    @Test fun managedUserEndpointsRequireExactAdminSessionBeforeAndAfterTransport() = runBlocking {
        val f = Fixture().apply {
            expectedMethod = "PUT"
            expectedUrl = "https://api.example.org/api/admin/users/uid-target"
            response = TravelMateApiClient.ApiResponse(200, managedUserBody())
        }
        f.session.switchTo(f.identity.copy())
        failure<AdminSessionException> { f.gateway.listUsers(f.identity) }
        failure<AdminSessionException> { f.gateway.getUser(f.identity, "uid-target") }
        failure<AdminSessionException> { f.gateway.updateUserProfile(f.identity, "uid-target", "v1", AdminUserProfileDraft("Name", null)) }
        failure<AdminSessionException> { f.gateway.updateUserRole(f.identity, "uid-target", AdminAccountRole.USER, false, "v1") }
        failure<AdminSessionException> { f.gateway.updateUserStatus(f.identity, "uid-target", AdminUserStatus.LOCKED, "v1") }

        val regular = f.identity.copy(role = "user")
        f.session.switchTo(regular)
        failure<AdminSessionException> { f.gateway.listUsers(regular) }
        assertTrue(f.auth.refreshes.isEmpty())
        assertTrue(f.sentTokens.isEmpty())

        f.session.switchTo(f.identity)
        f.handle = {
            f.session.switchTo(f.identity.copy())
            TravelMateApiClient.ApiResponse(200, managedUserBody())
        }
        failure<AdminSessionException> {
            f.gateway.updateUserProfile(f.identity, "uid-target", "v1", AdminUserProfileDraft("Name", null))
        }
        assertEquals(listOf("initial"), f.sentTokens)
    }

    @Test fun loopbackManagedUserMutationsDoNotReplayAfter401OrFollowRedirect() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val profileCalls = AtomicInteger()
        val roleCalls = AtomicInteger()
        val statusCalls = AtomicInteger()
        val redirects = AtomicInteger()

        server.createContext("/api/admin/users") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            val path = exchange.requestURI.path
            val status = when {
                exchange.requestMethod == "PUT" && path == "/api/admin/users/uid-target" ->
                    if (profileCalls.incrementAndGet() == 1) 401 else 307
                exchange.requestMethod == "PUT" && path == "/api/admin/users/uid-target/role" ->
                    if (roleCalls.incrementAndGet() == 1) 401 else 307
                exchange.requestMethod == "PUT" && path == "/api/admin/users/uid-target/status" ->
                    if (statusCalls.incrementAndGet() == 1) 401 else 307
                else -> 500
            }
            exchange.responseHeaders.set("Location", "/redirected")
            exchange.sendResponseHeaders(status, -1)
            exchange.close()
        }
        server.createContext("/redirected") { exchange ->
            redirects.incrementAndGet()
            exchange.sendResponseHeaders(500, -1)
            exchange.close()
        }
        server.start()
        try {
            val fixture = Fixture()
            val gateway = AdminGateway(TravelMateApiClient("http://127.0.0.1:${server.address.port}"), fixture.session)

            assertEquals(401, failure<AdminRejectedException> {
                gateway.updateUserProfile(fixture.identity, "uid-target", "v1", AdminUserProfileDraft("Name", "Da Nang"))
            }.statusCode)
            assertEquals(1, profileCalls.get())
            failure<AdminUserApiException> {
                gateway.updateUserProfile(fixture.identity, "uid-target", "v1", AdminUserProfileDraft("Name", "Da Nang"))
            }
            assertEquals(2, profileCalls.get())

            assertEquals(401, failure<AdminRejectedException> {
                gateway.updateUserRole(fixture.identity, "uid-target", AdminAccountRole.ADMIN, true, "v1")
            }.statusCode)
            assertEquals(1, roleCalls.get())
            failure<AdminUserApiException> {
                gateway.updateUserRole(fixture.identity, "uid-target", AdminAccountRole.ADMIN, true, "v1")
            }
            assertEquals(2, roleCalls.get())

            assertEquals(401, failure<AdminRejectedException> {
                gateway.updateUserStatus(fixture.identity, "uid-target", AdminUserStatus.DELETED, "v1")
            }.statusCode)
            assertEquals(1, statusCalls.get())
            failure<AdminUserApiException> {
                gateway.updateUserStatus(fixture.identity, "uid-target", AdminUserStatus.DELETED, "v1")
            }
            assertEquals(2, statusCalls.get())

            assertEquals(0, redirects.get())
            assertTrue(fixture.auth.refreshes.all { !it })
        } finally {
            server.stop(0)
        }
    }

    @Test fun userProfileDraftValidationEnforcesNameAndLocationBounds() {
        val valid = AdminUserProfileDraft.validate("  Nguyễn Văn A  ", "  Đà Nẵng  ")
        assertEquals(AdminUserProfileValidationResult.Valid(AdminUserProfileDraft("Nguyễn Văn A", "Đà Nẵng")), valid)

        val validNullLocation = AdminUserProfileDraft.validate("A".repeat(150), "   ")
        assertEquals(AdminUserProfileValidationResult.Valid(AdminUserProfileDraft("A".repeat(150), null)), validNullLocation)

        val validMaxLocation = AdminUserProfileDraft.validate("User", "B".repeat(200))
        assertEquals(AdminUserProfileValidationResult.Valid(AdminUserProfileDraft("User", "B".repeat(200))), validMaxLocation)

        assertEquals(
            AdminUserProfileValidationResult.Invalid(AdminUserProfileValidationError.INVALID_NAME),
            AdminUserProfileDraft.validate("   ", null)
        )
        assertEquals(
            AdminUserProfileValidationResult.Invalid(AdminUserProfileValidationError.INVALID_NAME),
            AdminUserProfileDraft.validate("A".repeat(151), null)
        )
        assertEquals(
            AdminUserProfileValidationResult.Invalid(AdminUserProfileValidationError.INVALID_NAME),
            AdminUserProfileDraft.validate("Bad\nName", null)
        )
        assertEquals(
            AdminUserProfileValidationResult.Invalid(AdminUserProfileValidationError.INVALID_LOCATION),
            AdminUserProfileDraft.validate("Valid", "B".repeat(201))
        )
        assertEquals(
            AdminUserProfileValidationResult.Invalid(AdminUserProfileValidationError.INVALID_LOCATION),
            AdminUserProfileDraft.validate("Valid", "Bad\u0000Loc")
        )
    }

    private fun managedUserBody(
        uid: String = "uid-target",
        email: String = "target@example.org",
        name: String = "Target User",
        location: String? = "Đà Nẵng",
        role: String = "LEGACY_ROLE",
        status: String = "deleted",
        version: String = "2026-12-01T08:00:00.0000000Z"
    ): String = JSONObject().apply {
        put("uid", uid)
        put("email", email)
        put("name", name)
        put("location", location ?: JSONObject.NULL)
        put("role", role)
        put("status", status)
        put("version", version)
    }.toString()

    private fun managedUserPageBody(
        hasMore: Boolean = false,
        page: Int = 1,
        pageSize: Int = 20
    ) = """{"items":[${managedUserBody()}],"page":$page,"pageSize":$pageSize,"hasMore":$hasMore}"""
}
