package com.example.travelmate

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import java.util.concurrent.ExecutionException
import org.json.JSONObject
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

private const val PINNED_LIVE_FIREBASE_PROJECT_ID = "travelmate-5e48c"
private const val PINNED_LIVE_FIREBASE_PROJECT_NUMBER = "28746710856"

/** Per-test credentials only. No caller-supplied email, password, UID or Firebase project. */
internal class LiveFirebaseAccount private constructor(val slot: Slot, val tag: String) {
    enum class Slot { A, B, PROFILE, AVATAR }

    constructor(slot: Slot) : this(slot, UUID.randomUUID().toString().replace("-", ""))

    companion object {
        /** A runner-generated nonce also binds the SQL identity to the isolated upload namespace. */
        fun forAvatarRun(run: String): LiveFirebaseAccount {
            require(run.matches(Regex("[0-9a-f]{32}")))
            return LiveFirebaseAccount(Slot.AVATAR, run)
        }
    }
    val email = "tm.live.${slot.name.lowercase(Locale.ROOT)}.$tag@example.com"
    val password = "Tm9!${UUID.randomUUID()}"
    private val registrationUid = AtomicReference<String?>(null)
    private val observed = CountDownLatch(1)

    // createUserWithEmailAndPassword signs in, but AuthRepository signs out before returning
    // the UI result. Observe ONLY the signed-out -> created-user window, never a later login.
    fun observeRegistration(auth: FirebaseAuth, submitAndCheckUi: () -> Unit) {
        check(auth.currentUser == null) { "Refusing registration with an existing Firebase session." }
        val listener = FirebaseAuth.AuthStateListener { source ->
            val user = source.currentUser
            if (user != null && !user.isAnonymous && user.email == email && user.uid.isNotBlank()) {
                registrationUid.compareAndSet(null, user.uid)
                observed.countDown()
            }
        }
        auth.addAuthStateListener(listener)
        var uiFailure: Throwable? = null
        try {
            submitAndCheckUi()
        } catch (failure: Throwable) {
            uiFailure = failure
            throw failure
        } finally {
            try {
                // A failed UI assertion does not cancel a Firebase create already in flight.
                observed.await(20, TimeUnit.SECONDS)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                if (uiFailure == null) throw interrupted
                uiFailure.addSuppressed(interrupted)
            } finally {
                auth.removeAuthStateListener(listener)
            }
        }
        check(registrationUid.get() != null) { "No confirmed Firebase registration UID for $slot." }
    }

    fun matchesRegisteredIdentity(uid: String?, email: String?): Boolean =
        uid != null && uid == registrationUid.get() && email == this.email

    /** Returns a credential-free diagnostic; never fall back to deleting by email or current session. */
    fun cleanup(context: Context, registeredApp: FirebaseApp): String? {
        val uid = registrationUid.get() ?: return "$slot: registration UID unconfirmed; no deletion attempted"
        if (registeredApp.options.projectId != PINNED_LIVE_FIREBASE_PROJECT_ID) {
            return "$slot: Firebase project mismatch; no deletion attempted"
        }
        // Keep cleanup independent of the app session and other accounts, even on a task timeout.
        val isolated = FirebaseApp.initializeApp(context, registeredApp.options, "tm-cleanup-${UUID.randomUUID()}")
        try {
            val auth = FirebaseAuth.getInstance(isolated)
            if (auth.currentUser != null) {
                return "$slot: isolated auth session already occupied; no deletion attempted"
            }
            try {
                val user = try {
                    Tasks.await(auth.signInWithEmailAndPassword(email, password), 20, TimeUnit.SECONDS).user
                } catch (e: Exception) {
                    if (e is InterruptedException) Thread.currentThread().interrupt()
                    return "$slot: fresh email/password sign-in failed; no deletion attempted"
                }
                val current = auth.currentUser
                if (user == null || user.isAnonymous || user.uid != uid || user.email != email ||
                    current == null || current.isAnonymous || current.uid != uid || current.email != email
                ) {
                    return "$slot: fresh identity did not match registration; no deletion attempted"
                }
                return try {
                    Tasks.await(user.delete(), 20, TimeUnit.SECONDS)
                    auth.signOut()
                    // The credentials just worked for the exact registration UID. Now require an
                    // authoritative rejection, not merely a cleared local SDK session or a timeout.
                    try {
                        Tasks.await(auth.signInWithEmailAndPassword(email, password), 20, TimeUnit.SECONDS)
                        "$slot: deleted credentials still accepted"
                    } catch (e: ExecutionException) {
                        val code = (e.cause as? FirebaseAuthException)?.errorCode
                        if (code in setOf("ERROR_USER_NOT_FOUND", "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS")) null
                        else "$slot: could not verify post-delete rejection"
                    }
                } catch (e: Exception) {
                    if (e is InterruptedException) Thread.currentThread().interrupt()
                    "$slot: Firebase did not confirm deletion"
                }
            } finally {
                runCatching { auth.signOut() }
            }
        } finally {
            runCatching { isolated.delete() } // Disposes the named SDK instance, not a Firebase account.
        }
    }
}

/** Verify the effective SDK options AND the project addressed by the API key before allowing sign-up. */
internal fun isPinnedLiveFirebaseProject(context: Context, app: FirebaseApp): Boolean {
    if (app.options.projectId != PINNED_LIVE_FIREBASE_PROJECT_ID || app.options.apiKey.isBlank()) return false
    return try {
        val conn = URL("https://identitytoolkit.googleapis.com/v1/projects").openConnection() as HttpsURLConnection
        try {
            conn.requestMethod = "GET"
            conn.useCaches = false
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("X-Goog-Api-Key", app.options.apiKey)
            // Supply the same Android app identity as the SDK for Android-restricted API keys.
            conn.setRequestProperty("X-Android-Package", context.packageName)
            val signature = signingCertificateBytes(context) ?: return false
            val digest = MessageDigest.getInstance("SHA-1").digest(signature)
            conn.setRequestProperty("X-Android-Cert", digest.joinToString("") { "%02X".format(Locale.ROOT, it) })
            if (conn.responseCode != 200) return false
            val actual = conn.inputStream.bufferedReader().use { JSONObject(it.readText()).getString("projectId") }
            actual == PINNED_LIVE_FIREBASE_PROJECT_ID || actual == PINNED_LIVE_FIREBASE_PROJECT_NUMBER
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        false // Never print request headers, raw error bodies or SDK exceptions.
    }
}

private fun signingCertificateBytes(context: Context): ByteArray? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES
        )
        info.signingInfo?.apkContentsSigners?.singleOrNull()?.toByteArray()
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SIGNATURES
        ).signatures?.singleOrNull()?.toByteArray()
    }
