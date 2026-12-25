package com.tchello.edisciplinas

import androidx.compose.runtime.*
import com.tchello.edisciplinas.moodle.*
import java.time.Instant
import java.time.format.DateTimeFormatter

internal data class LastRead<T>(val data: T, val at: Long = System.currentTimeMillis()) {
    val stamp get() = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm", pt).withZone(uspZone)
        .format(Instant.ofEpochMilli(at))
    // No fallback on denial, mismatched identity, missing forum or an unreadable response.
    fun afterFailure(error: Exception): LastRead<T>? {
        if (error !is MoodleException || error.deniesAccess()) return null
        return when (error.reason) {
            MoodleException.Reason.TIMEOUT, MoodleException.Reason.NETWORK -> this
            MoodleException.Reason.HTTP -> takeIf { error.httpStatus in 500..599 || error.httpStatus in listOf(408, 429) }
            else -> null
        }
    }
}

internal data class ForumWindow(val id: Long, val topics: List<ForumTopic>, val page: Int, val more: Boolean)

// Build a replacement in isolation. A failed page cannot truncate the last complete window.
internal fun forumWindow(previous: ForumWindow?, id: Long, append: Boolean, anchor: Long?,
                         fetch: (Int) -> ForumPage): ForumWindow {
    if (previous != null && previous.id != id) throw MoodleException(MoodleException.Reason.INVALID_RESPONSE)
    val topics = linkedMapOf<Long, ForumTopic>()
    if (append) requireNotNull(previous).topics.associateByTo(topics) { it.moment.id }
    var page = if (append) requireNotNull(previous).page + 1 else 0
    val through = if (append) page else previous?.page ?: 0
    while (true) {
        if (Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException()
        val batch = fetch(page)
        val count = topics.size
        for (topic in batch.topics) topics.putIfAbsent(topic.moment.id, topic)
        if (batch.forumId != id || batch.more && topics.size == count)
            throw MoodleException(MoodleException.Reason.INVALID_RESPONSE)
        // Allow one extra page when an insertion pushes the old anchor off the last page.
        if (!batch.more || page > through || page == through && (append || anchor == null || anchor in topics))
            return ForumWindow(id, topics.values.toList(), page, batch.more)
        page++
    }
}

internal class ForumReading(val course: Long?, val module: Long?) {
    var result by mutableStateOf<LastRead<ForumWindow>?>(null)
        private set
    var query by mutableStateOf("")
    var selected by mutableStateOf<ForumTopic?>(null)
        private set
    var posts by mutableStateOf<List<ForumPost>?>(null)
        private set
    var revoked by mutableStateOf(false)
        private set

    fun select(next: ForumTopic?) {
        if (revoked || next != null && result?.data?.topics?.contains(next) != true) return
        posts = null
        selected = next
    }
    suspend fun load(campus: Campus, append: Boolean, anchor: Long?) {
        if (revoked) return
        val prior = result?.data
        val courseId = requireNotNull(course)
        val moduleId = requireNotNull(module)
        val window = campus.scoped(courseId, WatchKind.FORUM, moduleId) { token, _ ->
            val id = if (append) requireNotNull(prior).id else campus.api.resolveForum(token, courseId, moduleId)
            forumWindow(prior, id, append, anchor) { page -> campus.api.forumPage(token, id, page) }
        }
        if (!revoked) result = LastRead(window)
    }
    suspend fun conversation(campus: Campus) {
        val discussion = selected ?: return
        posts = null
        val forumId = requireNotNull(result).data.id
        val courseId = requireNotNull(course)
        val rows = campus.scoped(courseId, WatchKind.FORUM, requireNotNull(module)) { token, _ ->
            campus.api.forumPosts(token, courseId, forumId, discussion.moment.id)
        }
        if (!revoked && selected === discussion) posts = rows
    }
    fun failed(ex: Exception) {
        result = result?.afterFailure(ex)
        if (result == null) select(null)
        if (ex.deniesAccess()) query = ""
    }
    fun revoke() {
        revoked = true
        selected = null; result = null; query = ""; posts = null
    }
}

// Grade rows have no mandatory stable Moodle ID. Keep opaque list keys for the duration of
// this report only; do not persist assessment names or treat a changed grade as a new row.
internal class GradeAnchors {
    private val keys = mutableMapOf<Triple<String, Boolean, Int>, Long>()
    fun keys(rows: List<GradeItem>): List<Long> {
        val counts = mutableMapOf<Pair<String, Boolean>, Int>()
        return rows.map { row ->
            val group = row.name to row.courseTotal
            val ordinal = counts.getOrDefault(group, 0)
            counts[group] = ordinal + 1
            keys.getOrPut(Triple(row.name, row.courseTotal, ordinal)) { keys.size.toLong() }
        }
    }
}
