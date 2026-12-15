package com.tchello.edisciplinas

import com.tchello.edisciplinas.moodle.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SemesterTest {
    private fun date(s:String)=LocalDate.parse(s).atStartOfDay(uspZone).toEpochSecond()
    private val today=LocalDate.parse("2026-12-14")
    @Test fun yearsAndNoDatesAreNotGuessed() {
        fun term(label:String)=periodOf(Course(9,label,""))
        assertEquals(Period(2026,0),term("Cálculo (2026)"))
        assertEquals(Period(0,0),term("MAT2021 - Análise"))
        assertEquals(Period(2025,2),term("MAT2000 (2025.2)"))
        assertEquals(Period(2024,1),term("Topologia • 1º semestre de 2024"))
        assertEquals(Period(2024,2),term("Curso (2024/2)"))
        assertEquals(Period(0,0),term("Sem período"))
    }
    @Test fun endOfTermStillOpensTheRightClasses() {
        val a=Course(1,"AAA0123 - Cálculo (2026)","AAA0123-123-2026",date("2026-02-23"),date("2026-07-04"))
        val b=a.copy(id=2,start=date("2026-08-03"),end=date("2026-11-21"))
        val c=b.copy(id=3,code="AAA0123-210-2026")
        val future=a.copy(id=4,start=date("2027-02-20"))
        val courses=listOf(a,future,b,c,Course(7,"Outro",""))
        val terms=groupTerms(courses)
        assertEquals(Period(2026,2),defaultPeriod(terms,today))
        assertEquals(setOf(2L,3L),terms.getValue(Period(2026,2)).map { it.id }.toSet())
        assertEquals(courses.size,terms.values.sumOf { it.size })
        assertEquals(Period(2026,2),defaultPeriod(terms,LocalDate.parse("2027-01-05")))
        assertEquals(Period(2027,1),defaultPeriod(terms,LocalDate.parse("2027-02-20")))
        assertEquals(Period(2026,1),periodOf(a))
        assertEquals(Period(2026,2),periodOf(b))
    }
    @Test fun numericTitlesAndCourseDates() {
        val course=parseCourses("""[{"id":8,"fullname":"4300159 - Física (2023)","shortname":"4300159-101-2023","format":"tiles","startdate":${date("2023-08-08")},"enddate":0}]""").single()
        assertEquals("4300159",course.badge()); assertEquals("Física",course.displayTitle())
        assertEquals(Period(2023,2),periodOf(course));assertEquals("tiles",course.format)
        assertEquals(Period(2022,2),periodOf(course.copy(start=date("2023-01-01")-1)))
    }
    @Test fun repeatedSectionsAndTextSurviveWithoutEmptyNoise() {
        val blocks=parseSections("""[{"id":7,"name":"Geral","summary":"<p>Plano &amp; datas</p>","modules":[]},
            {"id":8,"name":"Geral","modules":[{"id":21,"name":"Quadro","modname":"label","description":"<p>Use a página</p><script>errado</script>"}]},
            {"id":9,"name":"Nova seção","modules":[]},{"id":10,"name":"Oculta","uservisible":false,"modules":[]}]""")
        val rows=projectCourse(11,"Curso",blocks)
        assertEquals(listOf("Plano & datas","Use a página"),rows.map { it.text })
        assertEquals(2,rows.map { it.sectionKey }.distinct().size)
        assertTrue(rows.first().link!!.endsWith("/course/section.php?id=7"))
    }
    @Test fun folderKeepsSafeFilesEvenIfFirstIsNotPdf() {
        val path="https://edisciplinas.usp.br/webservice/pluginfile.php/33/mod_folder/content/0/"
        val s=parseSections("""[{"id":84,"name":"Semana 1","modules":[{"id":1,"name":"Pasta","modname":"folder","contents":[{"filename":"Leia.txt"},{"filename":"A.pdf","fileurl":"${path}A.pdf"},{"fileurl":"https://evil.test/B.pdf"},{"filename":"C.pdf","fileurl":"${path}C.pdf"}]}]}]""")
        val items=projectCourse(8,"Curso",s)
        assertEquals(listOf("Pasta","A.pdf","C.pdf"), items.map { it.title })
        assertEquals(2,items.count { it.pdf!=null });assertEquals(3,items.map { it.id }.distinct().size)
        assertTrue(items.first().link!!.endsWith("/mod/folder/view.php?id=1"))
    }
}
