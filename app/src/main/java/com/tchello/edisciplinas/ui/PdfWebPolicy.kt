package com.tchello.edisciplinas.ui

import java.net.InetAddress
import java.net.URI

private val localDomains = setOf("local", "localhost", "lan", "internal", "home", "corp", "intranet",
    "localdomain", "private", "arpa", "onion", "test", "invalid", "example", "alt")
private val dnsLabel = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
private val publicSuffix = Regex("[a-z]{2,63}")

// Pure: even DNS must wait for the user's confirmation.
internal fun safePdfLink(raw: String): String? {
    if (raw.length !in 1..8192 || raw.any { it.isWhitespace() || it.isISOControl() || it == '\\' ||
            it.category == CharCategory.FORMAT || it.isSurrogate() }) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null) return null
    val host = uri.host ?: return null
    val authority = uri.rawAuthority ?: return null
    if (authority != host && authority != "$host:443") return null
    val labels = host.lowercase().split('.')
    if (host.length > 253 || labels.size < 2 || !labels.all(dnsLabel::matches) ||
        !publicSuffix.matches(labels.last()) || labels.last() in localDomains) return null
    return "https://" + authority.lowercase() + raw.substring(8 + authority.length)
}

internal fun publicPdfAddress(address: InetAddress): Boolean {
    val bytes = address.address.map { it.toInt() and 255 }
    val (a, b, c, d) = bytes
    if (bytes.size == 16) {
        // Global unicast only, excluding transition, documentation and special-use prefixes.
        return a in 0x20..0x3f && !(a == 0x20 && (b == 2 || b == 1 &&
            (c < 2 || c == 0x0d && d == 0xb8))) && !(a == 0x3f && b == 0xff && c < 16)
    }
    return a in 1..223 && a != 10 && a != 127 && !(a == 100 && b in 64..127) &&
        !(a == 169 && b == 254) && !(a == 172 && b in 16..31) &&
        !(a == 192 && (b == 168 || b == 0 && c in setOf(0, 2) || b == 88 && c == 99)) &&
        !(a == 198 && (b in 18..19 || b == 51 && c == 100)) && !(a == 203 && b == 0 && c == 113)
}
