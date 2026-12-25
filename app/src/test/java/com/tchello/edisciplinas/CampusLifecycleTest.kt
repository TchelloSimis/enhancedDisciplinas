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

    private class Gate {
        val entered = CompletableDeferred<Unit>()
        private val latch = CountDownLatch(1)
        fun hold() {
            entered.complete(Unit)
            check(latch.await(10, TimeUnit.SECONDS))
        }
        fun release() = latch.countDown()
    }

    private class Wire(url: URL, private val respond: (String, String) -> String) : HttpsURLConnection(url) {
        val out = ByteArrayOutputStream()
        private lateinit var body: String
        override fun getOutputStream() = out
        override fun getResponseCode(): Int {
            val form = out.toString("UTF-8")
            body = respond(form.substringAfter("wsfunction=").substringBefore('&'), form)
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
        override val main = scope.coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
        override val cache = directory.newFolder()
        override val files = directory.newFolder()
        override val checks = CourseChecks()
        override val app: android.app.Application get() = error("No Android services")
        @Volatile var saved: String? = token
        @Volatile var user = 10L
        @Volatile var courses = """[{"id":7,"fullname":"Turma","shortname":"MAT"}]"""
        @Volatile var contents = catalog
        @Volatile var rules = config
        @Volatile var grades = """{"usergrades":[{"courseid":7,"userid":10,"gradeitems":[]}]}"""
        @Volatile var status = fresh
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
                ENROL -> courses
                "core_course_get_contents" -> if ("&courseid=8" in form) "[]" else contents.also { contentGate?.hold() }
                "mod_assign_get_assignments" -> rules.also { rulesGate?.hold() }
                "mod_assign_get_submission_status" -> status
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
