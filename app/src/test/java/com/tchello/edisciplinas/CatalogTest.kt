package com.tchello.edisciplinas

import org.junit.Test
import org.junit.Assert.*
import java.time.*
import java.text.Normalizer
import java.util.Locale

class CatalogTest {
    private val now = Instant.parse("2030-01-01T15:00:00Z")
    private val rows = List(2000) { i ->
        val name = if (i%17==0) "Álgebra linear" else "Combinatória"
        Entry(i.toString(),"MAT"+i.rem(30).toString().padStart(4,'0'),"Calendário importado",
            "$name · Revisão da lista de exercícios ${i.toString().padStart(4,'0')}","",now.plusSeconds(3600L*i))
    }
    @Test fun savedSubsetAndMultipleTerms() {
        val index = StudyCatalog(rows)
        assertSame(rows,index.search("   "))
        assertEquals(listOf(rows[17]),index.search("  ALGeBra \t MAT0017   revisao",setOf("1","17")))
        assertEquals(emptyList<Entry>(),index.search("", emptySet()))
        assertEquals(rows.filterIndexed { i,_ -> i%17==0 },index.search("algebra"))
    }
    @Test fun replacementWithSameId() {
        val a = StudyCatalog(rows.take(1)); val b = StudyCatalog(listOf(rows.first().copy(title="Geometria")))
        assertEquals(1,a.search("algebra").size); assertTrue(b.search("algebra").isEmpty())
        assertEquals(1,b.search("GEOMETRIA").size)
    }
    @Test fun linearGroupingAndTime() {
        val data = StudyCatalog(rows.reversed())
        assertEquals(30,data.byCourse.size); assertEquals(rows.first(),data.nextFor("MAT0000",now))
        assertEquals(rows[30],data.nextFor("MAT0000",now.plusSeconds(1)))
        val stars = rows.map { it.id }.toSet()
        val first = data.home(now,stars,true)
        assertEquals(rows,first.upcoming);assertTrue(first.saved.isEmpty())
        val pinned = data.home(now,stars,false)
        assertEquals(rows.reversed(),pinned.saved);assertTrue(pinned.upcoming.isEmpty())
        assertEquals(2000,data.ids.size)
    }
    @Test fun dayBoundaryAndMaterials() {
        val event=rows.first().copy(date=Instant.parse("2030-01-01T03:00:00Z"),allDay=true)
        val note=rows[1].copy(date=null)
        val catalog=StudyCatalog(listOf(event,note))
        assertEquals(event,catalog.nextFor(event.course,now))
        assertNull(catalog.nextFor(event.course,Instant.parse("2030-01-02T03:00:00Z")))
        assertEquals(listOf(note),catalog.home(now,emptySet(),true).materials)
        assertTrue(catalog.home(now,setOf(note.id),true).materials.isEmpty())
    }
    // Exact alpha01 normalization, scanning and result ordering, retained only for parity and cost checks.
    private val marks = Regex("\\p{M}+")
    private fun String.foldText() = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(marks, "")
    private fun legacy(query:String): List<Entry> {
        val terms = query.trim().foldText().split(Regex("\\s+"))
        return rows.filter { e ->
            val index = "${e.title} ${e.course} ${e.section} ${e.text}".foldText()
            terms.all { it in index }
        }
    }
    @Test fun typingParityAndCost() {
        val catalog=StudyCatalog(rows)
        val queries=(1..7).map { "algebra".take(it) }
        fun batch(f:(String)->List<Entry>)=queries.map(f)
        repeat(3) { assertEquals(batch(::legacy),batch { catalog.search(it) }) }
        val before=mutableListOf<Long>(); val after=mutableListOf<Long>()
        repeat(15) { i ->
            fun timed(output:MutableList<Long>, f:(String)->List<Entry>): List<List<Entry>> {
                val start=System.nanoTime();val result=batch(f);output.add(System.nanoTime()-start);return result
            }
            if(i%2==0) assertEquals(timed(before,::legacy),timed(after){catalog.search(it)})
            else assertEquals(timed(after){catalog.search(it)},timed(before,::legacy))
        }
        println("TYPING_7_2000_NS old=$before new=$after")
    }
}
