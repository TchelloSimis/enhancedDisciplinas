package suite.updates

import android.util.JsonReader
import android.util.JsonToken
import java.io.ByteArrayOutputStream
import java.net.CookieHandler
import java.net.URL
import javax.net.ssl.HttpsURLConnection

// Based on Hermes Manager's Releases.kt. Only this repo's stable Android channel.
internal object Release {
    const val REPO = "enhancedDisciplinas"
    const val ENDPOINT = "https://api.github.com/repos/TchelloSimis/enhancedDisciplinas/releases/latest"
    const val EN = false
    const val PRIVATE = false
    private const val LIMIT = 524288
    private const val NUM = "(0|[1-9][0-9]{0,8})"
    private const val CORE = """v?$NUM\.$NUM\.$NUM"""
    private val stable = Regex(CORE)
    private val local = Regex(CORE + """(?:-([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*))?(?:\+[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*)?""")
    fun comparable(tag: String, installed: String) = stable.matches(tag) && local.matches(installed)
    fun newer(tag: String, installed: String): Boolean {
        val t = stable.matchEntire(tag) ?: return false
        val v = local.matchEntire(installed) ?: return false
        for (i in 1..3) {
            val d = t.groupValues[i].toInt().compareTo(v.groupValues[i].toInt())
            if (d != 0) return d > 0
        }
        return v.groups[4] != null
    }
    fun link(tag: String) = if (stable.matches(tag)) "https://github.com/TchelloSimis/$REPO/releases/tag/$tag" else null
    fun allow(auto: Boolean, manual: Boolean, busy: Boolean, until: Long, now: Long) =
        (auto || manual) && !busy && (now >= until || until - now > 86400)
    fun backoff(retry: String?, reset: String?, now: Long) = maxOf(
        retry?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
        (reset?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L) - now
    ).coerceIn(60L,86400L)
    enum class Status { FOUND, EMPTY, MISSING, ERROR, LIMIT }
    data class Result(val status: Status, val tag: String = "", val wait: Long = 0)
    fun status(code: Int) = when (code) {
        204 -> Status.EMPTY
        404 -> Status.MISSING
        403,429 -> Status.LIMIT
        else -> Status.ERROR
    }
    fun parse(bytes: ByteArray): Result {
        val bad = Result(Status.ERROR)
        if (bytes.size > LIMIT) return bad
        return try {
            JsonReader(java.io.InputStreamReader(bytes.inputStream(), Charsets.UTF_8.newDecoder())).use { r ->
                var tag: String? = null
                val flags = mutableSetOf<String>()
                r.beginObject()
                while (r.hasNext()) when (val key = r.nextName()) {
                    "tag_name" -> {
                        if (tag != null || r.peek() != JsonToken.STRING) return bad
                        tag = r.nextString()
                    }
                    "prerelease", "draft" -> if (!flags.add(key) || r.peek() != JsonToken.BOOLEAN || r.nextBoolean()) return bad
                    else -> r.skipValue()
                }
                r.endObject()
                val value = tag ?: return bad
                if (flags.size == 2 && stable.matches(value) && r.peek() == JsonToken.END_DOCUMENT) Result(Status.FOUND,value) else bad
            }
        } catch (_: Exception) { bad }
    }
    fun fetch(): Result {
        val bad = Result(Status.ERROR)
        if (CookieHandler.getDefault() != null) return bad
        val c = URL(ENDPOINT).openConnection() as HttpsURLConnection
        try {
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = 5000
            c.readTimeout = 6000
            c.setRequestProperty("User-Agent", "$REPO-Android")
            if (!PRIVATE) c.setRequestProperty("Accept", "application/vnd.github+json")
            val code = c.responseCode
            val wait = if (code == 429 || code == 403 || c.getHeaderField("X-RateLimit-Remaining") == "0")
                backoff(c.getHeaderField("Retry-After"), c.getHeaderField("X-RateLimit-Reset"), System.currentTimeMillis()/1000) else 0L
            if (code != 200) return Result(status(code), wait=wait)
            if (c.contentLengthLong > LIMIT) return bad
            val bytes = ByteArrayOutputStream()
            val end = System.nanoTime() + 12_000_000_000L
            c.inputStream.use { stream ->
                val b = ByteArray(8192)
                while (true) {
                    val n = stream.read(b)
                    if (n < 0) break
                    if (bytes.size()+n > LIMIT || System.nanoTime()-end >= 0) return bad
                    bytes.write(b,0,n)
                }
            }
            return parse(bytes.toByteArray()).copy(wait=wait)
        } finally { c.disconnect() }
    }
}