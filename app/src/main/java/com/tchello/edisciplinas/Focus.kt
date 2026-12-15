package com.tchello.edisciplinas

internal fun String.isSectionOf(courseId: Long): Boolean {
    val id = substringAfter(':').toLongOrNull() ?: return false
    return id > 0 && this == "$courseId:$id"
}

// The baseline is frozen on opt-in, not replaced by partial or reordered responses.
// Newly visible IDs stay selected implicitly until the picker saves a new snapshot.
internal fun WatchRule.selectedSections(ids: Set<String>): Set<String> =
    if (includeNewTopics) sections + (ids - knownSections) else sections

internal fun WatchRule.includes(e: Entry): Boolean {
    if (hidden) return false
    if (sections.isEmpty() && !includeNewTopics) return true
    if (!e.sectionKey.isSectionOf(e.courseId ?: return false)) return false
    return e.sectionKey in sections || (includeNewTopics && e.sectionKey !in knownSections)
}
internal fun Entry.isReading()=date==null && when(kind){
    "resource","file","book","page","url","folder"->true
    else->false
}

/** A specific course filter narrows the selection; only an explicit All bypasses preferred sources. */
internal fun focusMaterials(rows:List<Entry>,stars:Set<String>,rules:Map<Long,WatchRule>,course:Long?,
                            limit:Int=5,unread:Set<String> = emptySet()):List<Entry> {
    val following=rules.filterValues { !it.hidden && WatchKind.MATERIAL in it.follow }
    val parents=rows.asSequence().filter {it.kind=="file"}.map {it.id.substringBeforeLast(':')}.toHashSet()
    val candidates=rows.asSequence().filter { e ->
        val id=e.courseId?:return@filter false
        e.isReading() && e.id !in stars && e.id !in parents && rules[id]?.hidden!=true && when(course){
            null->following.isEmpty() || following[id]?.includes(e)==true
            0L->true
            else->course==id
        }
    }.sortedWith(compareByDescending<Entry>{it.id in unread}.thenByDescending{it.modified}.thenByDescending{it.moduleId?:0L})
    val groups=candidates.groupBy {it.courseId}.values.map { it.iterator() }
    return buildList {
        do {
            val before=size
            for(g in groups)if(g.hasNext() && size<limit)add(g.next())
        }while(size>before && size<limit)
    }
}