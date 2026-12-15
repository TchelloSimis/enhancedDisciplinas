package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.auth.*
import com.tchello.edisciplinas.projectCourse
import org.junit.Assert.*
import org.junit.Test

class WorkTest {
    private val target="$SITE/mod/assign/view.php?id=41"
    private val address="$SITE/webservice/pluginfile.php/217/mod_resource/content/3/Texto"
    private fun attempt(status:String,extra:String="",uid:Int=7,assign:Int=99) = """{"lastattempt":{"submission":{"id":31,"userid":$uid,"assignment":$assign,"status":"$status","timemodified":1785726000,"plugins":[{"type":"file","fileareas":[{"area":"submission_files","files":[{"filename":"solução.pdf"}]}]}]},"canedit":true,"locked":false,"submissionsenabled":true$extra},"warnings":[]}"""
    @Test fun assignmentUsesInstanceNotActivityOrCourse() {
        val response="""[{"name":"Listas","modules":[{"id":41,"name":"Lista","instance":99,"modname":"assign"}]}]"""
        val row=projectCourse(9,"Teste",parseSections(response)).single()
        assertEquals(99L,row.assignmentId);assertEquals(41L,row.moduleId);assertEquals(target,row.link)
        assertNull(projectCourse(9,"Teste",parseSections(response.replace("\"instance\":99,",""))).single().assignmentId)
    }
    @Test fun onlyServerSubmissionIsReceipt() {
        val sent=parseAttempt(attempt("submitted"),99,7)
        assertEquals(WorkState.SUBMITTED,sent.state);assertEquals(listOf("solução.pdf"),sent.files)
        assertEquals(WorkState.DRAFT,parseAttempt(attempt("draft"),99,7).state)
        assertEquals(WorkState.NEW,parseAttempt(attempt("new"),99,7).state)
        assertEquals(WorkState.REOPENED,parseAttempt(attempt("reopened"),99,7).state)
        assertEquals(WorkState.UNVERIFIED,parseAttempt(attempt("odd"),99,7).state)
        assertFalse(parseAttempt(attempt("new",",\"timelimit\":60"),99,7).editable)
        assertFalse(parseAttempt(attempt("draft").replace("\"locked\":false","\"locked\":true"),99,7).editable)
    }
    @Test fun unknownGroupAndWrongTargetAreNotReceipts() {
        val other=listOf(attempt("submitted",uid=8),attempt("submitted",assign=42),attempt("submitted",",\"teamsubmission\":{}"),"{}",attempt("submitted").replace("\"warnings\":[]","\"warnings\":[{}]"))
        for(body in other) {
            val state=parseAttempt(body,99,7)
            assertEquals(WorkState.UNVERIFIED,state.state);assertTrue(state.files.isEmpty());assertFalse(state.editable)
        }
        assertThrows(MoodleException::class.java){parseAttempt("""{"exception":"x","errorcode":"invalidtoken"}""",99,7)}
    }
    @Test fun attachmentsBoundToModuleTypeAndOrigin() {
        val base="$SITE/webservice/pluginfile.php/217/"
        val forum=base+"mod_forum/attachment/12/Doc.pdf"
        val submission=base+"assignsubmission_file/submission_files/84/Doc.pdf"
        assertTrue(attachmentAllowed("assign",submission));assertTrue(attachmentAllowed("forum",forum))
        assertFalse(attachmentAllowed("forum",submission));assertFalse(attachmentAllowed("assign",forum))
        assertFalse(attachmentAllowed("assign",submission.replace("usp.br","usp.br.evil")))
        assertFalse(attachmentAllowed("assign",submission+"?token=secret"))
    }
    @Test fun previewsAreAnAllowlist() {
        for(ext in listOf(".txt",".md",".jpg",".png",".webp",".jpeg")) assertNotNull(previewType(address+ext))
        for(raw in listOf(".html",".svg",".exe",".txt?token=x",".pdf#z",".png%3f").map { address+it }+listOf(address.replace("/3/","/%2e%2e/")+".jpg",address.replace("usp.br","usp.br.example")+".png")) assertNull(previewType(raw))
        assertFalse(pdfAddress(address+".jpg"))
        assertEquals(PreviewType.PDF,previewType(address+".PDF?forcedownload=1"))
    }
}