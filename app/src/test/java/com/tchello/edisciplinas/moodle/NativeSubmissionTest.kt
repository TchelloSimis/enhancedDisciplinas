package com.tchello.edisciplinas.moodle

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.net.URLDecoder
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

class NativeSubmissionTest {
    private val t = SubmissionTarget(7, 8, 9, 10)
    private val config = """{"warnings":[],"courses":[{"id":7,"assignments":[{"id":9,"course":7,"cmid":8,"name":"Relatório","timemodified":12,"duedate":0,"nosubmissions":0,"submissiondrafts":1,"teamsubmission":0,"requiresubmissionstatement":0,"timelimit":0,"configs":[{"subtype":"assignsubmission","plugin":"file","name":"enabled","value":"1"},{"subtype":"assignsubmission","plugin":"file","name":"maxfilesubmissions","value":"1"},{"subtype":"assignsubmission","plugin":"file","name":"maxsubmissionsizebytes","value":"1048576"},{"subtype":"assignsubmission","plugin":"file","name":"filetypeslist","value":".txt,.pdf"},{"subtype":"assignsubmission","plugin":"onlinetext","name":"enabled","value":"1"},{"subtype":"assignsubmission","plugin":"onlinetext","name":"wordlimitenabled","value":"0"}]}]}]}"""
    private val fresh = """{"warnings":[],"lastattempt":{"submissionsenabled":true,"locked":false,"graded":false,"canedit":true,"caneditowner":true,"cansubmit":false,"extensionduedate":0,"timelimit":0}}"""
    private val record = """{"id":11,"userid":10,"groupid":0,"assignment":9,"latest":1,"attemptnumber":0,"timemodified":1700000000,"status":"draft","plugins":[{"type":"onlinetext","fileareas":[{"area":"submissions_onlinetext","files":[]}],"editorfields":[{"name":"onlinetext","text":"Olá","format":2}]},{"type":"file","fileareas":[{"area":"submission_files","files":[{"filename":"a.txt","filepath":"/","filesize":3,"timemodified":1700000000,"fileurl":"https://edisciplinas.usp.br/webservice/pluginfile.php/44/assignsubmission_file/submission_files/11/a.txt"}]}]}]}"""
    private val draft = fresh.replace("\"cansubmit\":false", "\"cansubmit\":true,\"submission\":$record")
    private val sent = draft.replace("\"draft\"", "\"submitted\"").replace("\"cansubmit\":true", "\"cansubmit\":false")
    private val receipt = """[{"component":"user","userid":10,"filearea":"draft","filepath":"/","filename":"a.txt","filesize":3,"itemid":51}]"""
    private val input = SubmissionInput("Olá", SubmissionUpload("a.txt", "abc".toByteArray()))
    private val initial = submissionView(t, config, fresh)
    private val requests = mutableListOf<Fake>()
    private class Fake(url: URL, val response: String): HttpsURLConnection(url) {
        private val out = ByteArrayOutputStream()
        val body get() = out.toString("UTF-8")
        val form get() = URLDecoder.decode(body, "UTF-8")
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        var acquired = false
        override fun getOutputStream() = out.also { acquired = true }
        override fun getResponseCode(): Int {
            check(fixedContentLength == out.size() && !instanceFollowRedirects && !useCaches)
            if (response == "EOF") throw IOException()
            return 200
        }
        override fun getInputStream() = response.byteInputStream()
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates() = emptyArray<Certificate>()
    }
    private fun client(vararg responses: String): MoodleClient {
        requests.clear()
        val replies = responses.iterator()
        return MoodleClient { url -> Fake(url, replies.next()).also { requests.add(it) } }
    }
    @Test fun readOnlyRoundTripWhenOnlyAssignmentRulesTimeOut() {
        val api = client("EOF", fresh, config, fresh)
        val local = SubmissionDraft(t, text = input.text, file = input.file).received(initial)
        val unavailable = local.received(api.submission("dummy", t))
        assertNull(unavailable.reviewInput())
        assertTrue(unavailable.recoverable)
        val restored = unavailable.received(api.submission("dummy", t)).reviewInput()!!
        assertEquals(input.text, restored.text)
        assertSame(input.file, restored.file)
        assertEquals(4, requests.size)
        assertTrue(requests.all { "wsfunction=mod_assign_get_" in it.form })
    }

    @Test fun missingAckCannotReplayOrFinalizeAutomatically() {
        val api = client(config, fresh, receipt, config, fresh, "EOF", config, draft, config, draft)
        val local = SubmissionDraft(t, text = input.text, file = input.file, review = input,
            view = initial, checkAgain = false)
        val sending = local.confirm(input)!!
        val outcome = sending.completed(api.commitSubmission("dummy", t, initial, input))
        assertTrue(outcome.checkAgain && outcome.dirty)
        assertNull(outcome.confirm(input))
        val checked = outcome.received(api.submission("dummy", t))
        assertTrue(checked.recoverable)
        assertNull(checked.reviewInput())
        assertEquals(1, requests.count { "mod_assign_save_submission" in it.form })
        assertEquals(0, requests.count { "mod_assign_submit_for_grading" in it.form })
    }

    @Test fun saveFileAndTextThenSeparateFinalization() {
        val api = client(config, fresh, receipt, config, fresh, "[]", config, draft, config, draft, "[]", config, sent)
        assertEquals(SubmissionAction.DRAFT, initial.action)
        val first = api.commitSubmission("dummy", t, initial, input)
        assertTrue(first.verified)
        assertEquals(8, requests.size)
        assertEquals("/webservice/upload.php", requests[2].url.path)
        assertTrue(requests[2].body.contains("filename=\"a.txt\"\r\nContent-Type: application/octet-stream\r\n\r\nabc\r\n"))
        assertTrue(requests[5].form.contains("wsfunction=mod_assign_save_submission"))
        assertTrue(requests[5].form.contains("plugindata[files_filemanager]=51"))
        assertTrue(requests[5].form.contains("plugindata[onlinetext_editor][text]=Olá"))
        assertTrue(requests[5].form.contains("plugindata[onlinetext_editor][format]=2"))
        assertTrue(requests[7].form.contains("assignid=9&userid=10&moodlewssettingraw=1"))
        val saved = requireNotNull(first.view)
        assertEquals(SubmissionAction.FINAL, saved.action)
        assertNotNull(input.problem(saved))
        val final = api.commitSubmission("dummy", t, saved, SubmissionInput())
        assertTrue(final.verified)
        assertEquals(13, requests.size)
        assertTrue(requests[10].form.contains("wsfunction=mod_assign_submit_for_grading"))
        assertTrue(requests[10].form.endsWith("assignmentid=9&acceptsubmissionstatement=0"))
        assertTrue(requests.all { it.closed && it.url.query == null && it.requestMethod == "POST" })
        assertNull(final.view.action)
    }
    @Test fun directSaveOnlyWithExactContentAndAck() {
        val cfg = config.replace("\"submissiondrafts\":1", "\"submissiondrafts\":0")
        val start = submissionView(t, cfg, fresh)
        assertEquals(SubmissionAction.SEND, start.action)
        val textOnly = sent.replace(Regex("\\[\\{\"filename\".*?}]"), "[]")
        for (reply in listOf("[]", "EOF", "{}", "[{\"warningcode\":\"bad\"}]")) {
            val api = client(cfg, fresh, reply, cfg, textOnly)
            val result = api.commitSubmission("dummy", t, start, SubmissionInput("Olá"))
            assertEquals(reply == "[]", result.verified)
            assertEquals(5, requests.size)
            assertEquals(1, requests.count { "mod_assign_save_submission" in it.form })
            assertFalse(requests[2].form.contains("files_filemanager"))
        }
        for (wrong in listOf(textOnly.replace("Olá", "Outro"), sent, draft, fresh)) {
            assertFalse(client(cfg, fresh, "[]", cfg, wrong).commitSubmission("dummy", t, start, SubmissionInput("Olá")).verified)
        }
    }
    @Test fun neverOverwriteOrAcceptSpecialConditions() {
        for (bad in listOf("teamsubmission", "requiresubmissionstatement", "nosubmissions", "timelimit")) {
            assertNull(submissionView(t, config.replace("\"$bad\":0", "\"$bad\":1"), fresh).action)
        }
        for (bad in listOf(config.replace("\"cmid\":8", "\"cmid\":80"), config.replace("onlinetext", "unknown"),
            config.replace("filetypeslist", "unknown"), config.replace(".txt,.pdf", "document"), null)) {
            assertNull(submissionView(t, bad, fresh).action)
        }
        for (bad in listOf(sent, fresh.replace("\"locked\":false", "\"locked\":true"), fresh.replace("caneditowner", "unknown"),
            fresh.replace("extensionduedate\":0", "extensionduedate\":1"), draft.replace("\"draft\"", "\"new\"").replace("cansubmit\":true", "cansubmit\":false"))) {
            assertNull(submissionView(t, config, bad).action)
        }
        assertThrows(IllegalArgumentException::class.java) { submissionView(t, config, draft.replace("userid\":10", "userid\":99")) }
        assertThrows(IllegalArgumentException::class.java) { submissionView(t, config, draft.replace("warnings\":[]", "warnings\":[{}]")) }
    }
    @Test fun revocationDuringOutputStreamAcquisitionStopsUploadSaveAndFinalizationBeforeBody() {
        fun veto(index: Int, view: SubmissionView, content: SubmissionInput, vararg replies: String) {
            val api = client(*replies)
            assertThrows(IllegalStateException::class.java) {
                api.commitSubmission("dummy", t, view, content) { requests.getOrNull(index)?.acquired != true }
            }
            assertEquals(index + 1, requests.size)
            val target = requests.last()
            assertTrue(target.acquired); assertTrue(target.closed); assertEquals("", target.body)
        }
        veto(2, initial, input, config, fresh, receipt)
        veto(5, initial, input, config, fresh, receipt, config, fresh, "[]")
        veto(2, initial, SubmissionInput("Olá"), config, fresh, "[]")
        veto(2, submissionView(t, config, draft), SubmissionInput(), config, draft, "[]")
    }

    @Test fun staleBeforeOrAfterStaging() {
        assertThrows(IllegalStateException::class.java) { client(config, draft).commitSubmission("dummy", t, initial, input) }
        assertEquals(2, requests.size)
        assertThrows(IllegalStateException::class.java) {
            client(config, fresh, receipt, config, sent).commitSubmission("dummy", t, initial, input)
        }
        assertEquals(5, requests.size)
        val saved = submissionView(t, config, draft)
        assertThrows(IllegalStateException::class.java) {
            client(config, draft.replace("Olá", "Outro")).commitSubmission("dummy", t, saved, SubmissionInput())
        }
        assertEquals(2, requests.size)
    }
    @Test fun requireValidFileAndExactDraftReceipt() {
        for (bad in listOf("../a.txt", "a\r\n.txt", "a.bin", "a.txt.exe", "a\".txt")) {
            assertNotNull(SubmissionInput(file = SubmissionUpload(bad, byteArrayOf(1))).problem(initial))
        }
        assertNotNull(SubmissionInput(file = SubmissionUpload("a.txt", ByteArray(1048577))).problem(initial))
        for (bad in listOf(receipt.replace("51", "0"), receipt.replace("a.txt", "b.txt"), receipt.replace("10", "12"),
            receipt.replace("\"filesize\":3", "\"filesize\":4"), "[{\"error\":\"bad\"}]")) {
            assertThrows(IllegalStateException::class.java) { client(config, fresh, bad).commitSubmission("dummy", t, initial, input) }
            assertEquals(3, requests.size)
        }
    }
    @Test fun absentUserFlagsAreNullButMissingPermissionOrPluginIsNotEnough() {
        val noFlags = fresh.replace("\"extensionduedate\":0", "\"extensionduedate\":null")
        assertEquals(SubmissionAction.DRAFT, submissionView(t, config, noFlags).action)
        assertNull(submissionView(t, config, fresh.replace("extensionduedate", "ignored")).action)
        assertNull(submissionView(t, config, draft.replace("\"file\"", "\"comments\"")).action)
        val limited = config.replace("\"wordlimitenabled\",\"value\":\"0\"", """"wordlimitenabled","value":"1"},{"subtype":"assignsubmission","plugin":"onlinetext","name":"wordlimit","value":"1"""")
        val view = submissionView(t, limited, noFlags)
        assertNull(SubmissionInput("Uma").problem(view))
        assertNotNull(SubmissionInput("Duas palavras").problem(view))
    }
    @Test fun readingFeedbackAndHistory() {
        val body = sent.dropLast(1) + """, "feedback":{"gradefordisplay":"<b>9</b>","plugins":[{"type":"comments","editorfields":[{"name":"comments","text":"<p>Muito bem</p>","format":1}]}]},"previousattempts":[{"submission":$record}]}"""
        val v = submissionView(t, null, body)
        assertEquals("9", v.grade)
        assertEquals("Muito bem", v.feedback.texts.single().display)
        assertEquals("a.txt", v.history.single().record.content.files.single().name)
        assertNull(v.action)
    }
}