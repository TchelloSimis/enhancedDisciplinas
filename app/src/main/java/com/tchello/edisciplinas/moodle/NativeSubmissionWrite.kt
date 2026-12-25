package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.auth.SITE
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal class SubmissionUpload(val name: String, val bytes: ByteArray)
internal class SubmissionInput(val text: String = "", val file: SubmissionUpload? = null) {
    fun problem(view: SubmissionView): String? {
        val rules = view.rules ?: return "Regras indisponíveis."
        if (view.action == null) return "Envio indisponível."
        if (view.action == SubmissionAction.FINAL) return if (text.isEmpty() && file == null) null else "Há alterações locais."
        if (text.isNotEmpty()) {
            if (!rules.online || text.isBlank() || text.length > 50000 || '\u0000' in text || text.toByteArray().decodeToString() != text)
                return "Use texto simples, até 50 mil caracteres."
            if (rules.words != null && text.trim().split(Regex("\\s+")).size > rules.words)
                return "O texto excede o limite de palavras."
        }
        if (file != null) {
            if (rules.bytes == null || file.bytes.size !in 1..rules.bytes) return "Arquivo vazio ou acima do limite."
            if (!file.name.matches(Regex("[\\p{L}\\p{N}][\\p{L}\\p{N} ._()-]{0,149}")) || file.name.endsWith(' ') ||
                file.name.endsWith('.') || ".." in file.name || file.name.toByteArray().size > 255)
                return "Renomeie o arquivo usando letras, números, espaços, ponto, hífen ou sublinhado."
            if (rules.types.isNotEmpty() && rules.types.none { file.name.endsWith(it, true) }) return "Extensão não aceita."
        }
        return if (file == null && text.isEmpty()) "Inclua conteúdo para continuar." else null
    }
}

internal fun MoodleClient.submission(token: String, target: SubmissionTarget): SubmissionView {
    val config = try {
        rest(token, "mod_assign_get_assignments", "courseids[0]" to target.course.toString())
    } catch (e: MoodleException) {
        if (e.reason == MoodleException.Reason.AUTHENTICATION) throw e
        null // The student's status can still be read, never changed.
    }
    val status = rest(token, "mod_assign_get_submission_status", "assignid" to target.assignment.toString(),
        "userid" to target.user.toString(), "moodlewssettingraw" to "1", "moodlewssettingfileurl" to "0")
    return submissionView(target, config, status)
}

private fun MoodleClient.upload(token: String, user: Long, file: SubmissionUpload, active: () -> Boolean): String {
    require(token.matches(Regex("[a-zA-Z0-9]{1,1024}")))
    val boundary = "Moodle-${UUID.randomUUID()}"
    val prefix = buildString {
        fun field(key: String, value: String) {
            append("--$boundary\r\nContent-Disposition: form-data; name=\"$key\"\r\n\r\n$value\r\n")
        }
        field("token", token)
        field("itemid", "0")
        field("filepath", "/")
        append("--$boundary\r\nContent-Disposition: form-data; name=\"file_1\"; filename=\"${file.name}\"\r\n")
        append("Content-Type: application/octet-stream\r\n\r\n")
    }.toByteArray()
    val suffix = "\r\n--$boundary--\r\n".toByteArray()
    check(active())
    val connection = open(URL("$SITE/webservice/upload.php"))
    try {
        with(connection) {
            requestMethod = "POST"
            instanceFollowRedirects = false
            useCaches = false
            doOutput = true
            connectTimeout = 10000
            readTimeout = 30000
            setRequestProperty("Cache-Control", "no-store")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setFixedLengthStreamingMode(prefix.size + file.bytes.size + suffix.size)
            check(active())
            outputStream.use { out ->
                check(active())
                out.write(prefix)
                check(active())
                out.write(file.bytes)
                check(active())
                out.write(suffix)
            }
            check(responseCode == 200 && contentLengthLong <= 65536)
            val result = ByteArrayOutputStream()
            inputStream.use { input ->
                val buffer = ByteArray(4096)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(result.size() + n <= 65536)
                    result.write(buffer, 0, n)
                }
            }
            check(contentLengthLong < 0 || contentLengthLong == result.size().toLong())
            val rows = decode(result.toString("UTF-8")) as JSONArray
            check(rows.length() == 1)
            val row = rows.getJSONObject(0)
            check(!row.has("error") && !row.has("errortype") && row.opt("component") == "user" &&
                row.opt("filearea") == "draft" && row.opt("userid").toString() == user.toString() &&
                row.opt("filepath") == "/" && row.opt("filename") == file.name && row.opt("filesize").toString() == file.bytes.size.toString())
            val item = row.opt("itemid").toString()
            check(item.toLongOrNull()?.let { it > 0 && it.toString() == item } == true)
            return item
        }
    } finally { connection.disconnect() }
}

private fun SubmissionView.matches(before: SubmissionView, input: SubmissionInput): Boolean {
    val actual = current ?: return false
    val expected = if (before.action == SubmissionAction.DRAFT) WorkState.DRAFT else WorkState.SUBMITTED
    if (target != before.target || rules != before.rules || !actual.complete || actual.state != expected || actual.number != 0L ||
        actual.changed <= 0 || before.current?.let { it.id != actual.id || actual.changed < it.changed } == true) return false
    if (before.action == SubmissionAction.FINAL) return actual.content == before.current?.content
    val texts = actual.content.texts.filter { it.raw.isNotEmpty() }
    if (texts != listOfNotNull(input.text.takeIf { it.isNotEmpty() }?.let { SubmissionText(it, 2, "onlinetext") })) return false
    val file = input.file ?: return actual.content.files.isEmpty()
    val found = actual.content.files.singleOrNull() ?: return false
    return found.name == file.name && found.area == "submission_files" && found.size == file.bytes.size.toLong() && found.path == "/"
}

private val sending = ConcurrentHashMap.newKeySet<SubmissionTarget>()
internal class SubmissionResult(val view: SubmissionView, val verified: Boolean)

/** One explicit confirmation, never a retry. Recheck after staging, before the actual save. */
internal fun MoodleClient.commitSubmission(token: String, target: SubmissionTarget, before: SubmissionView,
    input: SubmissionInput, active: () -> Boolean = { true }): SubmissionResult {
    require(target == before.target && input.problem(before) == null)
    check(sending.add(target))
    try {
        fun allowed() = active() && !Thread.currentThread().isInterrupted
        fun preflight() {
            check(allowed() && submission(token, target) == before)
            check(allowed())
        }
        preflight()
        val assignment = "assignmentid" to target.assignment.toString()
        val finish = before.action == SubmissionAction.FINAL
        val params = mutableListOf(assignment)
        if (finish) {
            params += "acceptsubmissionstatement" to "0"
        } else {
            if (before.rules?.online == true) {
                params += "plugindata[onlinetext_editor][text]" to input.text
                params += "plugindata[onlinetext_editor][format]" to "2"
                params += "plugindata[onlinetext_editor][itemid]" to "0"
            }
            input.file?.let {
                check(active())
                val draft = upload(token, target.user, it, ::allowed)
                params += "plugindata[files_filemanager]" to draft
                preflight()
            }
        }
        val function = if (finish) "mod_assign_submit_for_grading" else "mod_assign_save_submission"
        check(active())
        val accepted = try {
            val body = rest(token, function, *params.toTypedArray(), active = ::allowed)
            (decode(body) as? JSONArray)?.length() == 0
        } catch (e: MoodleException) {
            if (e.reason == MoodleException.Reason.AUTHENTICATION) throw e
            false
        }
        check(allowed())
        val after = submission(token, target)
        return SubmissionResult(after, accepted && after.matches(before, input))
    } finally { sending.remove(target) }
}
