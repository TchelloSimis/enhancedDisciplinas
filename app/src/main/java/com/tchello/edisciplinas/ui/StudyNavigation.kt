package com.tchello.edisciplinas.ui

import com.tchello.edisciplinas.Entry

// One physical pager: Hoje, Disciplinas, Tudo, Salvos, Ajustes.
// Compress only the dock indicator, never the displacement or velocity of a drag.
internal fun dockIndex(page:Int) = if (page <= 2) page else page - 1
internal fun dockPosition(position:Float) = when {
    position < 2f -> position.coerceAtLeast(0f)
    position <= 3f -> 2f
    else -> (position - 1f).coerceAtMost(3f)
}
internal fun dockTarget(tab:Int, from:Int, saved:Boolean) = when(tab) {
    2 -> if (from in 2..3) from else if (saved) 3 else 2
    3 -> 4
    else -> tab
}

// Only settled destinations enter history. Returning to an earlier destination
// unwinds the intervening pages instead of creating a Back loop.
internal fun visitPage(history:List<Int>, page:Int):List<Int> {
    val i=history.indexOf(page)
    return when {
        i<0 -> history+page
        i==history.lastIndex -> history
        else -> history.take(i+1)
    }
}
internal data class CourseGroup(val key:String, val name:String, val entries:List<Entry>)
internal fun groupLibrary(items:List<Entry>):List<CourseGroup> = items.groupBy {
    it.courseId?.let { id -> "course:$id" } ?: "local:${it.course}"
}.map { (key,rows) -> CourseGroup(key, rows.first().course, rows) }
