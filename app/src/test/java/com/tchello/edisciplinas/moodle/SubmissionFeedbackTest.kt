package com.tchello.edisciplinas.moodle

import org.junit.Assert.*
import org.junit.Test

class SubmissionFeedbackTest {
    private val target = SubmissionTarget(7, 8, 9, 10)
    private val prefix = "https://edisciplinas.usp.br/webservice/pluginfile.php/44/"
    private val feedback = """[
        {"type":"comments","editorfields":[{"name":"comments","format":1,"text":"<p>Bem feito.</p><p>Reveja o item 2.</p>"}]},
        {"type":"file","fileareas":[{"area":"feedback_files","files":[
            {"filename":"mapa.png","filesize":1234,"fileurl":"${prefix}assignfeedback_file/feedback_files/31/mapa.png"}]}]},
        {"type":"editpdf","fileareas":[{"area":"combined","files":[
            {"filename":"lista.pdf","fileurl":"${prefix}assignfeedback_editpdf/combined/31/lista.pdf"}]}]}
    ]"""
    private val body = """{"warnings":[],"lastattempt":{"graded":true,"submission":{
        "id":11,"userid":10,"assignment":9,"groupid":0,"attemptnumber":1,"timemodified":123,"status":"submitted",
        "plugins":[{"type":"file","fileareas":[{"area":"submission_files","files":[{"filename":"lista.pdf","filesize":3800}]}]}]}},
        "feedback":{"grade":{"userid":10,"assignment":9,"grade":"99.00000"},"gradefordisplay":"<b>0,0 / 10</b>","plugins":$feedback}}"""

    @Test fun separatesSubmittedFilesFromFeedbackEvenWithIdenticalNames() {
        val view = submissionView(target, null, body)
        assertNull(view.action)
        assertEquals("0,0 / 10", view.displayGrade)
        assertEquals("Bem feito.\nReveja o item 2.", view.feedback.texts.single().readingText)
        assertEquals(3800L, view.current!!.content.files.single().size)
        val files = view.feedback.files
        assertEquals(listOf("feedback_files", "combined"), files.map { it.area })
        assertEquals(1234L, files.first().size)
        assertEquals("mapa.png", files.first().name)
        assertEquals("${prefix}assignfeedback_editpdf/combined/31/lista.pdf", files.last().url)
        assertNull(files.last().size)
        assertTrue(files.last().isCombinedPdf)
        assertFalse(files.first().isCombinedPdf)
    }

    @Test fun neverSubstitutesRawGradesOrPlaceholders() {
        for (value in listOf("null", "\"-\"", "\"&nbsp;\"", "\"—\"")) {
            val view = submissionView(target, null, body.replace("\"<b>0,0 / 10</b>\"", value))
            assertNull(view.displayGrade)
            assertFalse(view.feedback.empty)
        }
    }

    @Test fun historyDoesNotInheritCurrentGradeOrFeedback() {
        val previous = """{"submission":{"id":8,"userid":10,"assignment":9,"groupid":0,"attemptnumber":0,
            "timemodified":100,"status":"submitted"},"feedbackplugins":$feedback}"""
        val view = submissionView(target, null, body.replace(feedback, "[]").dropLast(1) +
            """, "previousattempts":[$previous]}""")
        assertTrue(view.feedback.empty)
        assertTrue(view.history.single().feedback.files.last().isCombinedPdf)
        assertNull(view.action)
    }

    @Test fun imageDescriptionsDoNotMakeAnEmptyDraftValidOrCreateDownloadTargets() {
        val image = "<img alt='Gráfico' src='https://example.org/chart.png'>"
        val text = SubmissionText(image, 1, "onlinetext")
        assertEquals("Gráfico", text.readingText)
        assertTrue(text.display.isBlank())
        assertEquals(image, SubmissionText(image, 2, "onlinetext").readingText)
        val view = submissionView(target, null, body.replace("<p>Bem feito.</p><p>Reveja o item 2.</p>", image))
        assertEquals(2, view.feedback.files.size)
    }

    @Test fun rejectsGradesFromAnotherStudentOrAssignment() {
        for (key in listOf("userid", "assignment")) {
            val wrong = body.let {
                it.substringBefore("\"feedback\":") + "\"feedback\":" + it.substringAfter("\"feedback\":")
                    .replace("\"$key\":", "\"$key\":9")
            }
            assertThrows(IllegalArgumentException::class.java) { submissionView(target, null, wrong) }
        }
    }
}
