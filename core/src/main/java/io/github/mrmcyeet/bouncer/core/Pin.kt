package io.github.mrmcyeet.bouncer.core

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object Pin {
    private const val ITERATIONS = 120_000

    /** Returns (hash, salt), both Base64. */
    fun hash(pin: String, saltB64: String? = null): Pair<String, String> {
        val salt = saltB64?.let { Base64.decode(it, Base64.NO_WRAP) } ?: ByteArray(16).also { SecureRandom().nextBytes(it) }
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(bytes, Base64.NO_WRAP) to Base64.encodeToString(salt, Base64.NO_WRAP)
    }

    fun verify(pin: String, policy: Policy): Boolean {
        if (policy.pinHash.isEmpty() || policy.pinSalt.isEmpty()) return false
        val (h, _) = hash(pin, policy.pinSalt)
        return MessageDigest.isEqual(h.toByteArray(), policy.pinHash.toByteArray())
    }
}
