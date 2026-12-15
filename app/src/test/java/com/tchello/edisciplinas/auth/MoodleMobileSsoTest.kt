package com.tchello.edisciplinas.auth

import java.math.BigInteger
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodleMobileSsoTest {
    private var now = 100L
    private val flow = MoodleMobileSso { now }
    // Vetor sintético com todos os dígitos hexadecimais, sem credenciais reais.
    private val token = (0..15).joinToString("") { it.toString(16) }.repeat(2)
    private val privateToken = "Aa42".repeat(16)
    private val prefix = "com.tchello.edisciplinas://token="

    @Test fun launchPinsSiteServiceAndSchemeAndRotatesPassport() {
        val first = flow.begin()
        val uri = URI(first.url)
        assertEquals("https", uri.scheme)
        assertEquals("edisciplinas.usp.br", uri.rawAuthority)
        assertEquals("/admin/tool/mobile/launch.php", uri.rawPath)
        assertNull(uri.rawFragment)
        assertTrue(Regex("service=moodle_mobile_app&passport=[A-Za-z0-9_-]{43}&urlscheme=com[.]tchello[.]edisciplinas")
            .matches(uri.rawQuery))
        assertNotEquals(passport(first.url), passport(flow.begin().url))
        assertFalse(first.toString().contains(passport(first.url)))
    }

    @Test fun acceptsBothMoodleShapesOnceAndDoesNotPrintCredentials() {
        for (suffix in listOf("", ":::$privateToken")) {
            val raw = encode("${siteId(flow.begin().url)}:::$token$suffix")
            val candidate = requireNotNull(flow.consumeCallback(raw))
            assertEquals(token, candidate.token)
            assertFalse(candidate.toString().contains(token))
            assertFalse(candidate.toString().contains(privateToken))
            assertNull(flow.consumeCallback(raw))
        }
    }

    @Test fun rejectsUnsolicitedCancelledSupersededAndPostRestartResults() {
        val old = validCallback()
        assertNull(MoodleMobileSso().consumeCallback(old))
        flow.begin()
        assertNull(flow.consumeCallback(old))
        val cancelled = validCallback()
        flow.cancel()
        assertNull(flow.consumeCallback(cancelled))
    }

    @Test fun rejectsWrongSiteProtocolPathAndPassportAndConsumesTheAttempt() {
        for (site in listOf("http://edisciplinas.usp.br", "https://edisciplinas.usp.br/", "https://example.org")) {
            val url = flow.begin().url
            assertNull(flow.consumeCallback(encode("${siteId(url, site)}:::$token")))
            assertNull(flow.consumeCallback(encode("${siteId(url)}:::$token")))
        }
    }

    @Test fun rejectsForeignSchemesAndNonCanonicalEnvelopes() {
        val changes: List<(String) -> String> = listOf(
            { it.replaceBefore(":", "moodlemobile") }, { it.replaceBefore(":", "other") },
            { it.replaceBefore(":", "com.tchello.edisciplinas.evil") },
            { it.replace(prefix, "com.tchello.edisciplinas://x?token=") },
            { it.replace(prefix, "com.tchello.edisciplinas://user@token=") },
            { "$it/" }, { "$it#" }, { "$it?x=1" }, { "$it&token=x" }, { "$it\n" },
            { it.replace("=", "%3D") }, { it.trimEnd('=') }, { it.dropLast(3) + "h==" },
            { prefix + "!".repeat(92) }, { prefix + "A".repeat(10_000) }, { "" },
        )
        for ((index, change) in changes.withIndex()) {
            assertNull("case $index", flow.consumeCallback(change(validCallback())))
        }
    }

    @Test fun rejectsMalformedFieldsIncludingEmptyAndExtraFields() {
        for (value in listOf("", "x", "g".repeat(32), token.uppercase(), "0".repeat(31),
            token + "\u0000", "$token:::", "$token:::short", "$token:::${"!".repeat(64)}",
            "$token:::$privateToken:::extra", "$token:::${"a".repeat(60)}:::b")) {
            assertNull(flow.consumeCallback(encode("${siteId(flow.begin().url)}:::$value")))
        }
    }

    @Test fun enforcesExclusiveDeadlineAndRejectsClockRollback() {
        val before = validCallback()
        now += 299_999
        assertNotNull(flow.consumeCallback(before))
        val expired = validCallback()
        now += 300_000
        assertNull(flow.consumeCallback(expired))
        val rollback = validCallback()
        now--
        assertNull(flow.consumeCallback(rollback))
    }

    @Test fun standardSchemeIsOnlyAnInternalTopLevelRedirect() {
        val reply = validCallback().replaceBefore(":","moodlemobile")
        assertNull(flow.fromEmbeddedRedirect(reply,false,true))
        assertNull(flow.fromEmbeddedRedirect(reply,true,false))
        assertNull(flow.fromEmbeddedRedirect(reply.replaceBefore(":","unsupported"),true,true))
        assertEquals(token,flow.fromEmbeddedRedirect(reply,true,true)?.token)
        assertNull(flow.fromEmbeddedRedirect(reply,true,true))
    }
    @Test fun originsRejectUserInfoAndLookalikes() {
        for (bad in listOf("http://edisciplinas.usp.br/","https://edisciplinas.usp.br@other.example/", "https://edisciplinas.usp.br.evil.test", "https://idpcafe.usp.br:2222", "javascript:x", "file:///tmp/", "https://www.usp.br")) assertNull(officialHost(bad))
        assertEquals(MOODLE_HOST,officialHost("$SITE/auth/shibboleth"))
        assertEquals(LOGIN_HOST,officialHost("https://idpcafe.usp.br/idp/profile/SAML2/Redirect/SSO?execution=e1s1"))
    }
    @Test fun concurrentDeliveryHasOnlyOneWinner() {
        val raw = validCallback()
        val gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val futures = List(2) {
                pool.submit<Boolean> {
                    gate.await()
                    flow.consumeCallback(raw) != null
                }
            }
            gate.countDown()
            assertEquals(1, futures.count { it.get(5, TimeUnit.SECONDS) })
        } finally {
            pool.shutdownNow()
        }
    }

    private fun validCallback() = encode("${siteId(flow.begin().url)}:::$token")

    private fun passport(url: String) = URI(url).rawQuery.substringAfter("passport=").substringBefore('&')

    // Reproduce the upstream PHP wire format from the public URL, not from internal state.
    private fun siteId(url: String, root: String = "https://edisciplinas.usp.br"): String {
        val bytes = MessageDigest.getInstance("MD5").digest((root + passport(url)).toByteArray())
        return BigInteger(1, bytes).toString(16).padStart(32, '0')
    }

    private fun encode(text: String) = prefix + Base64.getEncoder().encodeToString(text.toByteArray())
}
