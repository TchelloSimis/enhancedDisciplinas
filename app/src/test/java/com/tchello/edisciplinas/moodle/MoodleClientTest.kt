package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.moodle.MoodleException.Reason
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

class MoodleClientTest {
    private val root = "https://edisciplinas.usp.br"
    private val token = "synthetic+&=example"
    private val config = """[{"error":false,"data":{"sitename":"Moodle USP","enablemobilewebservice":1,"typeoflogin":3}}]"""
    private val calls = mutableListOf<Fake>()

    private class Fake(url: URL, val payload: String, val status: Int) : HttpsURLConnection(url) {
        val sent = ByteArrayOutputStream()
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getOutputStream() = sent
        override fun getResponseCode() = status
        override fun getInputStream() = payload.byteInputStream()
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates() = emptyArray<Certificate>()
        fun form() = sent.toString("UTF-8").split('&').associate {
            val (key, value) = it.split('=')
            URLDecoder.decode(key, "UTF-8") to URLDecoder.decode(value, "UTF-8")
        }
    }

    private fun client(vararg payload: String, status: Int = 200): MoodleClient {
        val queue = payload.iterator()
        return MoodleClient { url -> Fake(url, queue.next(), status).also { calls.add(it) } }
    }

    private fun checkError(expected: Reason, action: () -> Unit): MoodleException {
        val error = assertThrows(MoodleException::class.java) { action() }
        assertEquals(expected, error.reason)
        assertFalse(error.toString().contains(token))
        assertNull(error.cause)
        return error
    }

    @Test fun authorizedCourseToPdf() {
        val pdf = "$root/webservice/pluginfile.php/551/mod_resource/content/1/Lista%204.pdf?forcedownload=1"
        val sections = """[{"name":"Tópico","modules":[{"id":123,"name":"Lista 4","modname":"resource","url":"$root/mod/resource/view.php?id=123","contents":[{"fileurl":"$pdf"}]}]}]"""
        val api = client("""{"userid":8}""","""[{"id":17,"fullname":"Análise","shortname":"MAT"}]""",sections,"%PDF-1.6 test")
        val key="b".repeat(32)
        val account=api.enrollment(key)
        assertEquals(8L,account.owner)
        val course=account.courses.single()
        val rows=com.tchello.edisciplinas.projectCourse(course.id,course.title,api.materials(key,course.id))
        assertEquals("usp:17:123",rows.single().id)
        assertEquals("17",calls[2].form()["courseid"])
        val out=ByteArrayOutputStream();api.downloadPdf(key,requireNotNull(rows.single().pdf),out)
        assertEquals("%PDF-1.6 test",out.toString("UTF-8"));assertEquals(mapOf("token" to key),calls.last().form())
        assertFalse(calls.last().url.toString().contains(key));assertFalse(calls.last().instanceFollowRedirects)
    }
    @Test fun pdfNeverForwardsToThirdPartiesOrSavesHtml() {
        val pdf = "$root/webservice/pluginfile.php/551/mod_resource/content/1/Lista.pdf"
        val a=client("<html>Error</html>");val out=ByteArrayOutputStream()
        for (bad in listOf(pdf.replace("usp.br","usp.br.example"),pdf+"?token=bad",pdf.replace("/1/","/%2e%2e/"),pdf.replace("https:","http:"))) {
            assertThrows(IllegalArgumentException::class.java){a.downloadPdf("a".repeat(32),bad,out)}
        }
        assertTrue(calls.isEmpty())
        assertThrows(IllegalStateException::class.java){a.downloadPdf("a".repeat(32),pdf,out)}
        assertEquals(0,out.size())
    }
    @Test fun publicConfigUsesOnlyAnonymousAjax() {
        assertEquals(PublicConfig("Moodle USP", true, 3), client(config).publicConfig())
        val call = calls.single()
        assertEquals("$root/lib/ajax/service-nologin.php?info=tool_mobile_get_public_config", call.url.toString())
        assertEquals("""[{"index":0,"methodname":"tool_mobile_get_public_config","args":{}}]""", call.sent.toString("UTF-8"))
        assertTrue(call.getRequestProperty("Content-Type").startsWith("application/json"))
        assertFalse(client(config.replace(":1,", ":0,")).publicConfig().mobileEnabled)
    }

    @Test fun coursesUseOnlyCurrentUserAndEncodeTokenInPost() {
        val site = """{"userid":4321000000,"functions":[{"name":"core_enrol_get_users_courses"}]}"""
        val data = """[{"id":5000000000,"fullname":"Cálculo","shortname":"MAT"},{"visible":0}]"""
        assertEquals(listOf(Course(5000000000L, "Cálculo", "MAT")), client(site, data).courses(token))
        assertEquals(2, calls.size)
        calls.forEach {
            assertEquals("$root/webservice/rest/server.php", it.url.toString())
            assertEquals("POST", it.requestMethod)
            assertFalse(it.instanceFollowRedirects)
            assertFalse(it.useCaches)
            assertTrue(it.connectTimeout in 1..15000 && it.readTimeout in 1..30000)
            assertTrue(it.closed)
            assertEquals(token, it.form()["wstoken"])
            assertEquals("json", it.form()["moodlewsrestformat"])
        }
        assertEquals("core_webservice_get_site_info", calls[0].form()["wsfunction"])
        assertEquals("core_enrol_get_users_courses", calls[1].form()["wsfunction"])
        assertEquals("4321000000", calls[1].form()["userid"])
        assertEquals("0", calls[1].form()["returnusercount"])
    }

    @Test fun missingFunctionStopsBeforeEnrolmentRequest() {
        checkError(Reason.PERMISSION) { client("""{"userid":1,"functions":[]}""").courses(token) }
        assertEquals(1, calls.size)
    }

    @Test fun sectionsRespectVisibilityAndOnlyRequestMetadata() {
        val data = """[{"uservisible":false},{"name":"Aula","modules":[
            {"uservisible":0},{"visibleoncoursepage":0},{"visible":false},
            {"id":31,"name":"Lista","modname":"assign","url":"$root/mod/assign/view.php?id=31",
             "dates":[{"dataid":"allowsubmissionsfromdate","timestamp":1600000000},
                      {"dataid":"duedate","timestamp":1800000000}]},
            {"id":32,"name":"Nota","modname":"label"}]}]"""
        val section = client(data).sections(token, 42).single()
        assertEquals(Section("Aula", listOf(
            Module(31, "Lista", "assign", "$root/mod/assign/view.php?id=31", 1800000000),
            Module(32, "Nota", "label", null, null)
        )), section)
        val form = calls.single().form()
        assertEquals("core_course_get_contents", form["wsfunction"])
        assertEquals("42", form["courseid"])
        assertEquals("excludecontents", form["options[0][name]"])
        assertEquals("1", form["options[0][value]"])
    }

    private fun module(fields: String, kind: String = "assign"): Module {
        val data = """[{"name":"A","modules":[{"id":5,"name":"B","modname":"$kind",$fields}]}]"""
        return client(data).sections(token, 1).single().items.single()
    }

    @Test fun linksMustMatchTheExactActivity() {
        listOf("javascript:alert(1)", "http://edisciplinas.usp.br", "$root.evil.test", "$root@evil.test",
            "$root:8443", "https://fake@edisciplinas.usp.br", "//edisciplinas.usp.br").forEach {
            assertNull(module(""""url":"$it/mod/assign/view.php?id=5"""").url)
        }
        listOf("5&token=secret", "5#frag", "6", "5&redirect=1").forEach {
            assertNull(module(""""url":"$root/mod/assign/view.php?id=$it"""").url)
        }
        assertNull(module(""""url":"$root/mod/../view.php?id=5"""", "..").url)
    }

    @Test fun exactLegacyAssignmentLabelsWorkInPortugueseAndEnglish() {
        for (label in listOf("Data de entrega:", "Vencimento:", "Due:")) {
            assertEquals(1800000000L, module(""""dates":[{"label":"$label","timestamp":1800000000}]""").dueEpochSeconds)
        }
    }

    @Test fun ambiguousDatesNeverBecomeDeadlines() {
        listOf("Abre:", "Fecha:", "Closes:", "Prazo para avaliação:", "Não há data de entrega").forEach {
            assertNull(module(""""dates":[{"label":"$it","timestamp":1800000000}]""").dueEpochSeconds)
        }
        val due = """{"label":"Due:","timestamp":1800000000}"""
        assertNull(module(""""dates":[$due]""", "quiz").dueEpochSeconds)
        assertNull(module(""""dates":[$due,{"dataid":"duedate","timestamp":1800000001}]""").dueEpochSeconds)
        assertNull(module(""""dates":[{"dataid":"timeclose","label":"Due:","timestamp":1800000000}]""").dueEpochSeconds)
        assertNull(module(""""dates":[{"dataid":"duedate","timestamp":1800000000,"relativeto":1}]""").dueEpochSeconds)
        for (bad in listOf("0", "-1", "1.5", "1800000000000", "null")) {
            assertNull(module(""""dates":[{"dataid":"duedate","timestamp":$bad}]""").dueEpochSeconds)
        }
    }

    @Test fun typedHttpErrorsNeverIncludeResponseTextOrFollowRedirects() {
        for (status in listOf(302, 401, 403, 429, 503)) {
            val reason = when (status) { 401 -> Reason.AUTHENTICATION; 403 -> Reason.PERMISSION; else -> Reason.HTTP }
            assertEquals(status, checkError(reason) { client(token, status = status).sections(token, 1) }.httpStatus)
            assertTrue(calls.last().closed)
        }
    }

    @Test fun moodleErrorsMayArriveWithHttp200() {
        checkError(Reason.AUTHENTICATION) { client("""{"errorcode":"invalidtoken","message":"$token"}""").courses(token) }
        checkError(Reason.PERMISSION) { client("""{"exception":"webservice_access_exception","errorcode":"accessexception"}""").sections(token, 1) }
        checkError(Reason.SERVER) { client("""[{"error":true,"exception":{"message":"$token"}}]""").publicConfig() }
    }

    @Test fun badInputNeverOpensConnection() {
        for (bad in listOf(" ", "abc\ndef", "x".repeat(1025))) {
            checkError(Reason.INVALID_INPUT) { client().courses(bad) }
        }
        checkError(Reason.INVALID_INPUT) { client().sections(token, 0) }
        assertTrue(calls.isEmpty())
    }

    @Test fun transportFailuresAreSanitized() {
        checkError(Reason.TIMEOUT) { MoodleClient { throw SocketTimeoutException(token) }.publicConfig() }
        checkError(Reason.NETWORK) { MoodleClient { throw IOException(token) }.courses(token) }
        checkError(Reason.PERMISSION) { MoodleClient { throw SecurityException(token) }.courses(token) }
    }

    @Test fun invalidResponsesAreNotEmptyCoursesOrSections() {
        for (data in listOf("", "<html>$token</html>", "[] {}", "{}", "[null]", """[{"name":"A"}]""")) {
            checkError(Reason.INVALID_RESPONSE) { client(data).sections(token, 1) }
        }
        checkError(Reason.INVALID_RESPONSE) { client("""{"userid":1.2}""").courses(token) }
        checkError(Reason.INVALID_RESPONSE) { client("""[{"error":false,"data":{}}]""").publicConfig() }
        assertTrue(client("[]").sections(token, 1).isEmpty())
    }

    @Test fun streamedByteAndDepthLimitsApplyBeforeDecoding() {
        checkError(Reason.LIMIT) { client(" ".repeat(4 * 1024 * 1024 + 1)).sections(token, 1) }
        checkError(Reason.LIMIT) { client("[".repeat(128) + "]".repeat(128)).sections(token, 1) }
        assertTrue(calls.all { it.closed })
    }
}
