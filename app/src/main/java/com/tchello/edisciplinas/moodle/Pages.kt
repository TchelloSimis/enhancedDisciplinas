package com.tchello.edisciplinas.moodle

import org.json.JSONObject
import com.tchello.edisciplinas.auth.*

internal data class PageContents(val body:String,val files:List<Attachment>)
internal fun MoodleClient.openPage(token:String,course:Long,module:Long):PageContents {
    require(course>0 && module>0)
    return pageContents(rest(token,"mod_page_get_pages_by_courses","courseids[0]" to course.toString()),course,module)
}

internal fun MoodleClient.pageText(token:String,course:Long,module:Long):String {
    require(course>0 && module>0)
    return pageBody(rest(token,"mod_page_get_pages_by_courses","courseids[0]" to course.toString()),course,module)
}
internal fun pageBody(raw:String,course:Long,module:Long)=pageContents(raw,course,module).body.also { require(it.isNotBlank()) }
internal fun pageContents(raw:String,course:Long,module:Long):PageContents {
    val pages=(decode(raw) as? JSONObject)?.optJSONArray("pages")?:error("Formato de página")
    val row=(0 until pages.length()).mapNotNull {pages.optJSONObject(it)}.single {
        it.optLong("course")==course && it.optLong("coursemodule")==module
    }
    val body=plain(row.opt("content") as? String)
    // Trust only structured Moodle files on the approved endpoint. Never fetch arbitrary HTML images.
    val files=row.optJSONArray("contentfiles")
    val usable=buildList {
        for(i in 0 until (files?.length()?:0)) {
            val f=files?.optJSONObject(i)?:continue
            val raw = f.opt("fileurl") as? String ?: f.opt("url") as? String ?: continue
            val filename = (f.opt("filename") as? String)?.trim()
            val url = previewAddress("page", raw, filename, f.opt("mimetype") as? String) ?: continue
            val name = filename.orEmpty().ifBlank { java.net.URI(url).path.substringAfterLast('/') }
            add(Attachment(name,url))
        }
    }.distinctBy { it.address.substringBefore('?') }
    require(body.isNotBlank() || usable.isNotEmpty())
    return PageContents(body,usable)
}