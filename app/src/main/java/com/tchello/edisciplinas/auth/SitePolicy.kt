package com.tchello.edisciplinas.auth

import java.net.URI

internal const val SITE = "https://edisciplinas.usp.br"
internal const val LOGIN_HOST = "idpcafe.usp.br"
internal const val MOODLE_HOST = "edisciplinas.usp.br"
internal fun officialHost(raw: String): String? {
    if (raw.length > 32768 || raw.any { it <= ' ' || it == '\\' }) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.rawAuthority != uri.host) return null
    return uri.host?.takeIf { it == MOODLE_HOST || it == LOGIN_HOST }
}
internal enum class PreviewType { PDF, IMAGE, TEXT }
private val previewPath=Regex("/webservice/pluginfile[.]php/[0-9]+/(mod_(resource|folder|page)/content|mod_forum/(attachment|post)|mod_assign/(introattachment|intro|activityattachment)|assignsubmission_file/submission_files|assignsubmission_onlinetext/submissions_onlinetext|assignfeedback_file/feedback_files|assignfeedback_editpdf/(download|combined)|assignfeedback_comments/feedback_files)/.+")
private const val PLUGIN = "$SITE/pluginfile.php/"
private const val SERVICE = "$SITE/webservice/pluginfile.php/"
private val genericMime = setOf("", "application/octet-stream", "binary/octet-stream", "application/x-octet-stream",
    "application/force-download", "application/download", "application/x-download", "application/unknown")
private val rasterMime = setOf("image/png", "image/x-png", "image/apng", "image/jpeg", "image/jpg", "image/pjpeg",
    "image/webp", "image/gif", "image/bmp", "image/x-ms-bmp", "image/heic", "image/heif", "image/avif",
    "image/heic-sequence", "image/heif-sequence", "image/avif-sequence", "image/vnd.microsoft.icon", "image/x-icon")
private val rasterSuffix = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "avif", "jfif", "jpe", "apng", "ico")
private fun String.suffix() = substringAfterLast('.', "").lowercase()
private fun String?.mediaType() = this.orEmpty().substringBefore(';').trim().lowercase()
internal fun rasterResponse(mime: String?) = mime.mediaType().let { it in genericMime || it in rasterMime }

private fun neutral(name: String): Boolean {
    val stem = if (name.suffix() in setOf("bin", "dat")) name.substringBeforeLast('.') else name
    return stem.isNotBlank() && '.' !in stem && ';' !in stem
}

// Only canonical webservice endpoints can receive a token. A neutral basename
// denotes a raster candidate, not proof: previewAddress requires a structured
// hint and copyPreview verifies the bytes even if the server says image/png.
internal fun previewType(raw: String): PreviewType? {
    if (!raw.startsWith(SERVICE) || officialHost(raw) != MOODLE_HOST) return null
    val url = URI(raw)
    if (url.rawFragment != null || url.rawQuery !in listOf(null, "forcedownload=1", "forcedownload=0") ||
        url.rawPath.contains("%2f", ignoreCase = true)) return null
    val path = url.path ?: return null
    if (!path.matches(previewPath) || path.any { it.isISOControl() || it in "\\%?#" }) return null
    val parts = path.split('/')
    if (parts.any { it == ".." || it == "." } || parts.last().isBlank()) return null
    val name = parts.last()
    if (parts[4] == "assignfeedback_editpdf" && !name.endsWith(".pdf", true)) return null
    return when (name.suffix()) {
        "pdf" -> PreviewType.PDF
        in rasterSuffix -> PreviewType.IMAGE
        "txt", "md", "tex", "csv" -> PreviewType.TEXT
        else -> PreviewType.IMAGE.takeIf {
            neutral(name) && parts.size >= 8 && parts[6].isNotEmpty() && parts[6].all { it in '0'..'9' }
        }
    }
}
internal fun pdfAddress(raw:String) = previewType(raw)==PreviewType.PDF

internal fun attachmentAllowed(parent:String?,url:String):Boolean {
    if(previewType(url)==null)return false
    val component=URI(url).path.split('/').getOrNull(4)
    return when(parent){
        "page"->component=="mod_page"
        "forum"->component=="mod_forum"
        "assign"->component in setOf("assignsubmission_file","assignsubmission_onlinetext","assignfeedback_file","assignfeedback_editpdf","assignfeedback_comments","mod_assign")
        else->false
    }
}

/** Admit an API file without constructing an address from HTML, filenames, activity IDs or MIME. */
internal fun previewAddress(parent: String, raw: String, filename: String?, mime: String?): String? {
    val address = if (raw.startsWith(PLUGIN)) SERVICE + raw.removePrefix(PLUGIN) else raw
    val kind = previewType(address) ?: return null
    val path = URI(address).path
    val component = path.split('/')[4]
    val allowed = when (parent) {
        "resource", "folder" -> component == "mod_$parent"
        "url", "file" -> component in setOf("mod_resource", "mod_folder", "mod_page")
        else -> attachmentAllowed(parent, address)
    }
    if (!allowed) return null
    val type = mime.mediaType()
    if (kind == PreviewType.IMAGE) {
        if (!rasterResponse(type)) return null
        if (neutral(path.substringAfterLast('/')) && type !in rasterMime &&
            filename.orEmpty().trim().suffix() !in rasterSuffix) return null
    } else if (type in rasterMime || type in setOf("text/html", "image/svg+xml", "application/json", "application/xhtml+xml")) return null
    return address
}