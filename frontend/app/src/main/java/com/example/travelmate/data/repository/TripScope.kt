package com.example.travelmate.data.repository

import com.example.travelmate.data.remote.FirebaseSession
import java.security.MessageDigest

/** Khớp khóa lưu trữ do AuthRepository chọn mà không cần chờ executor của nó. */
internal object TripScope {
    fun key(identity: FirebaseSession.Identity): String = when (identity) {
        is FirebaseSession.Identity.Online -> {
            val hash = MessageDigest.getInstance("SHA-256").digest(identity.uid.toByteArray(Charsets.UTF_8))
            "uid_${hash.take(16).joinToString("") { "%02x".format(it) }}"
        }
        is FirebaseSession.Identity.Demo -> "demo"
        FirebaseSession.Identity.SignedOut -> "signed_out"
    }

    fun matches(scope: String?, identity: FirebaseSession.Identity): Boolean = when (identity) {
        is FirebaseSession.Identity.SignedOut -> false
        is FirebaseSession.Identity.Demo -> scope == "demo" || scope == null
        is FirebaseSession.Identity.Online -> scope == key(identity)
    }
}
