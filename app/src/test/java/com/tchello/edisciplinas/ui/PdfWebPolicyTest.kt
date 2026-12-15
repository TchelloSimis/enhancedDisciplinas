package com.tchello.edisciplinas.ui

import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class PdfWebPolicyTest {
    @Test fun preservesPathQueryAndFragment() {
        val path = "/A%2Fb?x=a+b&y=%23#p2"
        assertEquals("https://docs.usp.br:443$path", safePdfLink("HTTPS://Docs.USP.br:443$path"))
        assertEquals("https://example.org", safePdfLink("https://example.org"))
    }

    @Test fun rejectsAmbiguousAuthoritiesAndNonWebTargets() {
        listOf("", "//example.org", "https:example.org", "http://example.org", "javascript:alert(1)",
            "file:///etc/hosts", "content://example.org", "intent://example.org", "data:text/plain,abc",
            "https://@example.org", "https://x:y@example.org", "https://example.org\\@other.org",
            "https://example.org:", "https://example.org:0443", "https://example.org:8443",
            "https://exa%6dple.org", "https://example.org/%zz", "https://example.org/\n",
            "https://example.org/\u202eabc", "https://example.org/" + "x".repeat(8192))
            .forEach { assertNull(it, safePdfLink(it)) }
    }

    @Test fun rejectsLocalNamesAndNumericSpellings() {
        listOf("localhost", "foo.LOCALHOST", "router", "a.local", "a.lan", "a.internal", "a.home.arpa",
            "a.local.", "abc..org", "127.1", "127.0.0.1", "8.8.8.8", "[::1]", "[2001:4860:4860::8888]",
            "2130706433", "0177.0.0.1", "0x7f.0x1", "0x7f000001", "example.org.")
            .forEach { assertNull(it, safePdfLink("https://$it/")) }
    }

    @Test fun keepsReadingLinksWithoutActiveContent() {
        val page = pdfWebHtml("""<meta http-equiv="refresh" content="0;url=https://other.org">
            <form><input></form><iframe src="https://other.org"></iframe><script>alert(1)</script>
            <img src="https://other.org"><a href="http://other.org">HTTP</a>
            <a onclick="alert(1)" href="/notes">Notas</a>""", "https://example.org/doc")
        assertTrue(page.contains("href=\"https://example.org/notes\""))
        listOf("refresh", "<form", "<input", "<iframe", "<script", "<img", "other.org", "onclick")
            .forEach { assertFalse(it, page.contains(it)) }
    }

    @Test fun rejectsNonPublicDnsAnswers() {
        listOf("0.0.0.0", "10.0.0.1", "100.64.0.1", "127.0.0.1", "169.254.169.254", "172.31.0.1",
            "192.168.1.1", "192.0.2.1", "198.18.0.1", "203.0.113.1", "224.0.0.1", "255.255.255.255",
            "::1", "fd00::1", "fe80::1", "2001:db8::1", "2002:7f00:1::1", "::ffff:127.0.0.1")
            .forEach { assertFalse(it, publicPdfAddress(InetAddress.getByName(it))) }
        listOf("8.8.8.8", "2606:4700:4700::1111").forEach { assertTrue(publicPdfAddress(InetAddress.getByName(it))) }
    }
}
