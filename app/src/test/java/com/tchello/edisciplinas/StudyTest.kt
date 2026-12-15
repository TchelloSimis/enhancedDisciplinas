package com.tchello.edisciplinas

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class StudyTest {
    private val day = LocalDate.of(2026,12,31)
    private val items = examples(day)
    private val catalog = StudyCatalog(items)
    @Test fun coldStart() {
        assertEquals(2, Start.from("LIBRARY").page(1))
        assertEquals(1, Start.LAST.page(1))
        assertEquals(0, Start.LAST.page(3))
        assertEquals(0, Start.from("invalid").page(2))
    }
    @Test fun searchAcrossFields() {
        assertEquals(listOf("t1"), catalog.search("ÁLGEBRA  autoespaco").map { it.id })
        assertTrue(catalog.search("inexistente").isEmpty())
        assertEquals(items, catalog.search("  "))
    }
    @Test fun orderingAndCutoff() {
        val now = items.first().date!!
        fun List<Entry>.nextEvents(at:Instant) = StudyCatalog(this).home(at, emptySet(),true).upcoming
        assertEquals(listOf("a1", "a2", "a3"), items.reversed().nextEvents(now).map { it.id })
        assertEquals("a2", items.nextEvents(now.plusSeconds(1)).first().id)
        assertEquals(2027, now.atZone(uspZone).year)
    }
}
