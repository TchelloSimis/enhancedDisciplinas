package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.moodle.MoodleException.Reason
import java.io.ByteArrayOutputStream
import java.io.IOException
import com.tchello.edisciplinas.auth.*
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

private const val ORIGIN = "https://edisciplinas.usp.br"
private const val PUBLIC = "$ORIGIN/lib/ajax/service-nologin.php?info=tool_mobile_get_public_config"
private const val REST = "$ORIGIN/webservice/rest/server.php"
private const val MAX_BYTES = 4 * 1024 * 1024
internal const val ENROL = "core_enrol_get_users_courses"

data class PublicConfig(val siteName: String, val mobileEnabled: Boolean, val loginType: Int)
data class Course(val id: Long, val title: String, val code: String,
    val start:Long = 0, val end:Long = 0, val format:String = "")
data class Enrollment(val owner:Long, val courses:List<Course>)
data class Section(val title: String, val items: List<Module>, val id:Long? = null, val summary:String = "", val number:Int? = null)
data class Attachment(val title:String, val address:String, val modified:Long=0,
    val revision:String?=null, val bytes:Long?=null)
data class Module(
    val id: Long,
    val title: String,
    val kind: String,
    val url: String?,
    val dueEpochSeconds: Long?,
    val pdf: String? = null,
    val description:String = "", val files:List<Attachment> = emptyList(), val indent:Int = 0, val modified:Long = 0,
    val instance:Long? = null, val preview:String? = null, val fileRevision:String?=null, val fileBytes:Long?=null
)

class MoodleException internal constructor(val reason: Reason, val httpStatus: Int? = null,
                                           internal val forumDirectory: Boolean = false) :
    IOException(reason.description) {
    enum class Reason(val description: String) {
        INVALID_INPUT("Confira a disciplina e entre de novo."),
        AUTHENTICATION("Sessão expirada. Entre de novo."),
        PERMISSION("Sem permissão para acessar este conteúdo."),
        TIMEOUT("O e-Disciplinas demorou para responder."),
        NETWORK("Não foi possível conectar ao e-Disciplinas."),
        HTTP("Erro ao acessar o e-Disciplinas."),
        SERVER("O e-Disciplinas recusou a consulta."),
        INVALID_RESPONSE("Resposta inesperada do e-Disciplinas."),
        LIMIT("A resposta excede o limite do aplicativo.")
    }
}

/** Somente leitura. Chamar fora da thread principal; falhas são [MoodleException]. */
class MoodleClient internal constructor(internal val open: (URL) -> HttpsURLConnection) {
    constructor() : this({ it.openConnection() as HttpsURLConnection })

    fun publicConfig(): PublicConfig = parsePublicConfig(post(
        PUBLIC, "application/json",
        """[{"index":0,"methodname":"tool_mobile_get_public_config","args":{}}]"""
    ))

    fun courses(token: String): List<Course> = enrollment(token).courses
    fun enrollment(token:String): Enrollment = enrollment(token, siteUser(token))
    internal fun siteUser(token: String) = currentUserId(rest(token, "core_webservice_get_site_info"))
    internal fun enrollment(token: String, userId: Long): Enrollment {
        val courses = parseCourses(rest(token, ENROL, "userid" to userId.toString(), "returnusercount" to "0"))
        return Enrollment(userId,courses.distinctBy { it.id })
    }
    fun materials(token:String, courseId:Long):List<Section> {
        if (courseId <= 0) throw MoodleException(Reason.INVALID_INPUT)
        return parseSections(rest(token,"core_course_get_contents","courseid" to courseId.toString()))
    }
    fun downloadPdf(token:String, raw:String, output:OutputStream) {
        require(pdfAddress(raw))
        downloadPreview(token,raw,output)
    }
    internal fun downloadPreview(token:String, raw:String, output:OutputStream, maxBytes:Long=Long.MAX_VALUE) {
        val kind=requireNotNull(previewType(raw))
        require(token.matches(Regex("[0-9a-f]{32}")))
        val connection = open(URL(raw))
        try {
            with(connection) {
                requestMethod="POST"; instanceFollowRedirects=false;useCaches=false
                connectTimeout=10000; readTimeout=20000;doOutput=true
                setRequestProperty("Content-Type","application/x-www-form-urlencoded")
                setRequestProperty("Cache-Control","no-store")
                val form="token=$token".toByteArray();setFixedLengthStreamingMode(form.size)
                outputStream.use { it.write(form) }
                check(responseCode==200)
                val mime=contentType.orEmpty().substringBefore(';').trim().lowercase()
                check(mime !in setOf("text/html","application/json","application/xhtml+xml"))
                if (kind == PreviewType.IMAGE) check(rasterResponse(mime))
                val length=contentLengthLong
                if(length>previewLimit(kind,maxBytes)) throw MoodleException(Reason.LIMIT)
                inputStream.use { input -> copyPreview(input,output,kind,length,maxBytes) }
            }
        } finally { connection.disconnect() }
    }

    fun sections(token: String, courseId: Long): List<Section> {
        if (courseId <= 0) throw MoodleException(Reason.INVALID_INPUT)
        return parseSections(rest(
            token, "core_course_get_contents", "courseid" to courseId.toString(),
            "options[0][name]" to "excludecontents", "options[0][value]" to "1"
        ))
    }

    internal fun rest(token: String, function: String, vararg params: Pair<String, String>,
                      active: () -> Boolean = { true }): String {
        if (token.length !in 1..1024 || token.any { it !in '!'..'~' }) {
            throw MoodleException(Reason.INVALID_INPUT)
        }
        fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
        val fields = listOf("wstoken" to token, "wsfunction" to function, "moodlewsrestformat" to "json", *params)
        val body = fields.joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }
        return post(REST, "application/x-www-form-urlencoded", body, active)
    }

    private fun post(endpoint: String, type: String, body: String, active: () -> Boolean = { true }): String = try {
        check(active())
        val connection = open(URL(endpoint))
        try {
            with(connection) {
                requestMethod = "POST"
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = 10_000
                readTimeout = 20_000
                doOutput = true
                setRequestProperty("Content-Type", "$type; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-store")
                val bytes = body.toByteArray()
                setFixedLengthStreamingMode(bytes.size)
                check(active())
                outputStream.use {
                    check(active()) // Acquiring the stream can block on connection setup.
                    it.write(bytes)
                }
                when (val code = responseCode) {
                    401 -> throw MoodleException(Reason.AUTHENTICATION, code)
                    403 -> throw MoodleException(Reason.PERMISSION, code)
                    !in 200..299 -> throw MoodleException(Reason.HTTP, code)
                }
                if (contentLengthLong > MAX_BYTES) throw MoodleException(Reason.LIMIT)
                inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > MAX_BYTES) throw MoodleException(Reason.LIMIT)
                        output.write(buffer, 0, count)
                    }
                    output.toString("UTF-8")
                }
            }
        } finally {
            connection.disconnect()
        }
    } catch (e: MoodleException) {
        throw e
    } catch (_: SocketTimeoutException) {
        throw MoodleException(Reason.TIMEOUT)
    } catch (_: SecurityException) {
        throw MoodleException(Reason.PERMISSION)
    } catch (_: IOException) {
        // Não propagar mensagens de transporte, respostas nem dados da conta.
        throw MoodleException(Reason.NETWORK)
    }
}

private val moduleName=Regex("[a-z][a-z0-9_]{0,63}")
internal fun activityUrl(kind: String, id: Long, raw: String?): String? {
    if (raw == null || !kind.matches(moduleName)) return null
    val canonical = "$ORIGIN/mod/$kind/view.php?id=$id"
    return canonical.takeIf { it == raw }
}