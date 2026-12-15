package com.tchello.edisciplinas

import java.text.Normalizer
import org.junit.Assert.*
import org.junit.Test

class LibrarySearchTest {
    private val rows = List(513) { i ->
        Entry("$i", "Cálculo", "Seção $i", if (i % 3 == 0) "Álgebra" else "Lei",
            "função · ΟΣ $i" , kind = listOf("assign", "resource", "forum")[i % 3],
            preview = if (i % 5 == 0) "file" else null)
    }
    private val saved = setOf("0", "1", "512")

    @Test fun cancelEvenWhenFilteringSavedWithoutText() {
        var calls = 0
        assertThrows(InterruptedException::class.java) {
            StudyCatalog(rows).search("", saved) { if (++calls == 2) throw InterruptedException() }
        }
    }

    @Test fun typingBackspacingAndReplacingPreserveEveryMatch() {
        val catalog = StudyCatalog(rows)
        val marks = Regex("\\p{M}+")
        fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "")
        val text = rows.map { fold("${it.title} ${it.course} ${it.section} ${it.text}") }
        for (q in listOf("", "g", "geb", "GÉB  cao", "geb cao 3", "geb", "i", "i\t512", "ος", "não", "nao existe", "a", "\u0301")) {
            val terms = fold(q).split(Regex("\\s+"))
            val expected = rows.filterIndexed { i, _ -> terms.all { it in text[i] } }
            assertEquals(q, expected, catalog.search(q))
            assertEquals(q, expected.filter { it.id in saved }, catalog.search(q, saved))
        }
    }
    @Test fun cancelledIndexResumesAndShelvesOverlap() {
        val catalog = StudyCatalog(rows)
        var calls = 0
        assertThrows(InterruptedException::class.java) {
            catalog.search("cal") { if (++calls == 3) throw InterruptedException() }
        }
        assertEquals(rows, catalog.search("cal"))
        val subset = LibraryRows("ei", catalog.search("ei"))
        for (page in listOf(catalog.library, subset)) {
            for (shelf in Shelf.entries) {
                for (stars in listOf(saved, emptySet(), setOf("511"))) {
                    val expected = page.all.filter { shelf.accepts(it) && (shelf != Shelf.SAVED || it.id in stars) }
                    assertEquals(expected, page.rows(shelf, stars) {})
                }
            }
        }
    }

    @Test fun latinAndUnicodePathsAgreeWithOriginalNormalization() {
        val samples = listOf("Café", "Ação", "ÄÖÜ", "ÂéîõÇ", "CaFÉ", "Ação → 綠", "☀️", "Ǝ", "x".repeat(10000) + "FIM")
        val data = samples.map { Entry("same", "", "", "", it) }
        val catalog = StudyCatalog(data)
        val marks = Regex("\\p{M}+")
        fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "")
        for (q in listOf("a", "acao", "afe", "ç", "綠", "☀", "Ǝ", "fim")) {
            val expected = data.filter { fold(q) in fold(it.text) }
            assertEquals(expected, catalog.search(q, setOf("same")))
        }
    }
}
