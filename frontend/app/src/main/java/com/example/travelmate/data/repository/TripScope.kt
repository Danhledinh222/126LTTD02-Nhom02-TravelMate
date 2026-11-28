package com.example.travelmate.data.repository

import com.example.travelmate.data.remote.FirebaseSession
import java.security.MessageDigest

/** Matches the storage keys selected by AuthRepository without waiting for its executor. */
internal object TripScope {
    fun key(identity: FirebaseSession.Identity): String = when (identity) {
        is FirebaseSession.Identity.Online -> {
            val hash = MessageDigest.getInstance("SHA-256").digest(identity.uid.toByteArray(Charsets.UTF_8))
            "uid_${hash.take(16).joinToString("") { "%02x".format(it) }}"
        }
        is FirebaseSession.Identity.Demo -> "demo"
        else -> "guest"
    }

    fun matches(scope: String?, identity: FirebaseSession.Identity): Boolean =
        scope == key(identity) || (scope == null && identity !is FirebaseSession.Identity.Online)
}
