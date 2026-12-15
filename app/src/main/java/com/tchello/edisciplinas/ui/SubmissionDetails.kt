package com.tchello.edisciplinas.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.auth.PreviewType
import com.tchello.edisciplinas.moodle.*

@Composable
internal fun SubmissionHeader(record: SubmissionRecord?, loaded: Boolean, idle: Boolean, refresh: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val icon = when (record?.state) {
            WorkState.SUBMITTED -> Icons.Rounded.CheckCircle
            WorkState.DRAFT -> Icons.Rounded.EditNote
            else -> Icons.Rounded.Assignment
        }
        Icon(icon, null, Modifier.size(28.dp), tint = colors.primary)
        Column(Modifier.weight(1f)) {
            val status = when (val state = record?.state) {
                WorkState.DRAFT -> "Rascunho não entregue"
                null -> if (loaded) "Sem envio registrado" else "Entrega"
                else -> state.label
            }
            Text(status,
                Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = type.titleLarge, fontWeight = SemiBold)
            if (record != null) Text("Tentativa ${record.number + 1} · ${submissionStamp(record.changed)}",
                style = type.bodyMedium, color = colors.onSurfaceVariant)
        }
        IconButton(onClick = refresh, enabled = idle) {
            Icon(Icons.Rounded.Refresh, "Atualizar situação")
        }
    }
}

@Composable
internal fun SubmissionDetails(view: SubmissionView, idle: Boolean, open: (SubmissionFile) -> Unit) {
    Feedback(view.displayGrade, view.feedback, idle, open)
    val record = view.current
    if (record != null && record.content.visible) {
        SubmissionSection("Seu trabalho", record.content, idle, open)
    }
    if (view.instructions.visible) SubmissionSection("Orientações", view.instructions, idle, open)
    if (view.history.isNotEmpty()) {
        SectionTitle("Tentativas anteriores")
        view.history.forEach { old ->
            val attempt = old.record
            SubmissionSection("Tentativa ${attempt.number + 1} · ${attempt.state.label}", attempt.content,
                idle, open, submissionStamp(attempt.changed))
            Feedback(null, old.feedback, idle, open, previous = true)
        }
    }
}

private val SubmissionContent.visible get() = files.isNotEmpty() || texts.any { it.readingText.isNotBlank() }

@Composable
private fun SectionTitle(label: String) {
    Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = SemiBold)
}

@Composable
private fun SubmissionSection(title: String, content: SubmissionContent, idle: Boolean,
    open: (SubmissionFile) -> Unit, subtitle: String? = null) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(title)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            ReadingText(content)
            Attachments(content, idle, open)
        }
    }
}

@Composable
private fun Feedback(grade: String?, content: SubmissionContent, idle: Boolean,
    open: (SubmissionFile) -> Unit, previous: Boolean = false) {
    if (grade == null && !content.visible) return
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
        color = if (previous) colors.secondaryContainer else colors.primaryContainer) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (grade != null) {
                Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                    Text("Nota", style = type.labelLarge)
                    Text(grade, style = if (grade.length <= 12) type.displaySmall else type.headlineSmall,
                        fontWeight = SemiBold)
                }
            }
            if (content.texts.any { it.readingText.isNotBlank() }) {
                SectionTitle(if (previous) "Comentário anterior" else "Comentário do professor")
                ReadingText(content)
            }
            if (content.files.isNotEmpty()) {
                SectionTitle(if (previous) "Anexos do feedback anterior" else "Anexos do feedback")
                Attachments(content, idle, open)
            }
        }
    }
}

@Composable
private fun ReadingText(content: SubmissionContent) {
    content.texts.forEach { field ->
        if (field.readingText.isNotBlank()) SelectionContainer {
            Text(field.readingText, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun Attachments(content: SubmissionContent, idle: Boolean, open: (SubmissionFile) -> Unit) {
    if (content.files.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        content.files.forEach { file ->
            val kind = remember(file) { file.previewKind() }
            val name = file.name.ifBlank { "Anexo" }
            val icon = when (kind) {
                PreviewType.PDF -> Icons.Rounded.PictureAsPdf
                PreviewType.IMAGE -> Icons.Rounded.Image
                PreviewType.TEXT -> Icons.Rounded.Description
                null -> Icons.Rounded.AttachFile
            }
            val info = remember(file, kind) {
                listOfNotNull(when {
                    file.isCombinedPdf -> "PDF da correção"
                    kind == PreviewType.PDF -> "PDF"
                    kind == PreviewType.IMAGE -> "Imagem"
                    kind == PreviewType.TEXT -> "Texto"
                    else -> null
                }, file.size?.let(::submissionSize), if (kind == null) "Sem prévia" else null).joinToString(" · ")
            }
            val shape = RoundedCornerShape(12.dp)
            Surface(Modifier.fillMaxWidth(), shape = shape, color = colors.surface) {
                val action = if (kind == null) Modifier else Modifier.clickable(
                    enabled = idle, role = Role.Button, onClickLabel = "Abrir anexo", onClick = { open(file) })
                Row(Modifier.clip(shape).then(action).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(icon, null, tint = colors.primary)
                    Column(Modifier.weight(1f)) {
                        Text(name, style = type.titleSmall, fontWeight = SemiBold)
                        Text(info, style = type.bodySmall, color = colors.onSurfaceVariant)
                    }
                    if (kind != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}
