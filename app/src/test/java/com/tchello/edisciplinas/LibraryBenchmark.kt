package com.tchello.edisciplinas

import java.text.Normalizer
import java.time.*
import java.util.Locale

/** JVM only. Run LibraryBenchmarkKt to compare both revisions in one VM.
 * Each sample gets a fresh catalog. Result order/content checks are outside the timed region. */
object LibraryBenchmark {
    private val now = Instant.parse("2030-01-01T12:00:00Z")
    private val kinds = listOf("resource", "assign", "forum", "page", "file")
    private val rows = List(10000) { i ->
        Entry("$i", "MAT${i % 30}", "Seção ${i % 20}",
            (if (i % 17 == 0) "Álgebra linear" else "Combinatória") + " · Revisão $i",
            "Lista de exercícios com solução e demonstração. ".repeat(4),
            if (i % 5 == 1) now.plusSeconds(i.toLong()) else null,
            kind = kinds[i % 5], modified = (i % 79).toLong())
    }
    private val stars = rows.filterIndexed { i, _ -> i % 23 == 0 }.mapTo(hashSetOf()) { it.id }
    private val queries = (1..7).map { "algebra".take(it) }

    interface Version {
        fun prepare()
        fun search(q: String): List<Entry>
        fun pages(q: String, saved: Set<String>): List<List<Entry>>
        fun snapshot(): Any
    }

    private class Current(rows: List<Entry>) : Version {
        val catalog = StudyCatalog(rows)
        override fun prepare() = catalog.prepareSearch()
        override fun search(q: String) = catalog.search(q)
        override fun pages(q: String, saved: Set<String>): List<List<Entry>> {
            val result = if (q.isEmpty()) catalog.library else LibraryRows(q, search(q))
            return Shelf.entries.map { result.rows(it, saved) {} }
        }
        override fun snapshot() = listOf(catalog.ids, catalog.courses, catalog.byCourse,
            catalog.home(now, stars, true).upcoming, catalog.home(now, stars, true).materials)
    }

    fun compare(before: (List<Entry>) -> Version) {
        val versions = listOf(before, ::Current)
        for (case in listOf("catalog", "catalog+blankPages", "catalog+index+first", "typing", "blankPages", "queryPages")) {
            val times = Array(2) { mutableListOf<Long>() }
            repeat(42) { trial ->
                var expected: Any? = null
                for (side in listOf(trial % 2, 1 - trial % 2)) {
                    val build = versions[side]
                    val catalog = if (case.startsWith("catalog")) null else build(rows)
                    if (case == "typing" || case == "queryPages") catalog!!.prepare()
                    val start = System.nanoTime()
                    val result = when (case) {
                        "catalog" -> build(rows)
                        "catalog+blankPages" -> build(rows).pages("", stars)
                        "catalog+index+first" -> build(rows).search("gebra revisao")
                        "typing" -> queries.map { catalog!!.search(it) }
                        "blankPages" -> catalog!!.pages("", stars)
                        else -> catalog!!.pages("revisao", stars)
                    }
                    val elapsed = System.nanoTime() - start
                    if (trial >= 11) times[side].add(elapsed)
                    val value = if (result is Version) result.snapshot() else result
                    if (expected == null) expected = value else check(expected == value) { case }
                }
            }
            val medians = times.map { it.sorted()[it.size / 2] }
            println("$case n=${times[0].size} medianNs=$medians speedup=${medians[0].toDouble()/medians[1]}")
        }
    }
}

// Frozen Study.kt (041a736b972d) and Library.kt (e3be473b66b0), before this change.
private val marks = Regex("\\p{M}+")
private fun String.foldText() = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(marks, "")
private val spaces = Regex("""\s+""")

private class BeforeCatalog(val entries: List<Entry>) {
    val ids = entries.mapTo(HashSet()) { it.id }
    val byCourse = entries.groupBy { it.course }
    val courses = byCourse.keys.sortedWith(compareBy<String> { it.lowercase(pt) }.thenBy { it })
    private val dates = entries.filter { it.date != null }.sortedBy { it.date }
    private val datesByCourse = dates.groupBy { it.course }
    private val readings = entries.filter { it.date == null && (it.kind==null || it.kind in setOf("resource","file","book","page","url","folder")) }
        .sortedByDescending { it.modified }
    private val index by lazy { entries.map { "${it.title} ${it.course} ${it.section} ${it.text}".foldText() } }
    fun prepareSearch() { index.size }

    fun search(query: String, saved: Set<String>? = null, checkpoint: () -> Unit = {}): List<Entry> {
        if (query.isBlank()) return if (saved == null) entries else entries.filter { it.id in saved }
        val terms = query.trim().foldText().split(spaces)
        val text = index
        return entries.filterIndexed { i, e ->
            if (i % 128 == 0) checkpoint()
            (saved == null || e.id in saved) && terms.all { it in text[i] }
        }
    }
    fun nextFor(course: String, now: Instant): Entry? {
        val today = now.atZone(uspZone).toLocalDate()
        return datesByCourse[course]?.firstOrNull { it.isUpcoming(now,today) }
    }
    fun home(now: Instant, stars: Set<String>, datesFirst: Boolean): HomeRows {
        val today = now.atZone(uspZone).toLocalDate()
        var hasDates = false
        val upcoming = dates.filter { e ->
            val due = e.isUpcoming(now,today)
            if (due) hasDates = true
            due && (datesFirst || e.id !in stars)
        }
        val saved = if (stars.isEmpty()) emptyList() else entries.filter {
            it.id in stars && (!datesFirst || !it.isUpcoming(now,today))
        }
        return HomeRows(upcoming,saved,readings.asSequence().filterNot { it.id in stars }.take(2).toList(),hasDates)
    }
}


private class Baseline(rows: List<Entry>) : LibraryBenchmark.Version {
    val catalog = BeforeCatalog(rows)
    override fun prepare() = catalog.prepareSearch()
    override fun search(q: String) = catalog.search(q)
    override fun pages(q: String, saved: Set<String>) = Shelf.entries.map { filter ->
        if (q.isBlank() && filter == Shelf.ALL) catalog.entries
        else catalog.search(q, if(filter == Shelf.SAVED) saved else null).filter(filter::accepts)
    }
    override fun snapshot(): Any {
        val now = Instant.parse("2030-01-01T12:00:00Z")
        val stars = catalog.entries.filterIndexed { i, _ -> i % 23 == 0 }.mapTo(hashSetOf()) { it.id }
        return listOf(catalog.ids, catalog.courses, catalog.byCourse, catalog.home(now, stars, true).upcoming, catalog.home(now, stars, true).materials)
    }
}
fun main() = LibraryBenchmark.compare(::Baseline)
