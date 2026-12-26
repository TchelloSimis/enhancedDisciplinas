package com.tchello.edisciplinas

import android.app.Application
import com.tchello.edisciplinas.moodle.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.WeakHashMap

/** Only platform I/O. Campus and the periodic job share the same authority and storage. */
internal interface CampusIo {
    val app: Application
    val cache: File
    val files: File
    val main: CoroutineDispatcher
    val checks: CourseChecks
    val api: MoodleClient
    fun readToken(): String?
    fun saveToken(token: String)
    fun clearToken()
    fun clearWeb(done: (Boolean) -> Unit)
    fun cached(index: FastIndex): Enrollment? = index.enrollment()
    fun preferences(db: WatchStore): WatchStore.Preferences = db.preferences()
    fun elapsed(): Long
    fun schedule(rules: Map<Long, WatchRule>): Boolean
    fun allowed(): Boolean
    fun stop(): Boolean
    fun cancel(id: Long)
    fun post(id: Long, items: List<News>): Boolean
    fun record(stamp: Long, ok: Boolean)
    fun posted(stamp: Long)
}

internal fun CampusIo.tracking(token: String, owner: Long) = WatchStore(File(files, "tracking08"), token, owner)

internal class CourseChecks {
    private val serial = Mutex()
    val fence = Any()
    private val ruleEpochs = mutableMapOf<Long, Any>()
    @Volatile var stamp = 0L; private set
    private var revoking = false
    // Main confined. The job must not keep a ViewModel alive.
    private val listeners = WeakHashMap<Campus, Unit>()
    var owner: Long? = null; private set
    fun attach(campus: Campus) { listeners[campus] = Unit }
    fun active(epoch: Long) = synchronized(fence) { epoch == stamp && !revoking }
    fun identify(actual: Long): Boolean {
        if (owner == null) owner = actual
        return owner == actual
    }
    fun stop(io: CampusIo): Boolean = synchronized(fence) {
        stamp++; revoking = false; owner = null; listeners.clear(); ruleEpochs.clear()
        io.stop()
    }
    fun ruleChanged(io: CampusIo, id: Long) = synchronized(fence) {
        ruleEpochs[id] = Any()
        io.cancel(id)
    }

    // Close emission and submission gates before waiting for Main to clear the UI.
    fun beginRejection(epoch: Long): Boolean = synchronized(fence) {
        if (epoch != stamp) return false
        revoking = true
        true
    }

    private suspend fun reject(io: CampusIo, epoch: Long, token: String) {
        if (!beginRejection(epoch)) return
        withContext(NonCancellable + io.main) {
            if (epoch != stamp) return@withContext
            val live = listeners.keys.toList().filter { it.owns(token) }
            if (live.isNotEmpty()) live.forEach { it.rejectAccess() }
            else {
                stop(io)
                withContext(Dispatchers.IO) { if (io.readToken() == token) io.clearToken() }
            }
        }
    }

    // Run at the transport boundary; cancellation may suppress a late success but
    // must not suppress an actual revocation from the current account.
    suspend fun <T> fetch(io: CampusIo, epoch: Long, token: String, db: WatchStore, id: Long,
                          kind: WatchKind, revalidate: Boolean = true, module: Long? = null, read: () -> T): T {
        val revision = db.revision(id, kind, module)
        val value = try { runInterruptible { read() } }
        catch (e: MoodleException) {
            if (e.deniesAccess() && epoch == stamp) {
                if (e.reason == MoodleException.Reason.AUTHENTICATION || e.httpStatus == 401) reject(io, epoch, token)
                else {
                    val deniedModule = if (kind == WatchKind.FORUM && e.forumDirectory) null else module
                    runCatching { db.deny(id, kind, deniedModule) }
                    withContext(NonCancellable + io.main) {
                        if (epoch == stamp) {
                            runCatching { ruleChanged(io, id) }
                            listeners.keys.toList().filter { it.owns(token) }.forEach { it.denied(id, kind, deniedModule) }
                        }
                    }
                }
            }
            throw e
        }
        currentCoroutineContext().ensureActive()
        // A single forum page cannot revalidate all discussions in this offering.
        check(active(epoch))
        check(if (revalidate) db.validate(id, kind, revision, module) else db.revision(id, kind, module) == revision)
        return value
    }

    suspend fun scan(io: CampusIo, token: String, owner: Long, db: WatchStore, id: Long,
                     entries: List<Entry>?, background: Boolean, epoch: Long): Boolean = serial.withLock {
        if (epoch != stamp) return@withLock false
        val revision = synchronized(fence) { ruleEpochs[id] }
        fun current() = synchronized(fence) { epoch == stamp && !revoking && ruleEpochs[id] === revision }
        val rule = db.preferences().rules[id] ?: return@withLock true
        if (rule.hidden) return@withLock true
        val kinds = if (background) rule.notify else rule.follow
        if (kinds.isEmpty()) return@withLock true
        val rows = when {
            db.permits(id) && kinds.all { it == WatchKind.GRADE } -> emptyList()
            db.permits(id) && entries != null -> entries
            else -> fetch(io, epoch, token, db, id, WatchKind.MATERIAL) {
                projectCourse(id, "", io.api.materials(token, id))
            }
        }
        if (!db.permits(id)) return@withLock false
        for (kind in kinds) {
            currentCoroutineContext().ensureActive()
            if (!current()) return@withLock false
            val signals = when (kind) {
                WatchKind.GRADE -> fetch(io, epoch, token, db, id, kind) { gradeSignals(io.api.grades(token, id, owner)) }
                WatchKind.FORUM -> {
                    // Resolve once. Only a complete read of this exact module can
                    // reopen its queue; a directory or another module is not proof.
                    val forums = rows.filter { it.kind == "forum" && it.courseId == id }
                    if (forums.isEmpty()) {
                        if (!db.permits(id, kind)) return@withLock false
                        emptyList()
                    } else {
                        val directory = fetch(io, epoch, token, db, id, kind, revalidate = false) {
                            io.api.forumDirectory(token, id)
                        }
                        forums.flatMap { forum ->
                            if (!current()) return@withLock false
                            fetch(io, epoch, token, db, id, kind, module = requireNotNull(forum.moduleId)) {
                                io.api.discussionSignals(token, id, listOf(forum), directory)
                            }
                        }
                    }
                }
                else -> entrySignals(rows, kind, rule)
            }
            currentCoroutineContext().ensureActive()
            if (!current()) return@withLock false
            db.observe(id, kind, signals, rule)
        }
        if (rule.notify.isEmpty()) return@withLock true
        val pending = db.pending(id).filter { db.permits(it) }
        if (pending.isEmpty()) return@withLock true
        if (io.readToken() != token) return@withLock false
        currentCoroutineContext().ensureActive()
        val accepted = db.deliver(id, rule, pending) {
            synchronized(fence) { current() && runCatching { io.post(id, pending) }.getOrDefault(false) }
        }
        if (accepted) {
            db.acknowledge(pending.mapTo(hashSetOf()) { it.id })
            synchronized(fence) { if (epoch == stamp) io.posted(epoch) }
            if (db.rules()[id] != rule) io.cancel(id)
        }
        accepted
    }

    suspend fun background(io: CampusIo, epoch: Long): Boolean {
        val token = io.readToken() ?: return false
        if (epoch != stamp) return false
        val api = io.api
        val enrollment = try {
            val user = runInterruptible { api.siteUser(token) }
            suspend fun verify(id: Long) = withContext(NonCancellable + io.main) {
                (epoch == stamp && identify(id)).also { if (!it) reject(io, epoch, token) }
            }
            if (!verify(user)) return false
            val saved = io.cached(FastIndex(File(io.cache, "courses07"), token))
            if (saved != null && !verify(saved.owner)) return false
            currentCoroutineContext().ensureActive()
            runInterruptible { api.enrollment(token, user) }
        } catch (e: MoodleException) {
            if (e.deniesAccess()) reject(io, epoch, token)
            return false
        }
        if (epoch != stamp || io.readToken() != token) return false
        val db = io.tracking(token, enrollment.owner)
        val allowed = enrollment.courses.mapTo(hashSetOf()) { it.id }
        var complete = true
        for ((id, rule) in db.preferences().rules) {
            currentCoroutineContext().ensureActive()
            if (epoch != stamp) return false
            if (id in allowed && !rule.hidden && rule.notify.isNotEmpty()) try {
                if (!scan(io, token, enrollment.owner, db, id, null, true, epoch)) complete = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { complete = false }
        }
        return complete
    }
}
