package com.tchello.edisciplinas.ui

import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory
import org.jsoup.Jsoup
import org.jsoup.safety.Safelist

// Android layers TLS over a connected socket. Reject a changed peer before the
// handshake; leave SNI, certificate chain and hostname checks to the platform.
private class PublicTls(private val allowed: Set<InetAddress>) : SSLSocketFactory() {
    private val tls = HttpsURLConnection.getDefaultSSLSocketFactory()
    override fun getDefaultCipherSuites() = tls.defaultCipherSuites
    override fun getSupportedCipherSuites() = tls.supportedCipherSuites
    override fun createSocket(s: Socket, host: String, port: Int, close: Boolean): Socket {
        if (port != 443 || s.port != 443 || s.inetAddress !in allowed) {
            s.close()
            throw IOException()
        }
        return tls.createSocket(s, host, port, close)
    }
    override fun createSocket(): Socket = throw IOException()
    override fun createSocket(h: String, p: Int): Socket = throw IOException()
    override fun createSocket(h: String, p: Int, l: InetAddress, n: Int): Socket = throw IOException()
    override fun createSocket(h: InetAddress, p: Int): Socket = throw IOException()
    override fun createSocket(h: InetAddress, p: Int, l: InetAddress, n: Int): Socket = throw IOException()
}

private const val MAX_HTML = 2 * 1024 * 1024

// Only the confirmed document is fetched. Never let Chromium resolve hosts,
// follow unchecked resource redirects or submit a form on the user's behalf.
internal fun pdfWebPage(link: String): String {
    val uri = URI(requireNotNull(safePdfLink(link)))
    val peers = InetAddress.getAllByName(uri.host).toSet()
    require(peers.isNotEmpty() && peers.all(::publicPdfAddress))
    val connection = uri.toURL().openConnection(Proxy.NO_PROXY) as HttpsURLConnection
    try {
        connection.sslSocketFactory = PublicTls(peers)
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10000
        connection.readTimeout = 15000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "text/html, application/xhtml+xml")
        require(connection.responseCode == 200)
        require(connection.contentType?.substringBefore(';')?.trim()?.lowercase() in
            setOf("text/html", "application/xhtml+xml"))
        require(connection.getHeaderField("Content-Disposition")?.substringBefore(';')?.trim()
            ?.let { it.equals("inline", true) } != false)
        require(connection.contentLengthLong <= MAX_HTML)
        val html = connection.inputStream.use { stream ->
            val bytes = ByteArray(MAX_HTML + 1)
            var size = 0
            while (size <= MAX_HTML) {
                val n = stream.read(bytes, size, bytes.size - size)
                if (n < 0) break
                size += n
            }
            require(size in 1..MAX_HTML)
            String(bytes, 0, size, Charsets.UTF_8)
        }
        return pdfWebHtml(html, link)
    } finally {
        connection.disconnect()
    }
}

internal fun themedPdfPage(page: String, dark: Boolean): String {
    val palette = if (dark) "color-scheme:dark;background:#121212;color:#eee" else "color-scheme:light;background:white;color:#191919"
    val link = if (dark) "#aac7ff" else "#204fa3"
    return page.replaceFirst("<style>", "<style>html{$palette}a,a:visited{color:$link}")
}

internal fun pdfWebHtml(html: String, link: String): String {
    val rules = Safelist.relaxed().removeTags("img").removeProtocols("a", "href", "http", "ftp", "mailto")
    val body = Jsoup.clean(html, link, rules)
    require(body.isNotBlank())
    return """<meta name="viewport" content="width=device-width, initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; form-action 'none'; base-uri 'none'; style-src 'unsafe-inline'">
        <style>body{font:1rem/1.55 sans-serif;margin:1rem;overflow-wrap:anywhere}pre{white-space:pre-wrap}</style>$body"""
}
