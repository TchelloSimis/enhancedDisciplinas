package com.tchello.edisciplinas

import com.tchello.edisciplinas.moodle.Course
import java.time.Instant
import java.time.LocalDate

internal data class Period(val year:Int, val half:Int) : Comparable<Period> {
    val label get() = when { year==0 -> "Sem período"; half==0 -> "$year · sem semestre"; else -> "$year.$half" }
    override fun compareTo(other:Period) = compareValuesBy(this,other,Period::year,Period::half)
}
private val explicit = Regex("""(?<![\p{L}\d])((?:19|20)\d\d)[./_-]([12])(?!\d)""")
private val spelled = Regex("""(?i)\b([12])[º°ªo]?\s*sem(?:estre)?\.?\s*(?:de\s*)?((?:19|20)\d\d)\b""")
private val yearOnly = Regex("""(?<![\p{L}\d])((?:19|20)\d\d)(?!\d)""")
private val shortCode = Regex("""^([A-Za-z]{2,5}\d{3,5}|\d{7})(?=[\s/–—-]|$)""")
private val suffix = Regex("""\s*\((?:19|20)\d\d(?:[./][12])?\)\s*$""")
private fun semester(d:LocalDate)=Period(d.year,if(d.monthValue<=6)1 else 2)
internal fun periodOf(c: Course):Period {
    if(c.start>0) runCatching { Instant.ofEpochSecond(c.start).atZone(uspZone).toLocalDate() }.getOrNull()
        ?.takeIf { it.year in 1990..2099 }?.let { return semester(it) }
    val text="${c.title} ${c.code}"
    explicit.find(text)?.destructured?.let { (y,h)-> return Period(y.toInt(),h.toInt()) }
    spelled.find(text)?.destructured?.let { (h,y)-> return Period(y.toInt(),h.toInt()) }
    return Period(yearOnly.findAll(text).map { it.groupValues[1].toInt() }.distinct().singleOrNull() ?: 0,0)
}
internal fun groupTerms(rows:List<Course>) = rows.distinctBy { it.id }.groupBy(::periodOf).toSortedMap(reverseOrder())
internal fun defaultPeriod(terms:Map<Period,List<Course>>, today:LocalDate):Period? {
    val current=semester(today)
    val tomorrow=today.plusDays(1).atStartOfDay(uspZone).toEpochSecond()
    return terms.keys.filter { term ->
        term<=current && term.year!=0 && terms.getValue(term).any { it.start<tomorrow }
    }.maxOrNull() ?: terms.keys.filter { it.year>0 }.minOrNull() ?: terms.keys.firstOrNull()
}
internal fun Course.badge() = shortCode.find(title)?.value ?: shortCode.find(code)?.value ?: code.takeIf { it!=title }.orEmpty()
internal fun Course.displayTitle():String {
    val head=shortCode.find(title)?.value.orEmpty()
    val clean=title.removePrefix(head).trimStart(' ','-','–','—',':')
    return suffix.replace(clean,"").ifBlank { title.ifBlank { code.ifBlank { "Disciplina $id" } } }
}
internal fun courseTitles(courses: List<Course>): Map<Long,String> {
    val names = courses.associate { it.id to listOf(it.badge(),it.displayTitle()).filter(String::isNotBlank).distinct().joinToString(" · ") }
    val repeated = names.values.groupingBy { it }.eachCount()
    return names.mapValues { (id,name) -> if (repeated.getValue(name)>1) "$name · $id" else name }
}

internal fun courseLabels(courses: List<Course>): Map<Long, String> {
    val full = courseTitles(courses)
    val short = courses.associate { it.id to it.badge().ifBlank { it.displayTitle() } }
    val counts = short.values.groupingBy { it }.eachCount()
    return short.mapValues { (id, text) -> if (counts.getValue(text) > 1) full.getValue(id) else text }
}
