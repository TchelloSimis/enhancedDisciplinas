package com.tchello.edisciplinas

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal enum class WatchKind { MATERIAL, TASK, FORUM, GRADE }
internal data class WatchRule(
    val hidden: Boolean = false,
    val follow: Set<WatchKind> = emptySet(),
    val notify: Set<WatchKind> = emptySet(),
    val sections: Set<String> = emptySet(),
    val includeNewTopics: Boolean = false,
    val knownSections: Set<String> = emptySet()
)
internal data class Signal(
    val kind: WatchKind, val key: String, val title: String, val revision: String,
    val entryId: String? = null, val sectionKey: String? = null,
    val fileStamp: String? = null, val fileRevision: String? = null, val fileBytes: Long? = null
)
internal data class News(
    val id: String, val courseId: Long, val kind: WatchKind, val title: String,
    val entryId: String?, val time: Long, val read: Boolean = false,
    val fileUpdated: Boolean = false
)

/** Single process. Each operation reloads the committed snapshot under the same lock. */
internal class WatchStore(root: File, token: String, owner: Long) {
    companion object {
        // Logout can precede adoption (cancelled/failed restore). Retire writers before deleting snapshots.
        fun clearAll(root: File) = synchronized(generations) {
            val dir = root.canonicalFile
            generations.keys.removeAll { it.parentFile == dir }
            dir.listFiles()?.filter { it.name.startsWith("watch-") }?.forEach { Files.deleteIfExists(it.toPath()) }
            Unit
        }
        private const val MAX_BYTES = 16 * 1024 * 1024
        private const val VERSION = 5
        private const val REBASE = "resume-without-backlog"
        private const val BLOCKED_MODULE = "blocked-forum:"
        private val generations = mutableMapOf<File, Generation>()
        private val base64 = Base64.getUrlEncoder().withoutPadding()
    }

    private val key = SecretKeySpec(sessionKey(token, "watch/data/$owner"), "AES")
    private val file = File(root, "watch-" + base64.encodeToString(sessionKey(token, "watch/name/$owner"))).canonicalFile
    private val temp = File(file.path + ".tmp")
    private val generation = synchronized(generations) { generations.getOrPut(file) { Generation() } }

    private data class Scope(val courseId: Long, val kind: WatchKind, val module: Long? = null)
    private fun forumModule(id: Long, entryId: String?): Long? = entryId?.substringAfterLast(':')?.toLongOrNull()
        ?.takeIf { it > 0 && entryId == "usp:$id:$it" }
    // MATERIAL is the whole course contents endpoint. A grade/forum refusal is narrower.
    private class Generation {
        @Volatile var denied = emptySet<Scope>()
        @Volatile var revisions = emptyMap<Scope, Any>()
    }
    private class State(val writable: Boolean = true) {
        val denied = mutableSetOf<Scope>()
        val rules = mutableMapOf<Long, WatchRule>()
        // Presence, even with an empty set, means the first successful load has occurred.
        val seen = mutableMapOf<Scope, MutableSet<String>>()
        val feed = mutableListOf<News>()
        val queue = mutableSetOf<String>()
        val favorites = mutableSetOf<String>()
    }

    private inline fun <T> locked(inactive: T, action: State.() -> T): T = synchronized(generations) {
        if (generations[file] !== generation) inactive else load().apply {
            denied.addAll(generation.denied)
            generation.denied = denied.toSet()
        }.action()
    }

    data class Preferences(val rules: Map<Long, WatchRule>, val feed: List<News>, val favorites: Set<String>)
    private fun State.requireWritable() {
        if (!writable) throw IOException("Watch snapshot unavailable")
    }
    // Treat an unreadable snapshot differently from a new account, including when verifying
    // the removal of the last rule. Read a single revision for the initial account projection.
    fun preferences(): Preferences = locked<Preferences?>(null) {
        requireWritable()
        Preferences(rules, feed.filter { rules[it.courseId]?.hidden != true && permits(it) }, favorites)
    } ?: throw IOException("Retired watch store")

    fun permits(id: Long, kind: WatchKind = WatchKind.MATERIAL, module: Long? = null): Boolean {
        val denied = generation.denied
        return Scope(id, WatchKind.MATERIAL) !in denied && Scope(id, kind) !in denied &&
            (module == null || Scope(id, kind, module) !in denied)
    }
    fun permits(item: News): Boolean = if (item.kind == WatchKind.FORUM)
        forumModule(item.courseId, item.entryId)?.let { permits(item.courseId, item.kind, it) } == true
    else permits(item.courseId, item.kind)

    // Read the immutable revision map without disk I/O, including on the main thread.
    // Revalidation opens a scope for new work, never for work admitted before refusal.
    data class Revision(private val session: Any, private val course: Long, private val kind: WatchKind,
                        private val module: Long?, private val courseEpoch: Any?, private val sourceEpoch: Any?,
                        private val moduleEpoch: Any?)
    fun revision(id: Long, kind: WatchKind, module: Long? = null): Revision {
        val revisions = generation.revisions
        return Revision(generation, id, kind, module, revisions[Scope(id, WatchKind.MATERIAL)],
            revisions[Scope(id, kind)], module?.let { revisions[Scope(id, kind, it)] })
    }
    fun deny(id: Long, kind: WatchKind, module: Long? = null) = synchronized(generations) {
        val key = Scope(id, kind, module)
        generation.denied = generation.denied + key // Fail closed even on a storage error.
        generation.revisions = generation.revisions + (key to Any())
        locked(Unit) { save(this) }
    }
    fun validate(id: Long, kind: WatchKind, expected: Revision, module: Long? = null) = synchronized(generations) {
        val source = Scope(id, kind)
        if (generations[file] !== generation || revision(id, kind, module) != expected ||
            (kind != WatchKind.MATERIAL && !permits(id))) return@synchronized false
        if (kind == WatchKind.FORUM && module == null) return@synchronized false
        val key = Scope(id, kind, module)
        if (key in generation.denied || source in generation.denied) locked(Unit) {
            requireWritable()
            if (kind == WatchKind.FORUM && denied.remove(source)) {
                // A directory refusal or a legacy v5 veto has no module provenance.
                // Keep every other saved forum suspended, even if omitted from this scan.
                for (item in feed) if (item.courseId == id && item.kind == kind)
                    forumModule(item.courseId, item.entryId)?.let { denied.add(Scope(id, kind, it)) }
            }
            denied.remove(key)
            save(this)
            generation.denied = denied.toSet()
        }
        permits(id, kind, module)
    }

    // Check the live rule, permissions and queue together at the actual emission boundary.
    fun deliver(id: Long, rule: WatchRule, items: List<News>, post: () -> Boolean): Boolean = locked(false) {
        requireWritable()
        rules[id] == rule && !rule.hidden && items.isNotEmpty() && items.all {
            it.courseId == id && it.kind in rule.notify && it.id in queue && permits(it)
        } && post()
    }

    fun rules(): Map<Long, WatchRule> = locked(emptyMap()) { rules }

    fun favorites(): Set<String> = locked(emptySet()) { favorites.toSet() }

    fun toggleFavorite(id: String): Set<String> = favorite(id, null)
    fun setFavorite(id: String, saved: Boolean): Set<String> = favorite(id, saved)
    private fun favorite(id: String, saved: Boolean?): Set<String> = locked(emptySet()) {
        requireWritable()
        require(id.length in 1..160 && (id.startsWith("usp:") || id.startsWith("summary:")))
        val desired = saved ?: (id !in favorites)
        val changed = if (desired) favorites.add(id) else favorites.remove(id)
        require(favorites.size <= 100000)
        if (changed) save(this)
        favorites.toSet()
    }

    class RuleChanged : IOException("Rule changed")

    // Visibility is not a rule replacement. Keep unread items and the frozen topic selection.
    // The first valid scan on return absorbs the hidden interval, including newly added topics.
    fun visibility(courseId: Long, hidden: Boolean, expected: WatchRule? = null) = locked(Unit) {
        requireWritable()
        val old = rules[courseId] ?: WatchRule()
        if (expected != null && old != expected) throw RuleChanged()
        if (old.hidden == hidden) return@locked
        val next = old.copy(hidden = hidden)
        if (next == WatchRule()) rules.remove(courseId) else rules[courseId] = next
        feed.filter { it.courseId == courseId }.forEach { queue.remove(it.id) }
        for (kind in old.follow) seen.getOrPut(Scope(courseId, kind)) { mutableSetOf() }.add(REBASE)
        save(this)
    }

    fun set(courseId: Long, rule: WatchRule, expected: WatchRule? = null) = locked(Unit) {
        requireWritable()
        val material = WatchKind.MATERIAL in rule.follow && !rule.hidden
        val sections = if (material) rule.sections.toSet() else emptySet()
        val auto = material && rule.includeNewTopics
        val known = when {
            auto -> rule.knownSections + sections
            sections.isNotEmpty() -> rule.knownSections.toSet()
            else -> emptySet()
        }
        require((sections + known).all { it.isSectionOf(courseId) })
        val normalized = rule.copy(follow = rule.follow.toSet(), notify = rule.notify intersect rule.follow,
            sections = sections, includeNewTopics = auto, knownSections = known)
        val old=rules[courseId] ?: WatchRule()
        if (expected != null && old != expected) throw RuleChanged()
        if (old == normalized) return@locked
        if (normalized == WatchRule()) rules.remove(courseId) else rules[courseId] = normalized
        // Starting again must not send a backlog from the disabled interval.
        val visible = old.knownSections + normalized.knownSections + old.sections + sections
        val scopeChanged = old.selectedSections(visible) != normalized.selectedSections(visible) ||
            (old.sections.isEmpty() && !old.includeNewTopics) != (sections.isEmpty() && !auto)
        fun disabled(id: Long, kind: WatchKind) = id == courseId && (normalized.hidden || kind !in normalized.follow ||
            (kind==WatchKind.MATERIAL && scopeChanged))
        seen.keys.removeAll { disabled(it.courseId, it.kind) }
        feed.removeAll { disabled(it.courseId, it.kind) }
        queue.retainAll(feed.filter {it.courseId!=courseId || it.kind in normalized.notify}.mapTo(hashSetOf()){it.id})
        save(this)
    }

    /** Call only on successful loads. An empty list is a valid baseline, not a deletion. */
    fun observe(courseId: Long, kind: WatchKind, signals: List<Signal>, expected:WatchRule?=null): List<News> = locked(emptyList()) {
        val rule = rules[courseId] ?: return@locked emptyList()
        if (!permits(courseId, kind)) return@locked emptyList()
        if ((expected!=null && expected!=rule) || rule.hidden || kind !in rule.follow) return@locked emptyList()
        val batch = signals.filter { signal ->
            signal.kind == kind && (kind != WatchKind.FORUM ||
                forumModule(courseId, signal.entryId)?.let { permits(courseId, kind, it) } == true)
        }.associateBy { it.key }
        if (signals.isNotEmpty() && batch.isEmpty()) return@locked emptyList()
        val scope = Scope(courseId, kind)
        val initial = scope !in seen
        val history = seen.getOrPut(scope) { mutableSetOf() }
        val additions = mutableListOf<News>()
        val now = System.currentTimeMillis()
        val digest = MessageDigest.getInstance("SHA-256")
        // v1/v2 stored opaque key+revision pairs only. Seed the new material identities
        // once without replaying existing files or discarding unread/pending events.
        val migrating = batch.isNotEmpty() && history.remove("legacy-material")
        val resuming = history.remove(REBASE)
        var dirty = initial || migrating || resuming
        fun hash(key: String, value: String): String {
            digest.update(key.toByteArray())
            digest.update(0xff.toByte())
            return base64.encodeToString(digest.digest(value.toByteArray()))
        }
        for (signal in batch.values) {
            // Missing optional metadata is not a revision. Remember each dimension
            // independently so a late response cannot roll the observed version back.
            fun changed(field: String, value: String?): Boolean {
                if (value == null) return false
                val first = history.add("$field:${hash(signal.key, "")}")
                val fresh = history.add("$field:${hash(signal.key, ":$value")}")
                if (fresh || first) dirty = true
                return fresh && !first
            }
            val stamp = changed("stamp", signal.fileStamp)
            val revision = changed("rev", signal.fileRevision)
            val size = changed("size", signal.fileBytes?.toString())
            val updated = stamp || revision || size
            val fresh = history.add(hash(signal.key, signal.revision))
            if (fresh) dirty = true
            val newTopic = kind == WatchKind.MATERIAL && rule.includeNewTopics &&
                signal.sectionKey?.isSectionOf(courseId) == true && signal.sectionKey !in rule.knownSections
            if (!resuming && (fresh || updated) && ((!initial && !migrating) || newTopic)) {
                additions += News(UUID.randomUUID().toString(), courseId, kind, signal.title, signal.entryId, now,
                    fileUpdated = updated)
            }
        }
        if (dirty) {
            feed.addAll(0, additions)
            if(kind in rule.notify)additions.mapTo(queue){it.id}
            save(this)
        }
        if (kind in rule.notify) additions else emptyList()
    }

    fun feed(): List<News> = locked(emptyList()) { feed.filter { rules[it.courseId]?.hidden != true && permits(it) } }

    fun pending(courseId:Long):List<News> = locked(emptyList()) { feed.filter { it.courseId==courseId && rules[courseId]?.hidden == false && it.id in queue && !it.read } }
    fun acknowledge(ids:Set<String>)=settle(ids,false)
    fun markRead(ids:Set<String>)=settle(ids,true)
    private fun settle(ids:Set<String>,read:Boolean) = locked(Unit) {
        var changed = false
        for ((i, item) in feed.withIndex()) {
            if (item.id !in ids || !permits(item)) continue
            if(queue.remove(item.id))changed=true
            if(read && !item.read){ feed[i]=item.copy(read=true);changed=true }
        }
        if (changed) save(this)
    }

    /** Logout retires all existing instances for this file, including pending writers. */
    fun clear(): Unit = synchronized(generations) {
        if (generations[file] !== generation) return@synchronized
        generations.remove(file)
        try { Files.deleteIfExists(file.toPath()) } finally { Files.deleteIfExists(temp.toPath()) }
    }

    private fun load(): State {
        if (Files.notExists(file.toPath())) return State()
        if (file.length() !in 32L..MAX_BYTES.toLong()) return State(writable = false)
        val bytes = file.readBytes()
        val plain = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
            cipher.doFinal(bytes, 12, bytes.size - 12)
        } catch (_: GeneralSecurityException) { return State(writable = false) }
        val state = State()
        DataInputStream(plain.inputStream()).use { input ->
            with(input) {
                val version=readInt()
                if (version !in 1..VERSION) throw IOException("Unsupported watch snapshot")
                repeat(readInt()) {
                    val id = readLong()
                    val hidden = readBoolean()
                    val follow = readKinds()
                    val alerts=readKinds() intersect follow
                    val sections=if(version>=2) List(readInt().also {require(it in 0..100000)}) { readUTF() }.toSet() else emptySet()
                    val auto = version >= 3 && readBoolean()
                    val known = if (version >= 3) List(readInt().also { require(it in 0..100000) }) { readUTF() }.toSet() else emptySet()
                    state.rules[id] = WatchRule(hidden, follow, alerts, sections, auto, known)
                }
                repeat(readInt()) {
                    val scope = Scope(readLong(), WatchKind.valueOf(readUTF()))
                    val history = mutableSetOf<String>()
                    repeat(readInt()) { history.add(readUTF()) }
                    if (version < 3 && scope.kind == WatchKind.MATERIAL && history.isNotEmpty()) history.add("legacy-material")
                    state.seen[scope] = history
                }
                repeat(readInt()) {
                    val item = News(readUTF(), readLong(), WatchKind.valueOf(readUTF()), readText(),
                        if (readBoolean()) readText() else null, readLong(), readBoolean())
                    if (version >= 2 && readBoolean()) state.queue.add(item.id)
                    state.feed += if (version >= 3 && readBoolean()) item.copy(fileUpdated=true) else item
                }
                if (version >= 4) repeat(readInt().also { require(it in 0..100000) }) {
                    state.favorites.add(readUTF().also { require(it.length in 1..160) })
                }
                if (version >= 5) repeat(readInt().also { require(it in 0..100000) }) {
                    val source = Scope(readLong(), WatchKind.valueOf(readUTF()))
                    val history = state.seen[source]
                    val modules = if (source.kind == WatchKind.FORUM)
                        history.orEmpty().filter { it.startsWith(BLOCKED_MODULE) } else emptyList()
                    if (modules.isEmpty()) state.denied.add(source)
                    for (marker in modules) {
                        val module = marker.removePrefix(BLOCKED_MODULE).toLong().also { require(it > 0) }
                        state.denied.add(source.copy(module = module))
                        history?.remove(marker)
                    }
                }
                if (available() != 0) throw IOException("Invalid watch snapshot")
            }
        }
        return state
    }

    private fun DataInputStream.readKinds() = List(readInt()) { WatchKind.valueOf(readUTF()) }.toSet()
    private fun DataOutputStream.writeKinds(kinds: Set<WatchKind>) {
        writeInt(kinds.size)
        kinds.forEach { writeUTF(it.name) }
    }
    private fun DataInputStream.readText(): String {
        val size = readInt()
        if (size !in 0..available()) throw IOException("Invalid watch field")
        return ByteArray(size).also { readFully(it) }.decodeToString()
    }
    private fun DataOutputStream.writeText(text: String) {
        val bytes = text.toByteArray()
        writeInt(bytes.size)
        write(bytes)
    }

    private fun save(state: State) {
        state.requireWritable()
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { output ->
            with(output) {
                writeInt(VERSION)
                writeInt(state.rules.size)
                for ((id, rule) in state.rules) {
                    writeLong(id)
                    writeBoolean(rule.hidden)
                    writeKinds(rule.follow)
                    writeKinds(rule.notify)
                    writeInt(rule.sections.size);rule.sections.forEach {writeUTF(it)}
                    writeBoolean(rule.includeNewTopics)
                    writeInt(rule.knownSections.size);rule.knownSections.forEach {writeUTF(it)}
                }
                // Preserve the v5 course-wide veto for older readers. Like REBASE,
                // scoped markers live only in the encrypted history, never in titles.
                val vetoes = state.denied.groupBy { it.copy(module = null) }
                val histories = state.seen.toMutableMap()
                for ((source, scopes) in vetoes) if (source.kind == WatchKind.FORUM && source !in scopes) {
                    val history = histories[source]?.toMutableSet() ?: mutableSetOf(REBASE)
                    scopes.mapTo(history) { BLOCKED_MODULE + requireNotNull(it.module) }
                    histories[source] = history
                }
                writeInt(histories.size)
                for ((scope, history) in histories) {
                    writeLong(scope.courseId)
                    writeUTF(scope.kind.name)
                    writeInt(history.size)
                    history.forEach { writeUTF(it) }
                }
                writeInt(state.feed.size)
                for (item in state.feed) {
                    writeUTF(item.id)
                    writeLong(item.courseId)
                    writeUTF(item.kind.name)
                    writeText(item.title)
                    writeBoolean(item.entryId != null)
                    item.entryId?.let { writeText(it) }
                    writeLong(item.time)
                    writeBoolean(item.read);writeBoolean(item.id in state.queue);writeBoolean(item.fileUpdated)
                }
                writeInt(state.favorites.size)
                state.favorites.forEach { writeUTF(it) }
                writeInt(vetoes.size)
                vetoes.keys.forEach { writeLong(it.courseId); writeUTF(it.kind.name) }
            }
        }
        if (buffer.size() > MAX_BYTES - 28) throw IOException("Watch snapshot full")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        val sealed = cipher.doFinal(buffer.toByteArray())
        Files.createDirectories(file.toPath().parent)
        try {
            temp.outputStream().use {
                it.write(cipher.iv)
                it.write(sealed)
                it.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { temp.delete() }
    }
}
