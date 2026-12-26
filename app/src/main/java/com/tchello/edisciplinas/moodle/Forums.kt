package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.auth.MOODLE_HOST
import com.tchello.edisciplinas.auth.SITE
import com.tchello.edisciplinas.auth.officialHost
import com.tchello.edisciplinas.auth.previewAddress
import com.tchello.edisciplinas.auth.previewType
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.TextNode
import java.net.URI
import java.text.Normalizer

internal data class ForumMoment(val id: Long, val title: String, val modified: Long, val replies: Int)
internal data class ForumTopic(val moment: ForumMoment, val author: String, val latest: String,
    val pinned: Boolean, val excerpt: String)
internal data class ForumPage(val forumId: Long, val topics: List<ForumTopic>, val more: Boolean)
internal data class ForumPost(val id: Long, val parent: Long?, val subject: String, val author: String,
    val created: Long?, val message: String, val files: List<Attachment>, val privateReply: Boolean)

private const val PAGE_SIZE = 20
private fun invalidForum(): Nothing = throw MoodleException(MoodleException.Reason.INVALID_RESPONSE)
private fun JSONObject.numberField(key: String, minimum: Long = 1): Long =
    opt(key)?.toString()?.toLongOrNull()?.takeIf { it >= minimum } ?: invalidForum()
private fun JSONObject.seconds(key: String) = numberField(key).takeIf { it <= 253402300799L } ?: invalidForum()
private fun JSONArray.objects() = List(length()) { optJSONObject(it) ?: invalidForum() }
private fun JSONObject.rows(key: String) = optJSONArray(key)?.objects() ?: invalidForum()
private fun JSONObject.enabled(key: String) = opt(key) in listOf(true, 1, "1")
private fun forumResult(body: String): JSONObject {
    val result = decode(body) as? JSONObject ?: invalidForum()
    if (result.has("warnings") && result.rows("warnings").isNotEmpty())
        throw MoodleException(MoodleException.Reason.PERMISSION)
    return result
}

private fun JSONObject.clean(key: String): String {
    val raw = (opt(key) as? String)?.trim().orEmpty()
    if ('<' !in raw && '&' !in raw) return raw
    val body = Jsoup.parseBodyFragment(raw).body()
    body.select("script, style, noscript, iframe, object").remove()
    body.select("img[alt]").forEach { it.after(TextNode(it.attr("alt"))) }
    body.select("p, div, li, tr, h1, h2, h3, blockquote").forEach { it.after(TextNode("\n")) }
    return body.wholeText().lineSequence().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")
}

private val accents = Regex("\\p{M}+")
private fun String.searchable() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(accents, "")
internal fun List<ForumTopic>.matchingTopics(query: String): List<ForumTopic> {
    val term = query.trim().searchable()
    if (term.isEmpty()) return this
    return filter { topic -> listOf(topic.moment.title, topic.author, topic.latest, topic.excerpt)
        .any { term in it.searchable() } }
}

// course_modules.id is not forum.id. Never fall back to the first forum in a course.
internal fun MoodleClient.resolveForum(token: String, courseId: Long, moduleId: Long): Long {
    require(courseId > 0 && moduleId > 0)
    return forumDirectory(token,courseId)[moduleId] ?: invalidForum()
}
internal fun MoodleClient.forumDirectory(token:String,courseId:Long):Map<Long,Long> {
    require(courseId>0)
    // Direct reading resolves the shared directory and then reads one module in
    // the same session. Keep the origin of a refusal without splitting that scope.
    val data = try {
        decode(rest(token, "mod_forum_get_forums_by_courses", "courseids[0]" to "$courseId"))
    } catch (e: MoodleException) {
        throw MoodleException(e.reason, e.httpStatus, forumDirectory = true).also { it.initCause(e) }
    }
    val forums = (data as? JSONArray)?.objects() ?: invalidForum()
    return buildMap {
        for(row in forums) if(row.numberField("course")==courseId) {
            if(put(row.numberField("cmid"),row.numberField("id"))!=null)invalidForum()
        }
    }
}

internal fun MoodleClient.forumPage(token: String, forumId: Long, page: Int): ForumPage {
    require(forumId > 0 && page >= 0)
    val result = forumResult(rest(token, "mod_forum_get_forum_discussions", "forumid" to "$forumId",
        "sortorder" to "1", "page" to "$page", "perpage" to "$PAGE_SIZE"))
    val topics = result.rows("discussions").map { row ->
        // id and modified refer to the first post, not to the discussion.
        val moment = ForumMoment(row.numberField("discussion"), row.clean("name").ifBlank { invalidForum() },
            row.seconds("timemodified"), row.numberField("numreplies", 0).takeIf { it <= Int.MAX_VALUE }
                ?.toInt() ?: invalidForum())
        ForumTopic(moment, row.clean("userfullname"), row.clean("usermodifiedfullname"),
            row.enabled("pinned"), row.clean("message").take(240))
    }
    if (topics.map { it.moment.id }.distinct().size != topics.size) invalidForum()
    return ForumPage(forumId, topics, topics.size >= PAGE_SIZE)
}

internal fun MoodleClient.forumChanges(token: String, courseId: Long, moduleId: Long): List<ForumMoment> {
    return momentsFor(token,resolveForum(token,courseId,moduleId))
}
internal fun MoodleClient.momentsFor(token:String,forum:Long):List<ForumMoment> {
    val moments = linkedMapOf<Long, ForumMoment>()
    // Moodle sorts pinned/favourite threads first. Sort across pages, not just the first one.
    for (page in 0 until 100) {
        val batch = forumPage(token, forum, page)
        val before = moments.size
        for (topic in batch.topics) {
            val item = topic.moment
            if ((moments[item.id]?.modified ?: 0L) <= item.modified) moments[item.id] = item
        }
        if (!batch.more) return moments.values.sortedByDescending { it.modified }
        if (moments.size == before) invalidForum()
    }
    throw MoodleException(MoodleException.Reason.LIMIT)
}

// Moodle's stored_file_exporter uses url (often /pluginfile.php), not the export/action URL.
private fun JSONObject.forumFiles(post: Long): List<Attachment> = buildList {
    for (field in listOf("attachments", "messageinlinefiles")) {
        for (file in optJSONArray(field)?.objects().orEmpty()) {
            val raw = (file.opt("url") as? String) ?: (file.opt("fileurl") as? String) ?: continue
            if (officialHost(raw) != MOODLE_HOST) continue
            val address = raw.replaceFirst("$SITE/pluginfile.php/", "$SITE/webservice/pluginfile.php/")
            val uri = URI(address)
            if (uri.rawFragment != null || uri.rawQuery !in listOf(null, "forcedownload=1", "forcedownload=0")) continue
            val path = uri.path ?: continue
            if (!path.matches(Regex("/webservice/pluginfile[.]php/[0-9]+/mod_forum/(attachment|post)/$post/.+")) ||
                path.split('/').any { it == "." || it == ".." } || path.any { it < ' ' || it in "\\%?#" }) continue
            val filename = (file.opt("filename") as? String)?.trim()
            // Keep unsupported formats as labels, but don't promote an opaque
            // name to a button without the exporter's matching raster metadata.
            if (previewType(address) != null && previewAddress("forum", raw, filename, file.opt("mimetype") as? String) == null) continue
            add(Attachment(filename.orEmpty().ifBlank { path.substringAfterLast('/') }, address))
        }
    }
}.distinctBy { it.address }

internal fun MoodleClient.forumPosts(token: String, courseId: Long, forumId: Long, discussion: Long): List<ForumPost> {
    require(courseId > 0 && forumId > 0 && discussion > 0)
    val result = forumResult(rest(token, "mod_forum_get_discussion_posts", "discussionid" to "$discussion",
        "sortby" to "created", "sortdirection" to "ASC", "includeinlineattachments" to "1"))
    if (result.numberField("courseid") != courseId || result.numberField("forumid") != forumId) invalidForum()
    val seen = mutableSetOf<Long>()
    return result.rows("posts").map { row ->
        val id = row.numberField("id")
        if (!seen.add(id) || row.numberField("discussionid") != discussion) invalidForum()
        val parent = if (row.isNull("parentid")) null else row.numberField("parentid", 0).takeIf { it > 0 }
        val created = if (row.isNull("timecreated")) null else row.seconds("timecreated")
        val deleted = row.enabled("isdeleted")
        val author = row.optJSONObject("author")?.clean("fullname").orEmpty()
        ForumPost(id, parent, if (deleted) "Publicação excluída" else row.clean("subject"),
            if (deleted) "" else author, created, if (deleted) "" else row.clean("message"),
            if (deleted || created == null) emptyList() else row.forumFiles(id), row.enabled("isprivatereply"))
    }
}