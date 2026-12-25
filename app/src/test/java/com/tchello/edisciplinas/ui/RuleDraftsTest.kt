package com.tchello.edisciplinas.ui

import com.tchello.edisciplinas.*
import com.tchello.edisciplinas.moodle.Course
import org.junit.Assert.*
import org.junit.Test

class RuleDraftsTest {
    @Test fun failedSaveKeepsBothCoursesAndMatchingReceiptClearsOnlyOne() {
        val first = WatchEdit(WatchRule()).alert(WatchKind.MATERIAL, true).choose(setOf("1:2"), false, setOf("1:2"))
        val second = WatchEdit(WatchRule()).alert(WatchKind.GRADE, true)
        val expected = first.result(setOf("1:2"), true)!!
        val editing = RuleDrafts().edit(1, first).edit(2, second)
        val waiting = editing.start(1, expected)
        assertFalse(waiting.canClose)
        assertEquals(waiting, waiting.edit(1, null))
        assertEquals(editing.edits, waiting.finished(1, null).edits)
        assertEquals(editing.edits, waiting.finished(1, WatchRule()).edits)
        assertEquals(waiting, waiting.finished(2, expected))
        val saved = waiting.finished(1, expected)
        assertTrue(saved.canClose)
        assertEquals(mapOf(2L to second), saved.edits)
        assertTrue(saved.enrolled(setOf(1L)).edits.isEmpty())
    }

    @Test fun sameCodeAndTitleUseOfferingIdentityWhileUniqueCodesStayShort() {
        val first = Course(7, "ABC123 - Teste", "ABC123")
        val rows = listOf(first, first.copy(id = 8), first.copy(id = 9, title = "ABC123 - Outro"), Course(10, "USP987 - Exemplo", "USP987"))
        val labels = courseLabels(rows)
        assertEquals(4, labels.values.toSet().size)
        assertEquals("USP987", labels[10L])
        assertEquals(courseTitles(rows)[8L], labels[8L])
        assertTrue(labels.getValue(8).endsWith("8"))
        assertTrue(labels.getValue(9).contains("Outro"))
    }
}
