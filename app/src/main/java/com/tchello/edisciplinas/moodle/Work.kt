package com.tchello.edisciplinas.moodle

import org.json.JSONObject
import java.time.Instant

internal enum class WorkState(val label:String) {
    NEW("Sem envio"), DRAFT("Rascunho"), SUBMITTED("Entregue"), REOPENED("Reaberta"), UNVERIFIED("Entrega não confirmada")
}
internal data class Attempt(val state:WorkState=WorkState.UNVERIFIED,val editable:Boolean=false,
    val files:List<String> = emptyList(),val changed:Instant?=null,val group:Boolean=false)

internal fun MoodleClient.attempt(token:String,assignment:Long,user:Long):Attempt {
    require(assignment>0 && user>0)
    return parseAttempt(rest(token,"mod_assign_get_submission_status","assignid" to assignment.toString(),"userid" to user.toString()),assignment,user)
}
internal fun parseAttempt(body:String,assignment:Long,user:Long):Attempt {
    val root=decode(body) as? JSONObject ?:return Attempt()
    if(root.has("warnings") && root.optJSONArray("warnings")?.length()!=0)return Attempt()
    val last=root.optJSONObject("lastattempt")?:return Attempt()
    if(last.has("teamsubmission") || last.optLong("submissiongroup",0)>0) return Attempt(group=true)
    val s=last.optJSONObject("submission")
    if(s!=null && (s.opt("userid")?.toString()!=user.toString() ||
        s.has("assignment") && s.opt("assignment")?.toString()!=assignment.toString() ||
        s.has("latest") && s.opt("latest")?.toString()!="1")) return Attempt()
    val editable=last.optLong("timelimit",0)==0L && last.optBoolean("canedit") && !last.optBoolean("locked",true) && last.optBoolean("submissionsenabled")
    val state=when(s?.optString("status")) {
        null -> if(editable && !last.has("submission")) WorkState.NEW else return Attempt()
        "new" -> WorkState.NEW
        "draft" -> WorkState.DRAFT
        "reopened" -> WorkState.REOPENED
        "submitted" -> if(s.optLong("id",0)>0) WorkState.SUBMITTED else return Attempt()
        else -> return Attempt()
    }
    val files=buildList {
        val plugins=s?.optJSONArray("plugins") ?:return@buildList
        for(i in 0 until plugins.length()) {
            val p=plugins.optJSONObject(i) ?:continue
            if(p.optString("type")!="file")continue
            val areas=p.optJSONArray("fileareas")?:continue
            for(j in 0 until areas.length()) {
                val a=areas.optJSONObject(j)?:continue
                if(a.optString("area")!="submission_files")continue
                val entries=a.optJSONArray("files")?:continue
                for(k in 0 until entries.length()) {
                    val name=entries.optJSONObject(k)?.opt("filename") as? String ?:continue
                    if(name.isNotBlank())add(name.take(255))
                }
            }
        }
    }
    val changed=s?.optLong("timemodified")?.takeIf { state!=WorkState.NEW && it in 1L..253402300799L }?.let(Instant::ofEpochSecond)
    return Attempt(state,editable,files,changed)
}