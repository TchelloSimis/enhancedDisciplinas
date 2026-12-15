package com.tchello.edisciplinas
import com.tchello.edisciplinas.moodle.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
class TrackingTest {
    val file=Entry("usp:41:1","Combinatória","Listas","Lista","",kind="resource",courseId=41,modified=7)
    val task=file.copy(id="usp:41:2",kind="assign",date=Instant.ofEpochSecond(123))
    @Test fun specificOfferingNotLabel() {
        val rows=listOf(Course(41,"Combinatória","A"), Course(42,"Combinatória","A"))
        val rules=mapOf(41L to WatchRule(hidden=true));assertEquals(listOf(42L),visibleCourses(rows,rules).map {it.id})
        assertEquals(rows,visibleCourses(rows,emptyMap()))
    }
    @Test fun deadlinesAndEditsAreDifferentFromDownloads() {
        val data=listOf(file,task,file.copy(id="forum",kind="forum"));val first=entrySignals(data,WatchKind.MATERIAL).single()
        assertEquals(file.id,first.entryId);assertNotEquals(first.revision,entrySignals(listOf(file.copy(modified=8)),WatchKind.MATERIAL).single().revision)
        val due=entrySignals(data,WatchKind.TASK).single();assertEquals(task.id,due.key)
        assertNotEquals(due,entrySignals(listOf(task.copy(date=null)),WatchKind.TASK).single())
        assertEquals(first,entrySignals(data.reversed(),WatchKind.MATERIAL).single())
    }
    @Test fun gradeChangesDontExposeScores() {
        val before=gradeSignals(GradeReport(listOf(GradeItem("P1",null,false))))
        val after=gradeSignals(GradeReport(listOf(GradeItem("P1","0,00",false))))
        assertEquals(before.single().key,after.single().key);assertNotEquals(before,after)
        assertFalse(after.toString().contains("0,00"))
    }
    @Test fun privateAttachmentScope() {
        val u="https://edisciplinas.usp.br/webservice/pluginfile.php/13/"
        for(p in listOf("assignsubmission_file/submission_files/2/report.pdf","mod_forum/attachment/3/a.png","assignfeedback_file/feedback_files/12/b.pdf"))assertNotNull(com.tchello.edisciplinas.auth.previewType(u+p))
        for(p in listOf("mod_forum/attachment/../a.pdf","mod_forum/private/2/a.pdf","user/private/17/a.pdf","mod_forum/attachment/2/a.pdf?token=x"))assertNull(com.tchello.edisciplinas.auth.previewType(u+p))
    }
}
