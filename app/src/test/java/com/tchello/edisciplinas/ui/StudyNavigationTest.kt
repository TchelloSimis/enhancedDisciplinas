package com.tchello.edisciplinas.ui

import com.tchello.edisciplinas.Entry
import org.junit.Assert.*
import org.junit.Test

class StudyNavigationTest {
    @Test fun physicalPagesKeepTheirGesturesAndShareOnlyTheLibraryIcon() {
        assertEquals(listOf(0,1,2,2,3),(0..4).map(::dockIndex))
        assertEquals(2f,dockPosition(2.75f),0f)
        assertEquals(2.25f,dockPosition(3.25f),0f)
        assertEquals(1.75f,dockPosition(1.75f),0f)
        assertEquals(4,dockTarget(3,2,false))
        assertEquals(3,dockTarget(2,4,true))
        assertEquals(2,dockTarget(2,2,true))
        assertEquals(3,dockTarget(2,3,false))
    }
    @Test fun backUnwindsOnlyVisitedScreensWithoutCycles() {
        val path=listOf(0,1,2,3,4).fold(emptyList<Int>(),::visitPage)
        assertEquals(listOf(0,1,2,3),visitPage(path,3))
        assertEquals(path,visitPage(path,4))
        assertEquals(listOf(0,1),visitPage(path,1))
        assertEquals(listOf(2,4),visitPage(listOf(2),4))
        assertEquals(listOf(0),visitPage(path,0))
    }
    @Test fun groupsKeepStableCourseIdentityEvenForHomonyms() {
        fun entry(id:String,course:Long?)=Entry(id,"Nome igual","Aula",id,"",courseId=course)
        val rows=listOf(entry("a",21),entry("b",22),entry("c",21),entry("d",null))
        val grouped=groupLibrary(rows)
        assertEquals(listOf(listOf("a","c"),listOf("b"),listOf("d")),grouped.map{ g->g.entries.map{it.id} })
        assertEquals(3,grouped.map {it.key}.toSet().size)
        assertTrue(groupLibrary(emptyList()).isEmpty())
    }
}
