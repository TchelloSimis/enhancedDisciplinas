package com.tchello.edisciplinas.moodle

import org.json.JSONObject
import org.jsoup.Jsoup

internal data class SubmissionTarget(val course: Long, val module: Long, val assignment: Long, val user: Long) {
    init { require(minOf(course, module, assignment, user) > 0) }
}
internal data class SubmissionFile(val name: String, val url: String, val size: Long?, val modified: Long?,
    val area: String, val path: String?, val feedbackPlugin: String? = null, val mime: String? = null) {
    val isCombinedPdf get() = feedbackPlugin == "editpdf" && area in setOf("combined", "download") &&
        name.endsWith(".pdf", ignoreCase = true)
}
internal data class SubmissionText(val raw: String, val format: Long, val field: String) {
    // Keep the original plain display for draft validation. Reading aids (including
    // image descriptions) must never make an otherwise empty draft finalizable.
    val display: String
    val readingText: String
    init {
        if (format == 2L) {
            display = raw
            readingText = raw
        } else {
            val body = Jsoup.parseBodyFragment(raw).body()
            display = body.text()
            body.select("script,style,noscript,iframe,object").remove()
            body.select("img").forEach {
                it.replaceWith(org.jsoup.nodes.TextNode(it.attr("alt").ifBlank { "[Imagem]" }))
            }
            body.select("td,th").forEach { it.appendText(" ") }
            body.select("p,li,div,blockquote,pre,tr,h1,h2,h3,h4,h5,h6").forEach { it.appendText("\n") }
            readingText = body.wholeText().lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")
        }
    }
}
internal data class SubmissionContent(val texts: List<SubmissionText>, val files: List<SubmissionFile>) {
    val empty get() = texts.all { it.raw.isEmpty() } && files.isEmpty()
}
internal data class SubmissionRecord(val id: Long, val number: Long, val state: WorkState, val changed: Long,
    val content: SubmissionContent, val complete: Boolean, val plugins: Set<String>)
internal data class SubmissionHistory(val record: SubmissionRecord, val feedback: SubmissionContent)
internal data class SubmissionRules(val drafts: Boolean, val online: Boolean, val words: Int?,
    val bytes: Int?, val types: List<String>, val due: Long, val revision: Long, val title: String)
internal enum class SubmissionAction(val label: String) {
    DRAFT("Salvar rascunho"), SEND("Entregar agora"), FINAL("Finalizar entrega")
}
internal data class SubmissionView(val target: SubmissionTarget, val current: SubmissionRecord?,
    val instructions: SubmissionContent, val grade: String?, val feedback: SubmissionContent,
    val history: List<SubmissionHistory>, val rules: SubmissionRules?, val blocked: String?) {
    // Never substitute grade.grade (raw score, not necessarily published).
    val displayGrade get() = grade?.takeUnless { it.isBlank() || it in setOf("-", "–", "—", "null") }
    val action get() = when {
        blocked != null || rules == null -> null
        current?.state == WorkState.DRAFT -> SubmissionAction.FINAL
        rules.drafts -> SubmissionAction.DRAFT
        else -> SubmissionAction.SEND
    }
}

private fun JSONObject.number(key: String) = opt(key)?.toString()?.takeIf { it.matches(Regex("0|[1-9][0-9]*")) }?.toLongOrNull()
private fun JSONObject.required(key: String) = requireNotNull(number(key))
private fun JSONObject.flag(key: String) = when (opt(key)?.toString()) {
    "0", "false" -> false
    "1", "true" -> true
    else -> error("Indicador ausente")
}
private fun JSONObject.rows(key: String): List<JSONObject> {
    if (!has(key)) return emptyList()
    val array = getJSONArray(key)
    return List(array.length()) { array.getJSONObject(it) }
}
private fun JSONObject.clean() = optJSONArray("warnings")?.length() == 0
private fun JSONObject.string(key: String) = requireNotNull(opt(key) as? String)
private fun JSONObject.files(key: String, area: String, feedbackPlugin: String? = null) = rows(key).map {
    // Alternate exporter URLs are for reading feedback only. A missing submission
    // fileurl must still prevent a draft from being finalized.
    val address = it.opt("fileurl") as? String ?: (it.opt("url") as? String).takeIf { feedbackPlugin != null }
    SubmissionFile(it.string("filename"), address.orEmpty(), it.number("filesize"),
        it.number("timemodified"), area, it.opt("filepath") as? String, feedbackPlugin, it.opt("mimetype") as? String)
}
private fun List<JSONObject>.content(feedback: Boolean = false) = SubmissionContent(
    flatMap { p -> p.rows("editorfields").map {
        SubmissionText(it.string("text"), it.required("format"), it.string("name"))
    } }, flatMap { p ->
        val plugin = if (feedback) p.opt("type") as? String else null
        p.rows("fileareas").flatMap { it.files("files", it.string("area"), plugin) }
    }
)

private fun JSONObject.record(t: SubmissionTarget, latest: Boolean, team: Boolean = false): SubmissionRecord {
    require(!has("assignment") || required("assignment") == t.assignment)
    require(if (team) required("groupid") > 0 && required("userid") == 0L
        else required("userid") == t.user && required("groupid") == 0L)
    if (latest && has("latest")) require(required("latest") == 1L)
    val plugins = rows("plugins")
    val kinds = plugins.map { it.string("type") }
    val complete = has("plugins") && kinds.distinct().size == kinds.size && plugins.all { p ->
        val area = p.rows("fileareas").singleOrNull()
        when (p.string("type")) {
            "file" -> area?.optString("area") == "submission_files" && area.has("files") && p.rows("editorfields").isEmpty()
            "onlinetext" -> area?.optString("area") == "submissions_onlinetext" && area.has("files") &&
                p.rows("editorfields").singleOrNull()?.optString("name") == "onlinetext"
            "comments" -> p.rows("fileareas").isEmpty() && p.rows("editorfields").isEmpty()
            else -> false
        }
    }
    val state = when (string("status")) {
        "new" -> WorkState.NEW
        "draft" -> WorkState.DRAFT
        "submitted" -> WorkState.SUBMITTED
        "reopened" -> WorkState.REOPENED
        else -> WorkState.UNVERIFIED
    }
    return SubmissionRecord(required("id").also { require(it > 0) }, required("attemptnumber"), state,
        required("timemodified"), plugins.content(), complete, kinds.toSet())
}

internal const val SUBMISSION_LIMIT = 16 * 1024 * 1024
private fun JSONObject.rules(t: SubmissionTarget): SubmissionRules {
    require(clean())
    val course = rows("courses").single { it.required("id") == t.course }
    val a = course.rows("assignments").single { it.required("id") == t.assignment }
    require(a.required("cmid") == t.module && a.required("course") == t.course)
    require(!a.flag("nosubmissions") && !a.flag("teamsubmission") && !a.flag("requiresubmissionstatement"))
    require(!a.has("submissionstatement") && a.required("timelimit") == 0L)
    val plugins = a.rows("configs").filter { it.string("subtype") != "assignfeedback" }.groupBy {
        require(it.string("subtype") == "assignsubmission")
        it.string("plugin").also { name -> require(name in setOf("file", "onlinetext", "comments")) }
    }.mapValues { (_, rows) ->
        val settings = rows.associate { it.string("name") to it.string("value") }
        require(settings.size == rows.size && settings["enabled"] == "1")
        settings
    }
    val online = plugins["onlinetext"]
    val words = when (online?.get("wordlimitenabled")) {
        "1" -> online.getValue("wordlimit").toInt().also { require(it > 0) }
        "0" -> null
        else -> { require(online == null); null }
    }
    val file = plugins["file"]
    require(file != null || online != null)
    val bytes = file?.let {
        require(it.getValue("maxfilesubmissions").toInt() > 0)
        it.getValue("maxsubmissionsizebytes").toLong().also { n -> require(n > 0) }.coerceAtMost(SUBMISSION_LIMIT.toLong()).toInt()
    }
    val types = file?.getValue("filetypeslist")?.trim()?.lowercase().orEmpty().let {
        if (it.isEmpty() || it == "*") emptyList() else it.split(Regex("[,\\s]+")).onEach { ext ->
            require(ext.matches(Regex("[.][a-z0-9]+")))
        }
    }
    return SubmissionRules(a.flag("submissiondrafts"), online != null, words, bytes, types,
        a.required("duedate"), a.required("timemodified"), Jsoup.parseBodyFragment(a.string("name")).text())
}

internal fun submissionView(t: SubmissionTarget, settings: String?, status: String): SubmissionView {
    val root = decode(status) as JSONObject
    require(root.clean())
    val last = root.getJSONObject("lastattempt")
    val team = last.has("teamsubmission") || last.has("submissiongroup")
    val key = if (last.has("teamsubmission")) "teamsubmission" else "submission"
    val s = if (last.has(key)) last.getJSONObject(key).record(t, true, key == "teamsubmission") else null
    val f = root.optJSONObject("feedback")
    val grade = f?.optJSONObject("grade")
    if (grade != null) require(grade.required("userid") == t.user && (!grade.has("assignment") || grade.required("assignment") == t.assignment))
    val data = root.optJSONObject("assignmentdata") ?: JSONObject()
    val files = data.optJSONObject("attachments") ?: JSONObject()
    val instructions = SubmissionContent(listOfNotNull((data.opt("activity") as? String)?.let {
        SubmissionText(it, data.number("activityformat") ?: 1L, "activity")
    }), files.files("intro", "introattachment") + files.files("activity", "activityattachment"))
    val history = root.rows("previousattempts").mapNotNull { row ->
        val old = row.optJSONObject("submission") ?: return@mapNotNull null
        if (team && old.number("userid") != t.user) return@mapNotNull null
        SubmissionHistory(old.record(t, false), row.rows("feedbackplugins").content(feedback = true))
    }
    val rules = try {
        settings?.let { (decode(it) as JSONObject).rules(t) }
    } catch (error: Exception) {
        if (error is MoodleException && error.reason == MoodleException.Reason.AUTHENTICATION) throw error
        null
    }
    val allowed = runCatching {
        last.flag("submissionsenabled") && !last.flag("locked") && !last.flag("graded") && last.flag("canedit") &&
            last.flag("caneditowner") && last.required("timelimit") == 0L &&
            // No user_flags row: get_assign_submission_status_renderable returns an explicit null.
            last.has("extensionduedate") && (last.isNull("extensionduedate") || last.number("extensionduedate") == 0L) &&
            last.flag("cansubmit") == (s?.state == WorkState.DRAFT)
    }.getOrDefault(false)
    val blocked = when {
        team -> "Entrega em grupo: apenas consulta."
        s?.state == WorkState.SUBMITTED -> WorkState.SUBMITTED.label
        s?.state == WorkState.REOPENED || history.isNotEmpty() || (s != null && s.number != 0L) -> "Nova tentativa: apenas consulta."
        rules == null -> "Confira as condições de entrega no portal."
        !allowed -> "O Moodle não liberou o envio."
        s != null && (!s.complete || s.state == WorkState.UNVERIFIED ||
            ("file" in s.plugins) != (rules.bytes != null) || ("onlinetext" in s.plugins) != rules.online) -> "Não foi possível conferir todo o envio. Apenas consulta."
        s?.state == WorkState.DRAFT && (!rules.drafts || s.content.empty ||
            s.content.texts.any { it.raw.isNotEmpty() && it.display.isBlank() } ||
            s.content.files.any { it.name.isBlank() || it.size == null || it.url.isBlank() }) -> "Não é possível finalizar este rascunho."
        s?.state == WorkState.NEW && !s.content.empty -> "Já existe conteúdo. Nada será substituído."
        else -> null
    }
    return SubmissionView(t, s, instructions, f?.let { Jsoup.parseBodyFragment(it.optString("gradefordisplay")).text() },
        (f?.rows("plugins") ?: emptyList()).content(feedback = true), history, rules, blocked)
}
