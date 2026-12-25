package com.tchello.edisciplinas.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.Campus
import com.tchello.edisciplinas.Entry
import com.tchello.edisciplinas.uspZone
import com.tchello.edisciplinas.moodle.*
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.format.DateTimeFormatter

private fun ContentResolver.snapshot(uri: Uri, limit: Int): SubmissionUpload {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val name = requireNotNull(query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)).use {
        check(it.moveToFirst())
        val size = it.getColumnIndex(OpenableColumns.SIZE)
        if (size >= 0 && !it.isNull(size)) check(it.getLong(size) <= limit)
        requireNotNull(it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)))
    }
    val out = ByteArrayOutputStream()
    requireNotNull(openInputStream(uri)).use { stream ->
        val buffer = ByteArray(32768)
        while (true) {
            check(!Thread.currentThread().isInterrupted)
            val n = stream.read(buffer)
            if (n < 0) break
            check(n > 0 && out.size() + n <= limit)
            out.write(buffer, 0, n)
        }
    }
    return SubmissionUpload(name, out.toByteArray())
}

internal fun submissionStamp(seconds: Long) = if (seconds in 1L..253402300799L)
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(uspZone).format(Instant.ofEpochSecond(seconds)) else "—"

@Composable internal fun NativeSubmission(campus: Campus, e: Entry, close:()->Unit) {
    val course = e.courseId
    val module = e.moduleId
    val assignment = e.assignmentId
    if (!campus.connected || e.kind != "assign" || course == null || module == null || assignment == null ||
        minOf(course, module, assignment) <= 0) {
        Text("Conecte-se e atualize a disciplina para consultar esta entrega.")
        return
    }
    key(campus, e.id, course, module, assignment) {
        val session = remember(campus, course, module, assignment) {
            campus.submissionSession(course, module, assignment)
        } ?: return@key
        LaunchedEffect(session) { session.open() }
        val state = session.state
        val resolver = LocalContext.current.applicationContext.contentResolver
        var discard by remember { mutableStateOf(false) }
        androidx.activity.compose.BackHandler((!state.idle || state.dirty) &&
            campus.reading == null && campus.reportCourse == null && campus.portal == null && state.review == null) {
            if (state.idle) discard = true
        }
        if (discard) CampusAlert(onDismissRequest = { discard = false }, title = { Text("Descartar alterações?") },
            text = { Text("O que você ainda não salvou nesta tarefa será perdido.") },
            dismissButton = { TextButton({ discard = false }) { Text("Continuar editando") } },
            confirmButton = { TextButton({ discard = false; session.discard(); close() }) { Text("Descartar e sair") } })
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) session.picked(null) else session.picked { limit -> resolver.snapshot(uri, limit) }
        }
        val idle = state.idle
        val busy = state.busy
        val notice = state.notice
        val view = state.view
        val text = state.text
        val file = state.file
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SubmissionHeader(view?.current, view != null, idle, session::refresh)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (notice.isNotBlank()) Text(notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (busy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            val current = view ?: return@Column
            val record = current.current
            SubmissionDetails(current, idle) { attachment ->
                campus.readAttachment(e, attachment.url, attachment.name)
            }
            current.blocked?.takeUnless { it == record?.state?.label }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.recoverable) {
                Text("Rascunho local · só neste aparelho enquanto o app estiver aberto.", style = MaterialTheme.typography.titleMedium)
                if (text.isNotEmpty()) androidx.compose.foundation.text.selection.SelectionContainer { Text(text) }
                file?.let { Text("${it.name} · ${submissionSize(it.bytes.size.toLong())}") }
                Text("Confira a situação antes de descartar. O original do arquivo não foi alterado.")
                TextButton({ discard = true }, enabled = idle) { Text("Descartar alterações locais") }
                return@Column
            }
            val action = current.action ?: return@Column
            val rules = current.rules ?: return@Column
            if (action == SubmissionAction.FINAL) {
                Text("Ao finalizar, você envia o rascunho salvo sem alterações.")
            } else {
                Text(if (rules.drafts) "Depois de salvar, finalize a entrega." else "Entrega direta, sem rascunho.")
                if (text.isNotBlank() || file != null) Text("Alterações ainda não salvas.", style = MaterialTheme.typography.bodySmall)
                if (rules.online) {
                    CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides null) {
                        OutlinedTextField(value = text, onValueChange = session::edit, enabled = idle,
                            label = { Text("Texto da entrega") }, minLines = 3, maxLines = 10, modifier = Modifier.fillMaxWidth())
                    }
                    rules.words?.let { Text("Limite: $it palavras", style = MaterialTheme.typography.bodySmall) }
                }
                rules.bytes?.let { bytes ->
                    Text("Um arquivo de até ${submissionSize(bytes.toLong())}" + if (rules.types.isEmpty()) "" else " · ${rules.types.joinToString()}")
                    if (file == null) OutlinedButton(onClick = {
                        if (session.select()) {
                            try { picker.launch(arrayOf("*/*")) }
                            catch (_: Exception) { session.selectionFailed() }
                        }
                    }, enabled = idle) { Text("Escolher arquivo") }
                    file?.let {
                        Text("${it.name} · ${submissionSize(it.bytes.size.toLong())}")
                        TextButton(onClick = session::removeFile, enabled = idle) { Text("Remover arquivo local") }
                    }
                }
            }
            val input = SubmissionInput(text, file)
            val problem = input.problem(current)
            if (problem != null) {
                val emptyInput = text.isEmpty() && file == null
                Text(problem, style = MaterialTheme.typography.bodyMedium,
                    color = if (emptyInput) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
            Button(onClick = session::review, modifier = Modifier.fillMaxWidth(), elevation = null, enabled = idle && !state.checkAgain && problem == null) { Text(action.label) }
            state.review?.let { pending ->
                CampusAlert(onDismissRequest = session::cancelReview, title = { Text("${action.label}?") }, text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(e.course, style = MaterialTheme.typography.bodyMedium)
                        Text(rules.title.ifBlank { e.title }, style = MaterialTheme.typography.titleMedium)
                        if (rules.due > 0) Text("Prazo: ${submissionStamp(rules.due)} · Brasília")
                        if (action == SubmissionAction.FINAL) {
                            record?.content?.texts?.forEach { Text(it.display) }
                            record?.content?.files?.forEach { Text(it.name) }
                        } else {
                            if (pending.text.isNotEmpty()) Text(pending.text)
                            pending.file?.let { Text("${it.name} · ${it.bytes.size} bytes") }
                        }
                        Text(if (action == SubmissionAction.DRAFT) "Salvar no Moodle sem enviar para avaliação. O rascunho não pode ser substituído aqui."
                            else "Enviar para avaliação. Talvez não seja possível alterar depois.")
                    }
                }, dismissButton = { TextButton(session::cancelReview) { Text("Cancelar") } }, confirmButton = {
                    Button(onClick = { session.send(pending) }) { Text(action.label) }
                })
            }
        }
    }
}