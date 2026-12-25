package com.tchello.edisciplinas

import java.text.Normalizer
import java.time.*
import java.util.Locale

enum class Shelf(val label:String) {
    ALL("Tudo"), SAVED("Salvos"), FILES("Arquivos"), TASKS("Tarefas"), FORUMS("Fóruns");
    fun accepts(e:Entry)=when(this) {
        ALL,SAVED->true
        FILES->e.preview!=null || e.kind=="resource" || e.kind=="file" || e.kind=="folder"
        TASKS->e.kind=="assign"
        FORUMS->e.kind=="forum"
    }
}

enum class Start(val label: String) {
    TODAY("Hoje"), COURSES("Disciplinas"), LIBRARY("Biblioteca"), LAST("Última aba de estudo");
    fun page(last: Int) = if (this == LAST) last.takeIf { it in 0..2 } ?: 0 else ordinal
    companion object { fun from(key: String?) = entries.find { it.name == key } ?: TODAY }
}

data class Entry(val id: String, val course: String, val section: String, val title: String,
    val text: String, val date: Instant? = null, val allDay: Boolean = false, val link: String? = null,
    val pdf: String? = null, val kind: String? = null,
    val courseId:Long? = null, val sectionKey:String = section, val indent:Int = 0, val modified:Long = 0,
    val moduleId:Long? = null, val assignmentId:Long? = null, val preview:String? = pdf,
    val fileRevision:String? = null, val fileBytes:Long? = null)

val uspZone: ZoneId = ZoneId.of("America/Sao_Paulo")
val pt = Locale.forLanguageTag("pt-BR")
private val marks = Regex("\\p{M}+")
// Latin-1 decomposes to one non-mark character per input character. Keep full Unicode
// lowercasing for other scripts (including contextual sigma) and decomposed accents.
private val latin by lazy {
    CharArray(256) { i ->
        Normalizer.normalize(i.toChar().lowercase(Locale.ROOT), Normalizer.Form.NFD).first()
    }
}
private fun String.foldText() = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(marks, "")

// Reuse one buffer during construction instead of concatenating, lowercasing and
// decomposing a full temporary string per row. No buffer retained by the catalog.
private class IndexBuffer {
    private val table = latin
    private var buffer = CharArray(256)
    private var size = 0

    private fun append(field: String): Boolean {
        for (ch in field) {
            if (ch.code >= table.size) return false
            buffer[size++] = table[ch.code]
        }
        buffer[size++] = ' '
        return true
    }

    fun fold(e: Entry): String {
        size = 0
        val length = e.title.length + e.course.length + e.section.length + e.text.length + 4
        if (buffer.size < length) buffer = CharArray(length)
        return if (append(e.title) && append(e.course) && append(e.section) && append(e.text)) {
            buffer.concatToString(0, size - 1)
        } else "${e.title} ${e.course} ${e.section} ${e.text}".foldText()
    }
}
private val spaces = Regex("""\s+""")

internal fun Entry.isUpcoming(now: Instant, today: LocalDate): Boolean = date != null &&
    if (allDay) date.atZone(uspZone).toLocalDate() >= today else date >= now

class HomeRows(val upcoming: List<Entry>, val saved: List<Entry>, val materials: List<Entry>, val hasDates: Boolean)

private fun savedRows(rows: List<Entry>, saved: Set<String>, checkpoint: () -> Unit): List<Entry> {
    if (saved.isEmpty()) return emptyList()
    return rows.filterIndexed { i, e ->
        if (i % 128 == 0) checkpoint()
        e.id in saved
    }
}

// Group tabs during catalog creation, or on first type tab for search results. An assignment
// with a preview can belong to both FILES and TASKS. Never cache mutable favourites.
internal class LibraryRows(val query: String, val all: List<Entry>, initial: Types? = null) {
    internal class Types {
        val files = ArrayList<Entry>()
        val tasks = ArrayList<Entry>()
        val forums = ArrayList<Entry>()

        fun add(e: Entry) {
            if (Shelf.FILES.accepts(e)) files.add(e)
            if (Shelf.TASKS.accepts(e)) tasks.add(e)
            if (Shelf.FORUMS.accepts(e)) forums.add(e)
        }
    }
    @Volatile private var types: Types? = initial

    fun ready(shelf: Shelf): List<Entry>? = when (shelf) {
        Shelf.ALL -> all
        Shelf.SAVED -> null
        Shelf.FILES -> types?.files
        Shelf.TASKS -> types?.tasks
        Shelf.FORUMS -> types?.forums
    }

    fun rows(shelf: Shelf, saved: Set<String>, checkpoint: () -> Unit): List<Entry> {
        if (shelf == Shelf.SAVED) return savedRows(all, saved, checkpoint)
        ready(shelf)?.let { return it }
        synchronized(this) {
            if (types == null) {
                val groups = Types()
                all.forEachIndexed { i, e ->
                    if (i % 128 == 0) checkpoint()
                    groups.add(e)
                }
                types = groups
            }
        }
        return checkNotNull(ready(shelf))
    }
}

/** One snapshot per import. The currently displayed dataset owns its index, not a global cache. */
class StudyCatalog(val entries: List<Entry>) {
    val ids = HashSet<String>(entries.size + entries.size / 3 + 1)
    val byCourse: Map<String, List<Entry>>
    private val dates = ArrayList<Entry>()
    private val readings = ArrayList<Entry>()

    internal val library: LibraryRows

    init {
        val types = LibraryRows.Types()
        val groups = linkedMapOf<String, MutableList<Entry>>()
        for (e in entries) {
            if (e.kind != null || e.preview != null) types.add(e)
            ids.add(e.id)
            groups.getOrPut(e.course) { ArrayList() }.add(e)
            if (e.date != null) dates.add(e)
            else when (e.kind) {
                null, "resource", "file", "book", "page", "url", "folder" -> readings.add(e)
            }
        }
        library = LibraryRows("", entries, types)
        byCourse = groups
        dates.sortBy { it.date }
        readings.sortByDescending { it.modified }
    }
    val courses = byCourse.keys.sortedWith(compareBy<String> { it.lowercase(pt) }.thenBy { it })
    private val datesByCourse = dates.groupBy { it.course }

    // Resume a cancelled index build at the first unfinished row. Never publish a partial index.
    private val data = if (entries is RandomAccess) entries else entries.toList()
    private val text by lazy { arrayOfNulls<String>(data.size) }
    private var indexed = 0
    private fun index(checkpoint: () -> Unit): Array<String?> = synchronized(text) {
        if (indexed == data.size) return@synchronized text
        val buffer = IndexBuffer()
        while (indexed < data.size) {
            if (indexed % 128 == 0) checkpoint()
            text[indexed] = buffer.fold(data[indexed])
            indexed++
        }
        text
    }
    fun prepareSearch() { index {} }

    // One immutable candidate set per snapshot. Only a stricter query may reuse it;
    // favourites are always applied against the caller's current selection.
    private class Matches(
        val query: String, val positions: IntArray, override val size: Int, private val data: List<Entry>
    ) : AbstractList<Entry>(), RandomAccess {
        override fun get(index: Int): Entry {
            if (index !in indices) throw IndexOutOfBoundsException(index.toString())
            return data[positions[index]]
        }
    }
    @Volatile private var last: Matches? = null

    fun search(query: String, saved: Set<String>? = null, checkpoint: () -> Unit = {}): List<Entry> {
        if (query.isBlank()) return if (saved == null) entries else savedRows(entries, saved, checkpoint)
        val key = query.trim().foldText()
        val terms = key.split(spaces)
        val source = last?.takeIf { key.startsWith(it.query) }
        val count = source?.size ?: entries.size
        val index = index(checkpoint)
        var positions = IntArray(if (saved == null) count else minOf(saved.size, count))
        var hits = 0
        for (j in 0 until count) {
            if (j % 128 == 0) checkpoint()
            val i = source?.positions?.get(j) ?: j
            if (saved != null && data[i].id !in saved) continue
            val row = index[i]!!
            var t = terms.lastIndex
            while (t >= 0 && terms[t] in row) t--
            if (t < 0) {
                // Duplicate ids are allowed; a saved set need not bound the result count.
                if (hits == positions.size) positions = positions.copyOf(minOf(count, hits * 2 + 1))
                positions[hits++] = i
            }
        }
        val result = Matches(key, positions, hits, data)
        if (saved == null) last = result
        return result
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

fun examples(today: LocalDate): List<Entry> {
    fun at(days: Long, hour: Int, minute: Int = 0) = today.plusDays(days).atTime(hour,minute).atZone(uspZone).toInstant()
    val graphs = "Combinatória"
    val linear = "Álgebra Linear"
    val galois = "Teoria de Galois"
    return listOf(
        Entry("a1", graphs, "Coloração de grafos", "Lista 4 · Grafos planares", "Prove que todo grafo planar simples e não vazio tem um vértice de grau no máximo cinco. Use esse resultado para obter uma coloração com seis cores.\n\nPara pensar: onde o argumento deixa de funcionar com cinco cores?", at(1,23,59)),
        Entry("a2", linear, "Operadores", "Seminário de diagonalização", "Apresente uma matriz real que tenha dois autovalores distintos e não seja diagonalizável. Justifique a dimensão escolhida.", at(3,14)),
        Entry("a3", galois, "Extensões", "Lista 6 · Extensões normais", "Encontre o corpo de decomposição de x³ − 2 sobre os racionais. Qual é o grau dessa extensão?", at(6,18)),
        Entry("t1", linear, "Operadores", "Autovalores e autovetores", "Se T(v) = λv e v é não nulo, dizemos que v é um autovetor de T associado ao autovalor λ.\n\nExercício\n\nPara T(x, y) = (2x + y, 2y), encontre o autoespaço de 2. Existe uma base de autovetores?"),
        Entry("t2", graphs, "Coloração de grafos", "A fórmula de Euler", "Em um grafo plano conexo com v vértices, a arestas e f faces, vale v − a + f = 2. A face externa também entra na contagem.\n\nTeste a identidade no desenho de um cubo. Depois, remova uma aresta de um ciclo. O que acontece com o número de faces?"),
        Entry("t3", galois, "Extensões", "Corpos de decomposição", "Fixado um fecho algébrico, o corpo de decomposição de um polinômio é a extensão gerada por todas as suas raízes.\n\nCompare x² − 2 e x³ − 2 sobre os racionais."),
        Entry("t4", linear, "Espaços vetoriais", "Lista 2 · Bases e dimensão", "Mostre que toda família linearmente independente de n vetores em um espaço de dimensão n é uma base. Explique em qual passo a dimensão finita é usada.")
    )
}