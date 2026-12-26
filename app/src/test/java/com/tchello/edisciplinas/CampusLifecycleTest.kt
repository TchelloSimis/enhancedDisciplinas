package com.tchello.edisciplinas

import com.tchello.edisciplinas.WatchKind.*
import com.tchello.edisciplinas.moodle.*
import com.tchello.edisciplinas.ui.WatchEdit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.security.cert.Certificate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import java.util.concurrent.ConcurrentLinkedQueue

class CampusLifecycleTest {
    @get:Rule val directory = TemporaryFolder()
    private val course = Course(7, "Turma", "MAT")
    private val token = "fixture"
    private val item = "usp:7:8"
    private val topics = setOf("7:1", "7:2")
    private val rule = WatchRule(false, setOf(MATERIAL), setOf(MATERIAL), setOf("7:1"), false, topics)
    private val catalog = """[{"id":1,"name":"A","modules":[{"id":8,"instance":9,"name":"Tarefa","modname":"assign","uservisible":1,"visibleoncoursepage":1}]},{"id":2,"name":"B","modules":[]}]"""
    private val omitted = catalog.replace("visibleoncoursepage\":1", "visibleoncoursepage\":0")
    private val config = """{"warnings":[],"courses":[{"id":7,"assignments":[{"id":9,"course":7,"cmid":8,"name":"Relatório","timemodified":12,"duedate":0,"nosubmissions":0,"submissiondrafts":1,"teamsubmission":0,"requiresubmissionstatement":0,"timelimit":0,"configs":[{"subtype":"assignsubmission","plugin":"file","name":"enabled","value":"1"},{"subtype":"assignsubmission","plugin":"file","name":"maxfilesubmissions","value":"1"},{"subtype":"assignsubmission","plugin":"file","name":"maxsubmissionsizebytes","value":"1048576"},{"subtype":"assignsubmission","plugin":"file","name":"filetypeslist","value":".txt,.pdf"},{"subtype":"assignsubmission","plugin":"onlinetext","name":"enabled","value":"1"},{"subtype":"assignsubmission","plugin":"onlinetext","name":"wordlimitenabled","value":"0"}]}]}]}"""
    private val fresh = """{"warnings":[],"lastattempt":{"submissionsenabled":true,"locked":false,"graded":false,"canedit":true,"caneditowner":true,"cansubmit":false,"extensionduedate":0,"timelimit":0}}"""

    private fun page(name: String) = """{"discussions":[{"discussion":1,"name":"$name","timemodified":12,"numreplies":1}]}"""
    private fun forums(vararg modules: Int): String {
        val rows = modules.joinToString { """{"id":$it,"name":"Fórum","modname":"forum","uservisible":1,"visibleoncoursepage":1}""" }
        return """[{"id":1,"name":"A","modules":[$rows]}]"""
    }
    private val forumRule = WatchRule(follow = setOf(FORUM), notify = setOf(FORUM))

    private class Gate {
        val entered = CompletableDeferred<Unit>()
        private val latch = CountDownLatch(1)
        fun hold() {
            entered.complete(Unit)
            check(latch.await(10, TimeUnit.SECONDS))
        }
        fun release() = latch.countDown()
    }

    private class HeldMain(private val main: CoroutineDispatcher) : CoroutineDispatcher() {
        @Volatile var paused = false
        val waiting = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (paused) waiting.add(block) else main.dispatch(context, block)
        }
        fun resume() {
            paused = false
            while (true) (waiting.poll() ?: break).run()
        }
    }

    private class Wire(url: URL, private val respond: (String, String) -> String) : HttpsURLConnection(url) {
        val out = ByteArrayOutputStream()
        private lateinit var body: String
        override fun getOutputStream() = out
        override fun getResponseCode(): Int {
            val form = out.toString("UTF-8")
            body = respond(if (url.path.endsWith("/upload.php")) "upload" else
                form.substringAfter("wsfunction=").substringBefore('&'), form)
            if (body == "timeout") throw SocketTimeoutException()
            return body.toIntOrNull() ?: 200
        }
        override fun getInputStream() = body.byteInputStream()
        override fun getCipherSuite() = "fixture"
        override fun getServerCertificates() = emptyArray<Certificate>()
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    // Only platform boundaries are replaced: real parser, model, index, encrypted store and scanner.
    private inner class Fixture(scope: CoroutineScope) : CampusIo {
        override var main = scope.coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
        override val cache = directory.newFolder()
        override val files = directory.newFolder()
        override val checks = CourseChecks()
        override val app: android.app.Application get() = error("No Android services")
        @Volatile var saved: String? = token
        @Volatile var user = 10L
        @Volatile var courses = """[{"id":7,"fullname":"Turma","shortname":"MAT"}]"""
        @Volatile var contents = catalog
        @Volatile var otherContents = "[]"
        @Volatile var rules = config
        @Volatile var grades = """{"usergrades":[{"courseid":7,"userid":10,"gradeitems":[]}]}"""
        @Volatile var status = fresh
        @Volatile var enrollmentGate: Gate? = null
        @Volatile var statusGate: Gate? = null
        @Volatile var discussionsGate: Gate? = null
        @Volatile var forumDirectory = """[{"course":7,"cmid":42,"id":8},{"course":7,"cmid":43,"id":42}]"""
        @Volatile var forumA = page("A")
        @Volatile var forumB = page("B")
        val forumIds = CopyOnWriteArrayList<Long>()
        @Volatile var siteGate: Gate? = null
        @Volatile var cacheGate: Gate? = null
        @Volatile var contentGate: Gate? = null
        @Volatile var rulesGate: Gate? = null
        @Volatile var tokenGate: Gate? = null
        @Volatile var failRead = false
        @Volatile var enabled = false
        val calls = CopyOnWriteArrayList<String>()
        val posted = CopyOnWriteArrayList<News>()
        val cancelled = CopyOnWriteArrayList<Long>()
        override val api = MoodleClient { url -> Wire(url) { method, form ->
            calls.add(method)
            when (method) {
                "core_webservice_get_site_info" -> { siteGate?.hold(); """{"userid":$user}""" }
                ENROL -> courses.also {
                    val gate = enrollmentGate
                    // A transport may still return a refusal after cancellation.
                    try { gate?.hold() } catch (_: InterruptedException) { gate?.hold() }
                }
                "core_course_get_contents" -> if ("&courseid=8" in form) otherContents else contents.also { contentGate?.hold() }
                "mod_assign_get_assignments" -> rules.also { rulesGate?.hold() }
                "mod_assign_get_submission_status" -> status.also { statusGate?.hold() }
                "mod_forum_get_forums_by_courses" -> forumDirectory
                "mod_forum_get_forum_discussions" -> {
                    val id = form.substringAfter("&forumid=").substringBefore('&').toLong()
                    forumIds.add(id)
                    when (id) {
                        8L -> forumA.also { discussionsGate?.hold() }
                        42L -> forumB
                        else -> error("Unexpected forum")
                    }
                }
                "mod_forum_get_discussion_posts" -> """{"courseid":7,"forumid":8,"posts":[{"id":701,"discussionid":1,"parentid":null,"message":"conteúdo da conversa"}]}"""
                "upload" -> """[{"component":"user","userid":10,"filearea":"draft","filepath":"/","filename":"a.txt","filesize":3,"itemid":51}]"""
                "mod_assign_save_submission", "mod_assign_submit_for_grading" -> "[]"
                "gradereport_user_get_grade_items" -> grades
                else -> error("Unexpected request")
            }
        } }
        override fun readToken() = saved.also { tokenGate?.hold() }
        override fun saveToken(token: String) { saved = token }
        override fun clearToken() { saved = null }
        override fun clearWeb(done: (Boolean) -> Unit) = done(true)
        override fun elapsed() = 1000000L
        override fun schedule(rules: Map<Long, WatchRule>) = true
        override fun stop() = true
        override fun cancel(id: Long) { cancelled.add(id) }
        override fun allowed() = enabled
        override fun post(id: Long, items: List<News>): Boolean {
            if (!enabled) return false
            posted.addAll(items)
            return true
        }
        override fun record(stamp: Long, ok: Boolean) = Unit
        override fun posted(stamp: Long) = Unit
        override fun cached(index: FastIndex): Enrollment? = index.enrollment().also { cacheGate?.hold() }
        override fun preferences(db: WatchStore): WatchStore.Preferences {
            if (failRead) { failRead = false; throw IOException() }
            return db.preferences()
        }
        val campus = Campus(this, scope, {}, {})
        fun db() = WatchStore(File(files, "tracking08"), token, 10)
        fun seed() {
            val index = FastIndex(File(cache, "courses07"), token)
            index.saveEnrollment(Enrollment(10, listOf(course)))
            index.saveCourse(10, course, projectCourse(7, "MAT · Turma", parseSections(catalog)))
            db().toggleFavorite(item)
        }
        fun queue(id: Long = 7): News {
            val db = db()
            db.set(id, if (id == 7L) rule else WatchRule(false, setOf(MATERIAL), setOf(MATERIAL)))
            val a = Signal(MATERIAL, "key", "Lista", "first", "usp:$id:2", "$id:1", fileStamp = "1")
            db.observe(id, MATERIAL, listOf(a))
            return db.observe(id, MATERIAL, listOf(a.copy(fileStamp = "2"))).single()
        }
        suspend fun settle() = await { !campus.restoring && !campus.syncing && !campus.writingRule &&
            !campus.checkingNow && !campus.closing }
    }

    private suspend fun await(done: () -> Boolean) = withTimeout(10000) { while (!done()) yield() }
    private fun scenario(block: suspend Fixture.() -> Unit) = runBlocking {
        val life = Job(coroutineContext[Job])
        try { withTimeout(15000) { Fixture(CoroutineScope(coroutineContext + life)).block() } }
        finally { life.cancelAndJoin() }
    }

    @Test fun mismatchStopsBeforeEnrolEvenIfCacheFinishesLast() {
        for (cacheLast in listOf(true, false)) scenario {
            seed(); user = 11; courses = "timeout"
            val gate = Gate()
            if (cacheLast) cacheGate = gate else siteGate = gate
            try {
                campus.restore(); gate.entered.await()
                if (cacheLast) {
                    await { checks.owner == 11L }
                    assertFalse(campus.connected)
                } else {
                    await { item in campus.catalog.ids }
                    assertTrue(item in campus.favorites)
                }
            } finally { gate.release() }
            settle()
            assertEquals(listOf("core_webservice_get_site_info"), calls.toList())
            assertFalse(campus.active || campus.connected)
            assertTrue(campus.catalog.ids.isEmpty() && campus.favorites.isEmpty())
            assertNull(saved)
        }
    }

    @Test fun cancelBeforeCacheReturnsCannotMaskAnAlreadyIdentifiedMismatch() = scenario {
        seed(); user = 11
        val gate = Gate(); cacheGate = gate
        try {
            campus.restore(); gate.entered.await(); await { checks.owner == 11L }
            assertTrue(campus.cancellable)
            campus.cancelConnection()
            assertFalse(campus.syncing)
        } finally { gate.release() }
        await { saved == null && !campus.closing }
        assertFalse(campus.connected || campus.active)
        assertFalse(ENROL in calls)
    }

    @Test fun sameOwnerTimeoutKeepsAdoptedStateButAnotherOwnerInvalidates() = scenario {
        seed(); courses = "timeout"; campus.restore(); settle()
        assertTrue(campus.connected && item in campus.favorites && item in campus.catalog.ids)
        assertNotNull(campus.error)
        user = 11; campus.refresh(); settle()
        assertEquals(1, calls.count { it == ENROL })
        assertFalse(campus.connected)
        assertNull(saved)
    }

    @Test fun jobRefusalNeverPostsOrAcknowledgesAndTimeoutDoesNotReopenDeniedCourse() = scenario {
        val pending = queue(); val other = queue(8)
        contents = "403"; enabled = true
        assertFalse(checks.background(this, checks.stamp))
        assertTrue(posted.isEmpty()); assertEquals(listOf(pending), db().pending(7))
        assertEquals(listOf(other), db().feed()); assertTrue(7L in cancelled)
        contents = "timeout"
        assertFalse(checks.background(this, checks.stamp))
        assertEquals(listOf(other), db().preferences().feed)
        assertEquals(listOf(pending), db().pending(7)); assertTrue(posted.isEmpty())
        contents = catalog
        assertTrue(checks.background(this, checks.stamp))
        assertEquals(listOf(pending), posted.toList()); assertTrue(db().pending(7).isEmpty())
        assertEquals(listOf(other), db().pending(8))
    }

    @Test fun timeoutDoesNotReleasePendingOrPreventAnotherEnrolledCourseFromPosting() = scenario {
        val one = queue(); val two = queue(8)
        courses = courses.dropLast(1) + """,{"id":8,"fullname":"Outra","shortname":"MAT"}]"""
        contents = "timeout"; enabled = true
        assertFalse(checks.background(this, checks.stamp))
        assertEquals(listOf(two), posted.toList())
        assertEquals(listOf(one), db().pending(7)); assertTrue(db().pending(8).isEmpty())
        assertTrue(db().feed().contains(one))
    }

    @Test fun gradeRefusalDoesNotAcknowledgeOrHideMaterialAndSurvivesRestart() = scenario {
        val material = queue()
        val db = db()
        db.set(7, rule.copy(follow = rule.follow + GRADE, notify = rule.notify + GRADE))
        db.observe(7, GRADE, emptyList())
        val grade = db.observe(7, GRADE, listOf(Signal(GRADE, "a", "Nota", "1"))).single()
        grades = "403"; enabled = true
        assertFalse(checks.background(this, checks.stamp))
        assertTrue(posted.isEmpty())
        assertEquals(listOf(grade, material), db.pending(7))
        assertEquals(listOf(material), db.feed())
        // Copy only the committed encrypted snapshot to exercise a new in-memory generation.
        val cold = directory.newFolder()
        val snapshot = File(files, "tracking08").listFiles()!!.single()
        snapshot.copyTo(File(cold, snapshot.name))
        assertEquals(listOf(material), WatchStore(cold, token, 10).preferences().feed)
        assertTrue(WatchStore(cold, token, 11).preferences().feed.isEmpty())
        grades = "timeout"
        assertFalse(checks.background(this, checks.stamp))
        assertTrue(posted.isEmpty()); assertEquals(listOf(material), db.feed())
    }

    @Test fun directGradeRefusalAlsoHidesNewsOnResume() = scenario {
        val db = db(); db.set(7, WatchRule(false, setOf(GRADE), setOf(GRADE)))
        db.observe(7, GRADE, emptyList())
        val news = db.observe(7, GRADE, listOf(Signal(GRADE, "grade", "Nota", "1")))
        campus.restore(); settle(); assertEquals(news, campus.updates)
        grades = "403"
        try { campus.grades(7); fail("Expected refusal") }
        catch (e: MoodleException) { assertEquals(MoodleException.Reason.PERMISSION, e.reason) }
        assertTrue(campus.updates.isEmpty() && db.feed().isEmpty())
        campus.markNews(news.mapTo(mutableSetOf()) { it.id })
        grades = "timeout"; campus.refresh(); settle()
        assertTrue(campus.connected && campus.updates.isEmpty())
        assertEquals(news, db.pending(7))
    }

    @Test fun jobAuthenticationFailureInvalidatesInsteadOfPosting() = scenario {
        val pending = queue(); contents = "401"; enabled = true
        assertFalse(checks.background(this, checks.stamp))
        assertNull(saved); assertTrue(posted.isEmpty())
        assertEquals(listOf(pending), db().pending(7))
    }

    @Test fun refusalAfterQueueReadButBeforeDispatchVetoesTheRealEmitter() = scenario {
        val pending = queue(); campus.restore(); settle()
        val gate = Gate(); tokenGate = gate; enabled = true
        val io = this
        coroutineScope {
            val ready = async(Dispatchers.IO) { checks.scan(io, token, 10, db(), 7, null, true, checks.stamp) }
            try {
                gate.entered.await(); tokenGate = null; contents = "403"
                campus.refresh(); settle(); assertTrue(campus.updates.isEmpty())
            } finally { gate.release() }
            assertFalse(ready.await())
        }
        assertTrue(posted.isEmpty()); assertEquals(listOf(pending), db().pending(7))
    }

    @Test fun foregroundAndResumeCannotRestoreDeniedNewsOrAcceptAnOlderRead() = scenario {
        val pending = queue(); campus.restore(); settle()
        assertEquals(listOf(pending), campus.updates)
        val gate = Gate(); contentGate = gate
        try {
            campus.refresh(); gate.entered.await()
            contentGate = null; contents = "403"; enabled = true
            assertFalse(withContext(Dispatchers.IO) { checks.background(this@scenario, checks.stamp) })
            assertTrue(campus.updates.isEmpty())
        } finally { gate.release() }
        settle(); campus.reloadNews(); campus.refresh(); settle()
        assertTrue(campus.updates.isEmpty() && campus.catalog.ids.isEmpty() && posted.isEmpty())
        assertEquals(listOf(pending), db().pending(7))
        contents = "timeout"; campus.refresh(); settle()
        assertTrue(campus.updates.isEmpty())
        contents = catalog; campus.refresh(); settle()
        assertEquals(listOf(pending), campus.updates)
        assertEquals(listOf(pending), posted.toList())
        contents = "401"; campus.refresh(); settle()
        assertFalse(campus.connected); assertNull(saved)
    }

    @Test fun omittedDeniedForumCannotBeReleasedByAnotherModule() = scenario {
        val db = db()
        db.set(7, forumRule); contents = forums(42, 43)
        campus.restore(); settle()
        assertEquals(listOf(8L, 42L), forumIds.toList())
        forumA = page("notícia A"); campus.refresh(); settle()
        val a = db.pending(7).single()
        assertEquals("usp:7:42", a.entryId); assertEquals(listOf(a), campus.updates)
        forumA = "403"; enabled = true
        assertFalse(withContext(Dispatchers.IO) { checks.background(this@scenario, checks.stamp) })
        assertTrue(campus.updates.isEmpty()); assertEquals(listOf(a), db.pending(7))
        forumIds.clear(); contents = forums(43); forumB = page("notícia B")
        campus.reloadNews(); campus.refresh(); settle()
        assertEquals(listOf(42L), forumIds.toList())
        assertEquals(listOf("notícia B"), posted.map { it.title })
        assertEquals(posted.toList(), campus.updates); assertEquals(campus.updates, db.feed())
        val cold = directory.newFolder()
        val snapshot = File(files, "tracking08").listFiles()!!.single()
        snapshot.copyTo(File(cold, snapshot.name))
        val reopened = WatchStore(cold, token, 10)
        assertEquals(campus.updates, reopened.preferences().feed)
        assertFalse(reopened.validate(7, FORUM, reopened.revision(7, FORUM, 43), 42))
        assertFalse(reopened.validate(7, FORUM, reopened.revision(8, FORUM, 42), 42))
        assertFalse(reopened.validate(7, FORUM, WatchStore(cold, token, 11).revision(7, FORUM, 42), 42))
        for (store in listOf(db, reopened)) {
            assertEquals(listOf(a), store.pending(7))
            store.markRead(setOf(a.id)); store.acknowledge(setOf(a.id))
            assertEquals(listOf(a), store.pending(7))
            assertFalse(store.deliver(7, forumRule, listOf(a)) { fail("A não revalidado"); true })
        }
        contents = forums(42); forumA = "timeout"; campus.refresh(); settle()
        assertEquals(listOf(a), db.pending(7)); assertFalse(a in campus.updates)
        forumA = page("notícia A"); campus.refresh(); settle()
        assertEquals(a, posted.last()); assertEquals(2, posted.size)
        assertTrue(db.pending(7).isEmpty()); assertTrue(a in campus.updates)
    }

    @Test fun directForumRefusalBeatsOlderScanAndDirectoryRecoveryStillNeedsEachModule() = scenario {
        val db = db(); db.set(7, forumRule); contents = forums(42, 43)
        campus.restore(); settle()
        forumA = page("A2"); forumB = page("B2"); campus.refresh(); settle()
        val a = db.pending(7).single { it.title == "A2" }
        val b = db.pending(7).single { it.title == "B2" }
        val entry = campus.catalog.entries.single { it.moduleId == 42L }
        val gate = Gate(); discussionsGate = gate; enabled = true
        coroutineScope {
            val old = async(Dispatchers.IO) { checks.background(this@scenario, checks.stamp) }
            try {
                gate.entered.await(); discussionsGate = null; forumA = "403"
                val reader = campus.forumReading(entry)
                try { reader.load(campus, false, null); fail("Expected refusal") }
                catch (e: MoodleException) { assertEquals(403, e.httpStatus) }
                assertTrue(reader.revoked); assertEquals(listOf(b), campus.updates)
            } finally { gate.release() }
            assertFalse(old.await())
        }
        assertTrue(posted.isEmpty()); assertEquals(listOf(b), db.feed())
        val directory = forumDirectory
        forumDirectory = "403"; campus.refresh(); settle()
        assertTrue(campus.updates.isEmpty()); assertEquals(setOf(a, b), db.pending(7).toSet())
        forumDirectory = directory; contents = forums(43); campus.refresh(); settle()
        assertEquals(listOf(b), posted.toList()); assertEquals(listOf(b), campus.updates)
        assertEquals(listOf(a), db.pending(7))
    }

    @Test fun directDirectoryRefusalSuspendsPendingSiblingUntilItsOwnScan() = scenario {
        val db = db(); db.set(7, forumRule); contents = forums(42, 43)
        campus.restore(); settle()
        forumA = page("A2"); forumB = page("B2"); campus.refresh(); settle()
        val a = db.pending(7).single { it.title == "A2" }
        val b = db.pending(7).single { it.title == "B2" }
        val entry = campus.catalog.entries.single { it.moduleId == 43L }
        val directory = forumDirectory
        forumDirectory = "403"; forumIds.clear()
        val reader = campus.forumReading(entry)
        try { reader.load(campus, false, null); fail("Expected directory refusal") }
        catch (e: MoodleException) { assertEquals(403, e.httpStatus) }
        assertTrue(reader.revoked); assertTrue(forumIds.isEmpty())
        assertTrue(campus.updates.isEmpty()); assertTrue(db.feed().isEmpty())
        assertFalse(db.permits(7, FORUM)); assertTrue(db.permits(8, FORUM)); assertTrue(db.permits(7))
        assertEquals(setOf(a, b), db.pending(7).toSet())
        forumDirectory = directory; contents = forums(43); enabled = true
        campus.refresh(); settle()
        assertEquals(listOf(42L), forumIds.toList()); assertEquals(listOf(b), posted.toList())
        assertEquals(listOf(b), campus.updates); assertEquals(listOf(a), db.pending(7))
        contents = forums(42); campus.refresh(); settle()
        assertEquals(listOf(b, a), posted.toList()); assertTrue(db.pending(7).isEmpty())
    }

    @Test fun periodicRefusalRetiresOpenConversationAndAttachmentButNotOnTimeout() = scenario {
        db().set(7, forumRule); contents = forums(42)
        campus.restore(); settle()
        val entry = campus.catalog.entries.single()
        val reader = campus.forumReading(entry)
        reader.load(campus, false, null)
        reader.query = "A"; reader.select(requireNotNull(reader.result).data.topics.single())
        reader.conversation(campus)
        val posts = requireNotNull(reader.posts)
        assertEquals("conteúdo da conversa", posts.single().message)
        campus.readAttachment(entry, "https://edisciplinas.usp.br/pluginfile.php/70/mod_forum/attachment/701/a.pdf", "A.pdf")
        assertNotNull(campus.reading)
        contents = forums(43); forumB = "403"
        assertFalse(withContext(Dispatchers.IO) { checks.background(this@scenario, checks.stamp) })
        assertFalse(reader.revoked); assertSame(posts, reader.posts); assertNotNull(campus.reading)
        contents = forums(42); forumA = "timeout"
        assertFalse(withContext(Dispatchers.IO) { checks.background(this@scenario, checks.stamp) })
        assertSame(reader, campus.forumReading(entry)); assertNotNull(reader.selected); assertNotNull(campus.reading)
        assertFalse(reader.revoked); assertSame(posts, reader.posts)
        forumA = "403"
        assertFalse(withContext(Dispatchers.IO) { checks.background(this@scenario, checks.stamp) })
        assertTrue(reader.revoked); assertNull(reader.posts)
        assertNull(reader.selected); assertNull(reader.result); assertEquals("", reader.query)
        assertNull(campus.reading)
        campus.reloadNews(); campus.checkNow(true); settle()
        assertTrue(campus.connected); assertSame(reader, campus.forumReading(entry))
        assertNull(campus.forumReading(entry).result)
        val before = calls.size
        reader.load(campus, false, null); reader.conversation(campus)
        campus.readAttachment(entry, "https://edisciplinas.usp.br/pluginfile.php/70/mod_forum/attachment/701/a.pdf", "A.pdf")
        assertNull(campus.reading); assertEquals(before, calls.size)
        campus.releaseDetail(entry); forumA = page("reaberto")
        val current = campus.forumReading(entry)
        current.load(campus, false, null)
        assertEquals("reaberto", current.result?.data?.topics?.single()?.moment?.title)
        assertNull(current.posts); assertNull(current.selected)
    }

    @Test fun refusalBeforeMainRetiresConfirmedTextAndFileEvenAfterCourseReopens() {
        for (attach in listOf(false, true)) for ((statusCode, reopen) in listOf(403 to false, 403 to true, 401 to false)) scenario {
            db().set(7, rule); campus.restore(); settle()
            val session = requireNotNull(campus.submissionSession(7, 8, 9))
            session.open(); await { !session.state.busy }; session.edit("trabalho")
            if (attach) {
                assertTrue(session.select()); session.picked { SubmissionUpload("a.txt", byteArrayOf(1, 2, 3)) }
                await { !session.state.busy }; assertNotNull(session.state.file)
            }
            session.review(); val input = requireNotNull(session.state.review)
            val gate = Gate(); statusGate = gate
            val held = HeldMain(main); main = held
            coroutineScope {
                session.send(input); gate.entered.await()
                held.paused = true; contents = statusCode.toString()
                val db = db()
                val refusal = async(Dispatchers.IO) {
                    try { checks.scan(this@scenario, token, 10, db, 7, null, true, checks.stamp); fail("Expected refusal") }
                    catch (e: MoodleException) { assertEquals(statusCode, e.httpStatus) }
                }
                try {
                    await { held.waiting.isNotEmpty() }
                    if (statusCode == 401) assertFalse(checks.active(checks.stamp)) else assertFalse(db.permits(7))
                    assertTrue(session.state.sending)
                    if (reopen) {
                        contents = catalog
                        withContext(Dispatchers.IO) {
                            checks.fetch(this@scenario, checks.stamp, token, db, 7, MATERIAL) { api.materials(token, 7) }
                        }
                        assertTrue(db.permits(7))
                    }
                    statusGate = null; gate.release()
                    // Both the refusal and the submission worker have returned to the held UI queue.
                    await { held.waiting.size >= 2 }
                    assertTrue(session.state.sending)
                    assertTrue(calls.toString(), calls.all { "_get_" in it })
                } finally { gate.release(); held.resume() }
                refusal.await()
            }
            assertFalse(session.state.dirty || session.state.sending)
            contents = catalog
            if (statusCode == 401) {
                settle(); assertFalse(campus.connected); assertNull(saved)
                saved = token; campus.restore(); await { campus.connected }
            } else campus.refresh()
            settle()
            val current = requireNotNull(campus.submissionSession(7, 8, 9))
            current.open(); await { !current.state.busy }; current.send(input); session.send(input)
            assertFalse(current.state.dirty || current.state.sending)
            assertTrue(calls.toString(), calls.all { "_get_" in it })
        }
    }

    @Test fun enrollmentDenialBeforeMainBlocksConfirmedWriteButTimeoutDoesNot() {
        for (response in listOf("401", "403", "timeout")) scenario {
            campus.restore(); settle()
            val session = requireNotNull(campus.submissionSession(7, 8, 9))
            session.open(); await { !session.state.busy }; session.edit("trabalho"); session.review()
            val input = requireNotNull(session.state.review)
            val enrollment = Gate(); enrollmentGate = enrollment; courses = response
            val preflight = Gate(); statusGate = preflight
            val held = HeldMain(main); main = held
            try {
                campus.refresh(); enrollment.entered.await()
                session.send(input); preflight.entered.await()
                held.paused = true; enrollment.release()
                await { held.waiting.isNotEmpty() }
                statusGate = null; preflight.release()
                await { held.waiting.size >= 2 }
                assertTrue(campus.connected && session.state.sending)
                val writes = calls.filterNot { "_get_" in it }
                if (response == "timeout") assertEquals(listOf("mod_assign_save_submission"), writes)
                else assertTrue(writes.toString(), writes.isEmpty())
                assertEquals(response == "timeout", checks.active(checks.stamp))
            } finally { enrollment.release(); preflight.release(); held.resume() }
            settle()
            if (response == "timeout") assertTrue(campus.connected)
            else { assertFalse(campus.connected); assertNull(saved); assertFalse(session.state.dirty) }
        }
    }

    @Test fun lateEnrollmentRefusalCannotFenceRestoredSessionWithSameToken() = scenario {
        campus.restore(); settle()
        val dispatcher = main
        val old = HeldMain(dispatcher); main = old
        val gate = Gate(); enrollmentGate = gate
        val roster = courses; courses = "401"
        try {
            campus.refresh(); gate.entered.await()
            old.paused = true
            campus.logout(); settle()
            main = dispatcher
            enrollmentGate = null; courses = roster; saved = token
            campus.restore(); await { campus.connected }; settle()
            val current = checks.stamp
            gate.release(); await { old.waiting.isNotEmpty() }
            assertTrue(checks.active(current))
            old.resume()
            assertTrue(checks.active(current) && campus.connected); assertEquals(token, saved)
            assertNotNull(campus.submissionSession(7, 8, 9))
        } finally { gate.release(); old.resume() }
    }

    @Test fun unrelatedCourseOrGradeRefusalDoesNotCancelAValidSubmission() = scenario {
        campus.restore(); settle()
        val session = requireNotNull(campus.submissionSession(7, 8, 9))
        session.open(); await { !session.state.busy }; session.edit("texto")
        assertTrue(session.select()); session.picked { SubmissionUpload("a.txt", byteArrayOf(1, 2, 3)) }
        await { !session.state.busy }; session.review()
        val gate = Gate(); statusGate = gate
        try {
            session.send(requireNotNull(session.state.review)); gate.entered.await()
            grades = "403"; otherContents = "403"
            try { campus.grades(7); fail("Expected refusal") }
            catch (e: MoodleException) { assertEquals(403, e.httpStatus) }
            try {
                withContext(Dispatchers.IO) {
                    checks.fetch(this@scenario, checks.stamp, token, db(), 8, MATERIAL) { api.materials(token, 8) }
                }
                fail("Expected refusal")
            } catch (e: MoodleException) { assertEquals(403, e.httpStatus) }
            assertFalse(db().permits(8)); assertTrue(db().permits(7))
        } finally { statusGate = null; gate.release() }
        await { !session.state.busy }
        assertEquals(listOf("upload", "mod_assign_save_submission"), calls.filterNot { "_get_" in it })
        // A fresh but unchanged status is not a remote receipt.
        assertTrue(session.state.checkAgain && session.state.dirty)
    }

    @Test fun cachedDraftSurvivesOmissionWithPickerAndRejectsAnotherAssignmentAndRevocation() = scenario {
        seed(); contents = omitted
        val gate = Gate(); contentGate = gate
        val upload = SubmissionUpload("a.txt", byteArrayOf(1, 2, 3))
        campus.restore(); gate.entered.await()
        val session = requireNotNull(campus.submissionSession(7, 8, 9))
        try {
            session.open(); await { !session.state.busy }
            session.edit("trabalho"); assertTrue(session.select()); session.picked { upload }
            await { !session.state.busy }; assertSame(upload, session.state.file)
            assertTrue(session.select())
        } finally { gate.release() }
        settle(); campus.releaseDetail(projectCourse(7, "", parseSections(catalog)).single())
        assertTrue(campus.catalog.ids.isEmpty()); assertNull(campus.submissionSession(7, 8, 9))
        session.picked { error("Late picker") }; session.edit("outra"); session.review(); session.refresh()
        assertNull(session.state.review); assertFalse(session.state.selecting || session.state.busy)
        contents = catalog.replace("instance\":9", "instance\":19"); campus.refresh(); settle()
        assertNull(campus.submissionSession(7, 8, 9))
        assertFalse(requireNotNull(campus.submissionSession(7, 8, 19)).state.dirty)
        contents = catalog; campus.refresh(); settle()
        val restored = requireNotNull(campus.submissionSession(7, 8, 9))
        assertSame(session, restored); assertTrue(restored.state.checkAgain)
        restored.open(); await { !restored.state.busy }
        assertEquals("trabalho", restored.state.text); assertSame(upload, restored.state.file)
        restored.review(); val old = requireNotNull(restored.state.review)
        contents = "403"; campus.refresh(); settle(); restored.send(old)
        assertFalse(restored.state.dirty); assertNull(restored.state.review)
        contents = catalog; campus.refresh(); settle()
        assertFalse(requireNotNull(campus.submissionSession(7, 8, 9)).state.dirty)
        assertTrue(calls.all { "_get_" in it })
    }

    @Test fun disappearingDuringPreflightCannotSendOrReplayOnReturn() = scenario {
        campus.restore(); settle()
        val session = requireNotNull(campus.submissionSession(7, 8, 9))
        session.open(); await { !session.state.busy }
        session.edit("texto"); session.review()
        val pending = requireNotNull(session.state.review)
        val gate = Gate(); rulesGate = gate
        try {
            session.send(pending); gate.entered.await()
            contents = omitted; campus.refresh(); settle()
            assertNull(session.state.review); assertTrue(session.state.checkAgain && session.state.dirty)
        } finally { gate.release() }
        contents = catalog; campus.refresh(); settle()
        session.open(); await { !session.state.busy }
        session.send(pending)
        assertFalse(session.state.sending); assertEquals("texto", session.state.text)
        assertTrue(calls.all { "_get_" in it })
    }

    @Test fun alreadyChosenFileFinishesLocallyWhileOmittedAndCannotSnapBackAfterDenial() = scenario {
        campus.restore(); settle()
        val old = requireNotNull(campus.submissionSession(7, 8, 9))
        old.open(); await { !old.state.busy }
        val gate = Gate()
        val file = SubmissionUpload("one.txt", byteArrayOf(1))
        try {
            assertTrue(old.select()); old.picked { gate.hold(); file }; gate.entered.await()
            contents = omitted; campus.refresh(); settle()
            campus.releaseDetail(projectCourse(7, "", parseSections(catalog)).single())
            assertNull(campus.submissionSession(7, 8, 9))
        } finally { gate.release() }
        await { !old.state.busy }
        contents = catalog; campus.refresh(); settle()
        val restored = requireNotNull(campus.submissionSession(7, 8, 9))
        assertSame(file, restored.state.file)
        restored.open(); await { !restored.state.busy }
        val second = Gate()
        try {
            restored.removeFile(); assertTrue(restored.select())
            restored.picked { second.hold(); file }; second.entered.await()
            contents = "403"; campus.refresh(); settle()
        } finally { second.release() }
        assertFalse(restored.state.dirty)
        assertTrue(calls.all { "_get_" in it })
    }

    @Test fun taskDenialAndLogoutRetireWorkButTimeoutDoesNot() = scenario {
        campus.restore(); settle()
        val session = requireNotNull(campus.submissionSession(7, 8, 9))
        session.open(); await { !session.state.busy }; session.edit("trabalho")
        // A rules capability is not proof of lost access to the actual submission.
        rules = "403"; session.refresh(); await { !session.state.busy }
        assertTrue(session.state.recoverable); assertNull(session.state.view?.action)
        rules = config
        status = "timeout"; session.refresh(); await { !session.state.busy }
        assertTrue(session.state.dirty && session.state.checkAgain)
        status = "403"; session.refresh(); await { !session.state.busy }
        assertFalse(session.state.dirty); assertNull(session.state.view)
        status = fresh; session.refresh(); await { !session.state.busy }
        session.edit("novo"); assertTrue(session.state.dirty)
        campus.logout(); settle(); session.edit("tardio")
        assertFalse(session.state.dirty); assertFalse(campus.connected)
        assertTrue(calls.all { "_get_" in it })
    }

    @Test fun failedInitialReadCannotInvertBookmarkOrReplaceSubscription() = scenario {
        seed(); val pending = queue(); failRead = true
        campus.restore(); settle()
        assertFalse(campus.preferencesReady)
        campus.toggle(item, true); campus.configure(7, WatchRule(follow = setOf(GRADE)))
        assertFalse(campus.writingRule)
        assertEquals(rule, db().rules()[7L]); assertEquals(setOf(item), db().favorites())
        campus.retryPreferences(); settle()
        assertTrue(campus.preferencesReady); assertEquals(setOf(item), campus.favorites)
        assertEquals(rule, campus.watchRules[7L]); assertEquals(listOf(pending), campus.updates)
        campus.toggle(item, true); campus.toggle(item, true)
        val next = rule.copy(follow = rule.follow + GRADE, notify = rule.notify + GRADE)
        campus.configure(7, next); settle()
        assertEquals(setOf(item), db().favorites()); assertEquals(next, db().rules()[7L])
        assertEquals(listOf(pending), db().pending(7))
        campus.toggle(item, false); await { item !in campus.favorites }
        assertTrue(db().favorites().isEmpty())
    }

    @Test fun refreshRecoversAndStoreRefusesStaleEditorAndVisibility() = scenario {
        val pending = queue(); failRead = true; campus.restore(); settle()
        assertFalse(campus.preferencesReady); campus.refresh(); settle()
        assertTrue(campus.preferencesReady)
        val concurrent = rule.copy(follow = rule.follow + TASK)
        db().set(7, concurrent)
        campus.configure(7, rule.copy(follow = setOf(GRADE))); settle()
        assertEquals(7L to false, campus.ruleDrafts.receipt)
        assertEquals(concurrent, db().rules()[7L]); assertEquals(listOf(pending), db().pending(7))
        assertThrows(IOException::class.java) { db().visibility(7, true, rule) }
        assertEquals(concurrent, db().rules()[7L])
        campus.refresh(); settle()
        assertEquals(concurrent, campus.watchRules[7L]); assertEquals(listOf(pending), db().pending(7))
    }

    @Test fun startingWithOnlyGradeBellDoesNotLoseNewTopicWhileMuted() = scenario {
        val grade = WatchRule(follow = setOf(GRADE), notify = setOf(GRADE))
        db().set(7, grade); campus.restore(); settle()
        val chosen = WatchEdit(grade).alert(MATERIAL, true).choose(setOf("7:2"), false, topics)
        campus.ruleDrafts = campus.ruleDrafts.editAlert(7, chosen.alert(MATERIAL, false))
        val retained = campus.ruleDrafts.edits.getValue(7)
        assertEquals(grade, retained.notificationResult(topics, true))
        val restored = retained.alert(MATERIAL, true)
        campus.ruleDrafts = campus.ruleDrafts.editAlert(7, restored)
        campus.configure(7, requireNotNull(restored.notificationResult(topics, true))); settle()
        assertEquals(setOf("7:2"), db().rules().getValue(7).sections)
    }

    @Test fun editedTopicsAreStillCommittedAfterUnmuting() = scenario {
        queue(); campus.restore(); settle()
        val draft = WatchEdit(rule).choose(setOf("7:2"), true, topics).alert(MATERIAL, false)
        campus.ruleDrafts = campus.ruleDrafts.editAlert(7, draft)
        val restored = campus.ruleDrafts.edits.getValue(7).alert(MATERIAL, true)
        campus.ruleDrafts = campus.ruleDrafts.editAlert(7, restored)
        campus.configure(7, requireNotNull(restored.notificationResult(topics, true))); settle()
        assertEquals(rule.copy(sections = setOf("7:2"), includeNewTopics = true), db().rules()[7L])
        assertEquals(7L to true, campus.ruleDrafts.receipt)
    }

    @Test fun muteUnmuteReattachAndFailedSaveKeepEditedTopicsUntilReceipt() = scenario {
        queue(); db().set(8, WatchRule(hidden = true)); campus.restore(); settle()
        fun change(edit: WatchEdit) { campus.ruleDrafts = campus.ruleDrafts.editAlert(7, edit) }
        fun reattach() = campus.ruleDrafts.edits.getValue(7)
        change(WatchEdit(rule).choose(setOf("7:2"), false, topics))
        change(reattach().alert(MATERIAL, false))
        val muted = requireNotNull(reattach().notificationResult(topics, true))
        assertEquals(rule.copy(notify = emptySet()), muted)
        val file = File(files, "tracking08").listFiles()!!.single()
        assertTrue(File(file.path + ".tmp").mkdir())
        campus.configure(7, muted); settle()
        assertEquals(7L to false, campus.ruleDrafts.receipt)
        change(reattach().alert(MATERIAL, true))
        val edited = requireNotNull(reattach().notificationResult(topics, true))
        assertEquals(setOf("7:2"), edited.sections)
        change(reattach().alert(MATERIAL, false)); campus.configure(7, muted); settle()
        assertEquals(7L to true, campus.ruleDrafts.receipt); assertTrue(campus.ruleDrafts.edits.isEmpty())
        assertEquals(muted, db().rules()[7L]); assertEquals(WatchRule(hidden = true), db().rules()[8L])
    }
}
