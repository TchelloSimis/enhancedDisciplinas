package com.tchello.edisciplinas.moodle
import org.junit.Assert.*
import org.junit.Test
class PageImagesTest {
    @Test fun pageWithOnlyAnImageKeepsItsOwnSafeFiles() {
        val f="https://edisciplinas.usp.br/webservice/pluginfile.php/22/mod_page/content/4/figura.png"
        val data="""{"pages":[{"course":42,"coursemodule":13,"content":"<img src='@@PLUGINFILE@@/figura.png'>","contentfiles":[{"filename":"Gráfico","fileurl":"$f"},{"fileurl":"$f"},{"fileurl":"${f.replace("mod_page/content","mod_forum/post")}"},{"fileurl":"${f.replace("usp.br","usp.br.example")}"}]}]}"""
        val result=pageContents(data,42,13);assertEquals("",result.body);assertEquals(listOf(Attachment("Gráfico",f)),result.files)
        assertThrows(Exception::class.java){pageContents(data,41,13)}
    }
}
