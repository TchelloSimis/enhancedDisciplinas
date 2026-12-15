package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.moodle.MoodleException.Reason
import org.json.JSONObject
import org.jsoup.Jsoup

internal data class GradeReport(val items: List<GradeItem>)
internal data class GradeItem(val name: String, val grade: String?, val courseTotal: Boolean)

// userId vem da matrícula da conta ativa. No Moodle, zero pode pedir todos os usuários.
internal fun MoodleClient.grades(token: String, courseId: Long, userId: Long): GradeReport {
    if (courseId <= 0 || userId <= 0) throw MoodleException(Reason.INVALID_INPUT)
    return parseGrades(rest(token, "gradereport_user_get_grade_items",
        "courseid" to courseId.toString(), "userid" to userId.toString()), courseId, userId)
}

private fun invalidGrade(): Nothing = throw MoodleException(Reason.INVALID_RESPONSE)

internal fun parseGrades(body: String, courseId: Long, userId: Long): GradeReport {
    val root = decode(body) as? JSONObject ?: invalidGrade()
    if (root.has("error")) throw MoodleException(Reason.SERVER)
    if (root.has("warnings")) {
        val warnings = root.optJSONArray("warnings") ?: invalidGrade()
        if (warnings.length() != 0) throw MoodleException(Reason.SERVER)
    }
    val users = root.optJSONArray("usergrades") ?: invalidGrade()
    if (users.length() != 1) invalidGrade()
    val user = users.optJSONObject(0) ?: invalidGrade()
    if (!user.matchesId("courseid", courseId) || !user.matchesId("userid", userId)) invalidGrade()
    val rows = user.optJSONArray("gradeitems") ?: invalidGrade()
    return GradeReport(buildList {
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: invalidGrade()
            if (row.has("userid") && !row.matchesId("userid", userId)) invalidGrade()
            if (row.has("courseid") && !row.matchesId("courseid", courseId)) invalidGrade()
            // Não expor nem o título se a visibilidade não estiver confirmada.
            if (!row.isFalse("gradeishidden") || !row.absentOrFalse("gradehiddenbydate") ||
                !row.absentOrFalse("hidden") || !row.absentOrFalse("itemhidden")) continue
            val kind = row.opt("itemtype")
            val name = row.gradeText("itemname").ifBlank {
                when (kind) {
                    "course" -> "Total da disciplina"
                    "category" -> "Total da categoria"
                    else -> "Avaliação"
                }
            }
            val grade = if (!row.absentOrFalse("gradeneedsupdate")) null else
                row.gradeText("gradeformatted").takeUnless { it in setOf("", "-", "–", "—") }
            add(GradeItem(name, grade, kind == "course"))
        }
    })
}

private fun JSONObject.matchesId(key: String, expected: Long): Boolean = expected > 0 && when (val id = opt(key)) {
    is Long, is Int, is String -> id.toString() == expected.toString()
    else -> false
}

private fun JSONObject.isFalse(key: String) = when (opt(key)) {
    false, 0, "0", "false" -> true
    else -> false
}
private fun JSONObject.absentOrFalse(key: String) = !has(key) || isFalse(key)

private fun JSONObject.gradeText(key: String): String {
    val value = (opt(key) as? String)?.trim() ?: return ""
    if ('<' !in value && '&' !in value) return value
    val body = Jsoup.parseBodyFragment(value).body()
    body.select("script,style,noscript,iframe,object,[hidden],[style],[aria-hidden=true],.hidden,.dimmed_text,.accesshide,.sr-only,.visually-hidden").remove()
    return body.text().trim()
}
