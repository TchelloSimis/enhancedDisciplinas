package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.moodle.MoodleException.Reason
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

class GradesTest {
    private fun report(items: String) = """{"usergrades":[{"courseid":42,"userid":7,"gradeitems":[$items]}],"warnings":[]}"""
    private fun parse(body: String) = parseGrades(body, 42, 7)
    private val zero = """{"id":1,"itemtype":"mod","itemname":"Prova &amp; projeto","gradeishidden":false,"gradehiddenbydate":false,"gradeformatted":"<b>0,00</b>","graderaw":0}"""

    @Test fun requestsOnlyBoundOwnerAndCourse() {
        val sent = ByteArrayOutputStream()
        val client = MoodleClient { url ->
            object : HttpsURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = sent
                override fun getResponseCode() = 200
                override fun getInputStream() = report(zero).byteInputStream()
                override fun getCipherSuite() = "test"
                override fun getLocalCertificates(): Array<Certificate>? = null
                override fun getServerCertificates() = emptyArray<Certificate>()
            }
        }
        assertEquals(GradeItem("Prova & projeto", "0,00", false), client.grades("demo", 42, 7).items.single())
        assertEquals("wstoken=demo&wsfunction=gradereport_user_get_grade_items&moodlewsrestformat=json&courseid=42&userid=7", sent.toString("UTF-8"))
    }

    @Test fun zeroIdsNeverRequestAllUsers() {
        val client = MoodleClient { error("unexpected network") }
        for ((course, user) in listOf(42L to 0L, 0L to 7L, 42L to -1L)) {
            assertEquals(Reason.INVALID_INPUT, assertThrows(MoodleException::class.java) {
                client.grades("demo", course, user)
            }.reason)
        }
    }

    @Test fun noFallbackToRawFeedbackOrAverages() {
        val rows = parse(report("""$zero,
            {"itemtype":"manual","itemname":"P2","gradeishidden":0,"gradeformatted":"-","graderaw":9,"feedback":"segredo"},
            {"itemtype":"course","itemname":null,"gradeishidden":false,"averageformatted":"8,00","graderaw":10},
            {"itemtype":"category","itemname":"Listas","gradeishidden":false,"gradeformatted":"A"}"""))
        assertEquals(listOf("0,00", null, null, "A"), rows.items.map { it.grade })
        assertEquals(GradeItem("Total da disciplina", null, true), rows.items[2])
        assertFalse(rows.toString().contains("segredo"))
    }

    @Test fun hiddenAndUnverifiedRowsLeaveNoTrace() {
        for (flags in listOf("", """"gradeishidden":true,""", """"gradeishidden":null,""",
            """"gradeishidden":0,"gradehiddenbydate":1,""", """"gradeishidden":0,"hidden":1,""")) {
            val rows = parse(report("""$zero,{${flags}"itemname":"segredo","gradeformatted":"10"}"""))
            assertEquals(parse(report(zero)), rows)
        }
    }

    @Test fun rejectAmbiguousScopeAndMalformedDocuments() {
        val valid = report(zero)
        for (bad in listOf(valid.replace("42", "43"), valid.replace(":7,", ":8,"), valid.replace(":7,", ":7.5,"),
            valid.replace("[{", "[{}, {") , "{}", "[]", valid + "{}", """{"usergrades":[]}""")) {
            assertEquals(Reason.INVALID_RESPONSE, assertThrows(MoodleException::class.java) { parse(bad) }.reason)
        }
        assertTrue(parse(report("")).items.isEmpty())
    }

    @Test fun errorsAreSanitizedAndNotEmptyReports() {
        for ((body, reason) in listOf(
            """{"errorcode":"invalidtoken","message":"segredo"}""" to Reason.AUTHENTICATION,
            """{"errorcode":"nopermissions"}""" to Reason.PERMISSION,
            report("").replace(""""warnings":[]""", """"warnings":[{}]""") to Reason.SERVER
        )) {
            val failure = assertThrows(MoodleException::class.java) { parse(body) }
            assertEquals(reason, failure.reason)
            assertFalse(failure.toString().contains("segredo"))
        }
    }
}
