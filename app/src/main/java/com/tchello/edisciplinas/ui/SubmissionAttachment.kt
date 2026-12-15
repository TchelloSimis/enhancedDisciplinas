package com.tchello.edisciplinas.ui

import com.tchello.edisciplinas.auth.previewAddress
import com.tchello.edisciplinas.auth.previewType
import com.tchello.edisciplinas.moodle.SubmissionFile
import java.text.NumberFormat
import java.util.Locale

// Same normalization as Campus.readAttachment; never infer a URL from an area,
// a filename, or an image tag in an editor field.
internal fun SubmissionFile.previewKind() = previewAddress("assign", url, name, mime)?.let(::previewType)

internal fun submissionSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KiB", "MiB", "GiB", "TiB")
    var value = bytes / 1024.0
    var i = 0
    while (value >= 1024 && i < units.lastIndex) { value /= 1024; i++ }
    val number = NumberFormat.getNumberInstance(Locale.forLanguageTag("pt-BR")).apply { maximumFractionDigits = 1 }
    return "${number.format(value)} ${units[i]}"
}
