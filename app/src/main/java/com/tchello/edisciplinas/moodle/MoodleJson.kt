package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.moodle.MoodleException.Reason
import org.json.JSONArray
import org.jsoup.Jsoup
import com.tchello.edisciplinas.auth.pdfAddress
import com.tchello.edisciplinas.auth.previewAddress
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

private fun invalid(): Nothing = throw MoodleException(Reason.INVALID_RESPONSE)

internal fun parsePublicConfig(body: String): PublicConfig {
    val result = array(body).also { if (it.length() != 1) invalid() }.row(0)
    if (result.flag("error")) serverError(result.optJSONObject("exception") ?: result)
    val data = result.optJSONObject("data") ?: invalid()
    val login = data.number("typeoflogin")?.takeIf { it in 1..Int.MAX_VALUE } ?: invalid()
    return PublicConfig(data.text("sitename"), data.flag("enablemobilewebservice"), login.toInt())
}

internal fun currentUserId(body: String): Long {
    val info = decode(body) as? JSONObject ?: invalid()
    val id = info.id("userid")
    if (info.has("functions")) {
        val functions = info.optJSONArray("functions") ?: invalid()
        if ((0 until functions.length()).none { functions.row(it).opt("name") == ENROL }) {
            throw MoodleException(Reason.PERMISSION)
        }
    }
    return id
}

internal fun parseCourses(body: String): List<Course> = array(body).visibleRows { course ->
    Course(course.id(), plain(course.text("fullname")), plain(course.text("shortname")),
        course.number("startdate") ?: 0, course.number("enddate") ?: 0,course.optString("format"))
}

private val contentDigest=Regex("[0-9a-f]{40}|[0-9a-f]{64}")
internal fun parseSections(body: String): List<Section> = array(body).visibleRows { section ->
    val modules = section.optJSONArray("modules") ?: invalid()
    Section(plain(section.text("name")), modules.visibleRows { item ->
        val id = item.id()
        val kind = item.text("modname")
        val url = activityUrl(kind, id, item.opt("url") as? String)
        val contents = item.optJSONArray("contents")
        val attachments = if (kind in setOf("resource", "folder", "file", "url", "page")) buildList {
            fun addFile(f: JSONObject, raw: String) {
                val filename = (f.opt("filename") as? String)?.trim()
                // A module-level MIME describes a file only for a single-file result.
                val mime = f.opt("mimetype") as? String ?: if (contents?.length() == 1) {
                    item.optJSONObject("contentsinfo")?.optJSONArray("mimetypes")
                        ?.takeIf { it.length() == 1 }?.opt(0) as? String
                } else null
                val address = previewAddress(kind, raw, filename, mime) ?: return
                val name = filename.orEmpty().ifBlank { java.net.URI(address).path.substringAfterLast('/') }
                val modified=f.number("timemodified")?.takeIf {it>0} ?: 0L
                val bytes=f.number("filesize")?.takeIf {it>=0} ?: if(contents?.length()==1)
                    item.optJSONObject("contentsinfo")?.number("filessize")?.takeIf {it>0} else null
                val created=f.number("timecreated")?.takeIf {it>0}
                val hash=(f.opt("contenthash") as? String)?.lowercase()?.takeIf {it.matches(contentDigest)}
                val version=f.number("revision") ?: item.number("revision").takeIf {kind=="resource"}
                // Store a bounded file signature, never server JSON, an access token or a signed URL.
                val rev=if(bytes!=null || hash!=null || created!=null || version!=null || modified>0)
                    "$modified:$bytes:$created:$hash:$version" else null
                add(Attachment(name,address,modified,rev,bytes))
            }
            if (contents != null) for (i in 0 until contents.length()) {
                val f = contents.optJSONObject(i) ?: continue
                if (f.has("type") && f.opt("type") !in listOf("file", "url")) continue
                val raw = f.opt("fileurl") as? String ?: f.opt("url") as? String ?: continue
                addFile(f, raw)
            }
            if ((contents == null || contents.length() == 0) && kind in setOf("resource", "file", "url")) {
                val raw = item.opt("fileurl") as? String ?: item.opt("externalurl") as? String ?: item.opt("url") as? String
                if (raw != null) addFile(item, raw)
            }
        }.distinctBy { it.address.substringBefore('?') } else emptyList()
        // Keep folders and pages navigable. Never replace a compound resource (e.g.
        // index.html plus its illustrations) with its only previewable side file.
        val direct = kind in setOf("resource", "file", "url") && attachments.size == 1 && (contents?.length() ?: 0) <= 1
        var revision=item.optJSONObject("contentsinfo")?.number("lastmodified") ?: 0L
        if(contents!=null) for(i in 0 until contents.length()) {
            revision=maxOf(revision,contents.optJSONObject(i)?.number("timemodified")?:0L)
        }
        Module(id, plain(item.text("name")), kind, url, due(kind, item.optJSONArray("dates")),
            if(direct) attachments.first().address.takeIf(::pdfAddress) else null, plain(item.opt("description") as? String),
            if(direct) emptyList() else attachments,(item.number("indent") ?: 0).coerceIn(0,3).toInt(),
            revision,
            item.number("instance")?.takeIf { it>0 },if(direct) attachments.first().address else null,
            if(direct) attachments.first().revision else null,if(direct) attachments.first().bytes else null)
    },section.number("id")?.takeIf { it>0 },plain(section.opt("summary") as? String),section.number("section")?.toInt())
}

// Parse inert text only; never run course HTML or hand embedded destinations to the OS.
internal fun plain(raw:String?):String {
    val html = raw?.trim().orEmpty()
    if (html.isEmpty() || ('<' !in html && '&' !in html)) return html
    val body=Jsoup.parseBodyFragment(html).body()
    body.select("script,style,noscript,iframe,object").remove()
    body.select("img[alt]").forEach { it.after(org.jsoup.nodes.TextNode(it.attr("alt"))) }
    return body.wholeText().lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}

private inline fun <T> JSONArray.visibleRows(transform: (JSONObject) -> T): List<T> = buildList {
    for (i in 0 until length()) {
        val item = row(i)
        if (item.allowed("visible") && item.allowed("uservisible") && item.allowed("visibleoncoursepage")) {
            add(transform(item))
        }
    }
}

private val legacyDueLabels = setOf("due", "due date", "data de entrega", "entrega", "vencimento", "prazo de entrega")

private fun due(kind: String, dates: JSONArray?): Long? {
    if (dates == null) return null
    var found: Long? = null
    for (i in 0 until dates.length()) {
        val date = dates.optJSONObject(i) ?: continue
        // O identificador do Moodle prevalece sobre rótulos traduzidos. Não usar a última data.
        val isDue = if (date.has("dataid")) {
            date.opt("dataid") == "duedate"
        } else {
            val label = (date.opt("label") as? String)?.trim()?.removeSuffix(":")?.trim()?.lowercase()
            kind == "assign" && label in legacyDueLabels
        }
        if (!isDue) continue
        if (date.has("relativeto")) return null
        val seconds = date.number("timestamp")?.takeIf { it in 1L..253402300799L } ?: return null
        if (found != null && found != seconds) return null
        found = seconds
    }
    return found
}

private fun JSONObject.text(key: String) = (opt(key) as? String)?.trim() ?: invalid()
private fun JSONObject.number(key: String): Long? = when (val value = opt(key)) {
    is Int -> value.toLong()
    is Long -> value
    is String -> value.toLongOrNull()
    else -> null
}
private fun JSONObject.id(key: String = "id") = number(key)?.takeIf { it > 0 } ?: invalid()
private fun JSONObject.allowed(key: String) = !has(key) || flag(key)
private fun JSONObject.flag(key: String) = when (opt(key)) {
    true, 1, "1" -> true
    false, 0, "0" -> false
    else -> invalid()
}
private fun JSONArray.row(index: Int) = optJSONObject(index) ?: invalid()
private fun array(body: String) = decode(body) as? JSONArray ?: invalid()

private fun serverError(error: JSONObject): Nothing {
    val reason = when (error.opt("errorcode")) {
        "invalidtoken", "invalidtokenexpired", "invalidtimedtoken", "requireloginerror", "notloggedin" -> Reason.AUTHENTICATION
        "accessexception", "nopermissions", "notenrolled", "requirecapability", "webservicenotavailable",
        "cannotviewcourse", "coursehidden", "servicenotavailable", "cannotviewgrades", "gradesdisabled" -> Reason.PERMISSION
        else -> when (error.opt("exception")) {
            "webservice_access_exception", "required_capability_exception" -> Reason.PERMISSION
            else -> Reason.SERVER
        }
    }
    throw MoodleException(reason)
}

internal fun decode(body: String): Any {
    checkStructure(body)
    try {
        val tokens = JSONTokener(body)
        val root = tokens.nextValue() ?: invalid()
        if (tokens.nextClean() != '\u0000') invalid()
        if (root is JSONObject && (root.has("exception") || root.has("errorcode"))) serverError(root)
        return root
    } catch (_: JSONException) {
        // JSONException pode incluir o documento inteiro na mensagem.
        invalid()
    }
}

// Limitar a recursão e o volume de objetos antes de materializar o JSON no Android.
private fun checkStructure(body: String) {
    var depth = 0
    var entries = 0
    var quoted = false
    var escaped = false
    for (c in body) {
        if (quoted) {
            if (!escaped && c == '"') quoted = false
            escaped = !escaped && c == '\\'
        } else when (c) {
            '"' -> quoted = true
            '{', '[' -> { depth++; entries++ }
            '}', ']' -> if (--depth < 0) invalid()
            ',' -> entries++
            '/', '#', '\'' -> invalid() // não aceitar comentários ou aspas simples do parser permissivo
        }
        if (c == '\u0000') invalid()
        if (depth > 48 || entries > 150_000) throw MoodleException(Reason.LIMIT)
    }
    if (quoted || depth != 0) invalid()
}