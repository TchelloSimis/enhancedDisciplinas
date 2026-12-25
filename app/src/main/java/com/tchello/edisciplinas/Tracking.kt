package com.tchello.edisciplinas

import com.tchello.edisciplinas.moodle.*
import java.security.MessageDigest
import java.util.Base64

internal fun visibleCourses(rows:List<Course>,rules:Map<Long,WatchRule>)=rows.filterNot { rules[it.id]?.hidden==true }
private fun fingerprint(vararg fields:Any?):String {
    val text=fields.joinToString("") { it?.toString()?.let { s->"${s.length}:$s" }?:"-" }
    return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
}
internal fun entrySignals(rows:List<Entry>,kind:WatchKind, rule:WatchRule=WatchRule()):List<Signal> = rows.mapNotNull { e ->
    val category=when(e.kind) {
        "assign","quiz","workshop"->WatchKind.TASK
        "forum"->null
        else->WatchKind.MATERIAL
    }
    if (category != kind || (kind == WatchKind.MATERIAL && !rule.includes(e))) return@mapNotNull null
    if (kind != WatchKind.MATERIAL) return@mapNotNull Signal(kind,e.id,e.title,
        fingerprint(e.title,e.modified,e.text,e.preview,e.date,e.section,e.link),e.id)

    // A section rename is not a change to its contents. Summary titles mirror the heading.
    val file = e.kind == "resource" || e.kind == "file" || e.fileRevision != null || e.fileBytes != null
    val revision = fingerprint(e.title.takeUnless { e.kind == "summary" }, e.modified, e.text, e.preview, e.date, e.link)
    Signal(kind, e.id, e.title, revision, e.id, e.sectionKey,
        fileStamp = if (file) fingerprint(e.modified, e.preview) else null,
        fileRevision = e.fileRevision?.takeIf { it.isNotBlank() }, fileBytes = e.fileBytes)
}
internal fun gradeSignals(report:GradeReport):List<Signal> {
    val duplicates=mutableMapOf<String,Int>()
    return report.items.map { row ->
        val index=duplicates.getOrDefault(row.name,0);duplicates[row.name]=index+1
        Signal(WatchKind.GRADE,fingerprint(row.name,row.courseTotal,index),row.name,fingerprint(row.grade))
    }
}
internal fun MoodleClient.discussionSignals(token:String,courseId:Long,rows:List<Entry>,
                                             resolved: Map<Long, Long>? = null):List<Signal> {
    val forums=rows.filter {it.kind=="forum" && it.courseId==courseId}
    if(forums.isEmpty())return emptyList()
    val directory=resolved ?: forumDirectory(token,courseId)
    return forums.flatMap { forum ->
        val module=checkNotNull(forum.moduleId)
        momentsFor(token,directory.getValue(module)).map { topic ->
            Signal(WatchKind.FORUM,"$module:${topic.id}",topic.title,
                fingerprint(topic.modified,topic.replies,topic.title),forum.id)
        }
    }
}