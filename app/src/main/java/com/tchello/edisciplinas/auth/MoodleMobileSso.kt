package com.tchello.edisciplinas.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

/**
 * Moodle protocol inside the app-owned login view. Never accept external intents.
 * Keep one instance in memory. On Android supply SystemClock::elapsedRealtime (includes sleep).
 */
internal class MoodleMobileSso(
    private val elapsedMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val random = SecureRandom()
    private var pending: Pending? = null

    class Launch internal constructor(val url: String) {
        override fun toString() = "Launch([redacted])"
    }

    /** Correlated, not authenticated. Deliberately does not expose Moodle's private token. */
    class Candidate internal constructor(val token: String) {
        override fun toString() = "Candidate([redacted])"
    }

    private class Pending(val siteId: ByteArray, val startedAt: Long)

    /** Replaces any previous attempt. Constructs the URL without opening it. */
    @Synchronized
    fun begin(): Launch {
        pending = null
        val passport = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32).also(random::nextBytes))
        // Required by launch.php; this is a correlation value, not a MAC or a signature.
        val siteId = MessageDigest.getInstance("MD5").digest((SITE + passport).toByteArray(Charsets.US_ASCII))
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
        pending = Pending(siteId.toByteArray(Charsets.US_ASCII), elapsedMillis())
        return Launch(
            "$SITE/admin/tool/mobile/launch.php?service=moodle_mobile_app" +
                "&passport=$passport&urlscheme=$SCHEME",
        )
    }

    @Synchronized
    fun cancel() {
        pending = null
    }

    /** Embedded flow only: Moodle can force its standard response label. Never register it with Android. */
    @Synchronized
    fun fromEmbeddedRedirect(raw: String, topLevel: Boolean, redirect: Boolean): Candidate? {
        if (!topLevel || !redirect) return null
        val scheme = raw.substringBefore(':')
        if (scheme != SCHEME && scheme != "moodlemobile") return null
        return consumeCallback(SCHEME + raw.removePrefix(scheme))
    }

    /** Pass the unmodified URI string. The first result, even if invalid, ends this attempt. */
    @Synchronized
    fun consumeCallback(raw: String): Candidate? {
        val attempt = pending ?: return null
        pending = null
        if (elapsedMillis() - attempt.startedAt !in 0L until TTL_MILLIS) return null
        if (raw.length > PREFIX.length + MAX_BASE64 || !raw.startsWith(PREFIX)) return null
        val encoded = raw.substring(PREFIX.length)
        val bytes = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            return null
        }
        // The JDK also accepts missing padding and nonzero padding bits; PHP emits neither.
        if (Base64.getEncoder().encodeToString(bytes) != encoded) return null
        val match = PAYLOAD.matchEntire(bytes.toString(Charsets.US_ASCII)) ?: return null
        val siteId = match.groupValues[1].toByteArray(Charsets.US_ASCII)
        if (!MessageDigest.isEqual(attempt.siteId, siteId)) return null
        return Candidate(match.groupValues[2])
    }

    companion object {
        const val SCHEME = "com.tchello.edisciplinas"
        private const val SITE = "https://edisciplinas.usp.br"
        private const val PREFIX = "$SCHEME://token="
        private const val TTL_MILLIS = 300_000L
        private const val MAX_BASE64 = 180 // 32 + 3 + 32 + optional (3 + 64) ASCII bytes.
        private val PAYLOAD = Regex("([0-9a-f]{32}):::([0-9a-f]{32})(?::::[A-Za-z0-9]{64})?")
    }
}
