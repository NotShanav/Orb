package com.example.remote

import java.net.Inet4Address
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.LinkedHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * Cryptographic request authentication and LAN-boundary validation for the
 * Offline Orb desktop companion protocol.
 *
 * Signature input:
 *   "$method\n$path\n$timestampSec\n$nonce\n$body"
 * Signed with HMAC-SHA256 using the user's device-generated pairing secret.
 */
class RemoteControlAuth(
    private val maxSkewSeconds: Long = 60L,
    private val maxCachedNonces: Int = 512
) {
    private val seenNonces = object : LinkedHashMap<String, Long>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
            return size > maxCachedNonces
        }
    }

    sealed class AuthResult {
        data object Authorized : AuthResult()
        data class Rejected(val reason: String) : AuthResult()
    }

    fun verifyRequest(
        secretHex: String,
        method: String,
        path: String,
        timestampHeader: String?,
        nonceHeader: String?,
        signatureHeader: String?,
        body: String,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): AuthResult {
        if (secretHex.isBlank()) {
            return AuthResult.Rejected("Pairing secret is not configured.")
        }
        val ts = timestampHeader?.trim()?.toLongOrNull()
            ?: return AuthResult.Rejected("Missing or invalid timestamp.")
        if (abs(nowEpochSec - ts) > maxSkewSeconds) {
            return AuthResult.Rejected("Request timestamp expired.")
        }
        val nonce = nonceHeader?.trim().orEmpty()
        if (nonce.length < 8 || nonce.length > 64 || !nonce.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            return AuthResult.Rejected("Invalid nonce format.")
        }
        val sig = signatureHeader?.trim()?.lowercase().orEmpty()
        if (sig.length != 64 || !sig.all { it in '0'..'9' || it in 'a'..'f' }) {
            return AuthResult.Rejected("Invalid signature format.")
        }

        val canonical = "$method\n$path\n$ts\n$nonce\n$body"
        val expected = computeHmacSha256Hex(secretHex, canonical)
        val expectedBytes = expected.toByteArray(StandardCharsets.UTF_8)
        val actualBytes = sig.toByteArray(StandardCharsets.UTF_8)

        if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
            return AuthResult.Rejected("Signature mismatch.")
        }

        synchronized(seenNonces) {
            // Purge stale entries beyond window
            val cutoff = nowEpochSec - maxSkewSeconds * 2
            val iter = seenNonces.entries.iterator()
            while (iter.hasNext()) {
                if (iter.next().value < cutoff) iter.remove()
            }
            if (seenNonces.containsKey(nonce)) {
                return AuthResult.Rejected("Replay detected.")
            }
            seenNonces[nonce] = ts
        }

        return AuthResult.Authorized
    }

    companion object {
        fun computeHmacSha256Hex(secret: String, payload: String): String {
            val mac = Mac.getInstance("HmacSHA256")
            val keySpec = SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256")
            mac.init(keySpec)
            val digest = mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun isPrivateOrLoopbackLanAddress(address: InetAddress?): Boolean {
            if (address == null) return false
            if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress) {
                return true
            }
            if (address is Inet4Address) {
                val b = address.address
                val b0 = b[0].toInt() and 0xFF
                val b1 = b[1].toInt() and 0xFF
                // 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 127.0.0.0/8
                if (b0 == 10 || b0 == 127) return true
                if (b0 == 172 && b1 in 16..31) return true
                if (b0 == 192 && b1 == 168) return true
            }
            return false
        }
    }
}
