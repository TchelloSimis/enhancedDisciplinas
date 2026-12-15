package com.tchello.edisciplinas

import com.tchello.edisciplinas.moodle.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant
import java.nio.file.Files

class FastIndexTest {
    private val course=Course(42,"EXA1234 - Conteúdo", "A", 1700000000,1710000000,"tiles")
    private val account=Enrollment(123,listOf(course))
    private val entry=Entry("usp:42:1","A","Seção","Aula","ç".repeat(67000),Instant.ofEpochSecond(1700000031),
        link="https://edisciplinas.usp.br/mod/assign/view.php?id=1",kind="assign",courseId=42,sectionKey="42:3",modified=54,moduleId=1,assignmentId=81)
    private fun temp(test:(File)->Unit) {
        val root=Files.createTempDirectory("campus").toFile()
        try { test(root) } finally {root.deleteRecursively()}
    }
    @Test fun restartKeepsOnlyOwnedCourseData()=temp { dir ->
        val db=FastIndex(dir,"first");db.saveEnrollment(account);db.saveCourse(123,course,listOf(entry))
        val again=FastIndex(dir,"first");assertEquals(account,again.enrollment());assertEquals(listOf(entry),again.course(123,course))
        assertNull(again.course(111,course));assertNull(again.course(123,course.copy(code="B")))
        assertNull(FastIndex(dir,"other").enrollment());assertNull(FastIndex(dir,"other").course(123,course))
        assertTrue(dir.listFiles()!!.none { "Conteúdo" in it.readBytes().decodeToString() || "Aula" in it.readBytes().decodeToString() })
    }
    @Test fun noStaleWritesAfterClear()=temp { dir ->
        val db=FastIndex(dir,"a");db.saveEnrollment(account);db.saveCourse(123,course,emptyList());assertTrue(db.course(123,course)!!.isEmpty())
        db.clear();db.saveEnrollment(account);db.saveCourse(123,course,listOf(entry));assertNull(FastIndex(dir,"a").enrollment());assertNull(db.course(123,course))
    }
    @Test fun failsClosedOnCorruptOrSwappedData()=temp { dir ->
        val db=FastIndex(dir,"a");db.saveEnrollment(account);db.saveCourse(123,course,listOf(entry));val files=dir.listFiles()!!;assertEquals(2,files.size)
        val a=files[0].readBytes();files[0].writeBytes(files[1].readBytes());files[1].writeBytes(a);assertNull(db.enrollment());assertNull(db.course(123,course))
        db.saveEnrollment(account);dir.listFiles()!!.forEach { it.appendBytes(byteArrayOf(7)) };assertNull(db.enrollment())
    }
    @Test fun ttlDoesNotSlideOnReadOrClockReversal()=temp { dir ->
        var now=100000000L;val db=FastIndex(dir,"test"){now};db.saveEnrollment(account);db.saveCourse(123,course,listOf(entry));now+=60000;assertEquals(account,db.enrollment());now+=8L*86400000
        assertNull(db.enrollment());assertNull(db.course(123,course));db.saveEnrollment(account);now-=86400000;assertNull(db.enrollment())
    }
    @Test fun revokedOrMismatchedCoursesCannotBeRehydrated()=temp { dir ->
        val db=FastIndex(dir,"test");db.saveCourse(123,course,listOf(entry));db.forget(123,42);assertNull(db.course(123,course))
        db.saveCourse(123,course,listOf(entry.copy(courseId=43)));assertNull(db.course(123,course))
    }
}
