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
import kotlinx.coroutines.*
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
        val scope = rememberCoroutineScope()
        val resolver = LocalContext.current.contentResolver
        var view by remember { mutableStateOf<SubmissionView?>(null) }
        var busy by remember { mutableStateOf(true) }
        var notice by remember { mutableStateOf("") }
        var checkAgain by remember { mutableStateOf(false) }
        var text by remember { mutableStateOf("") }
        var file by remember { mutableStateOf<SubmissionUpload?>(null) }
        var review by remember { mutableStateOf<SubmissionInput?>(null) }
        var selecting by remember { mutableStateOf(false) }
        var sending by remember { mutableStateOf(false) }
        var discard by remember { mutableStateOf(false) }
        androidx.activity.compose.BackHandler((sending || text.isNotEmpty() || file!=null) &&
            campus.reading==null && campus.reportCourse==null && campus.portal==null && review==null) {
            if(!sending)discard=true
        }
        if(discard) CampusAlert(onDismissRequest={discard=false},title={Text("Descartar alterações?")},
            text={Text("O que você ainda não salvou nesta tarefa será perdido.")},
            dismissButton={TextButton({discard=false}){Text("Continuar editando")}},
            confirmButton={TextButton({discard=false;close()}){Text("Descartar")}})
        suspend fun refresh() {
            try {
                val fresh = campus.scoped(course) { token, user ->
                    campus.api.submission(token, SubmissionTarget(course, module, assignment, user))
                }
                if (view?.target != fresh.target || fresh.action == SubmissionAction.FINAL || fresh.action == null) {
                    text = ""; file = null
                }
                view = fresh
                notice = ""
                checkAgain = false
            } catch (x: CancellationException) { throw x }
            catch (_: Exception) {
                checkAgain = true
                notice = "Não foi possível atualizar. Confira a situação antes de enviar."
            } finally { busy = false }
        }
        LaunchedEffect(Unit) { refresh() }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val current = view
            val limit = current?.rules?.bytes
            if (selecting && uri != null && current != null && limit != null) {
                busy = true
                scope.launch {
                    try {
                        val picked = runInterruptible(Dispatchers.IO) { resolver.snapshot(uri, limit) }
                        val problem = SubmissionInput(file = picked).problem(current)
                        if (problem == null) file = picked
                        notice = problem.orEmpty()
                    } catch (x: CancellationException) { throw x }
                    catch (_: Exception) { notice = "Não foi possível ler o arquivo. Confira o tamanho e a permissão." }
                    finally { busy = false }
                }
            }
            selecting = false
        }
        val idle = !busy && !selecting
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SubmissionHeader(view?.current, view != null, idle) {
                if (!busy && !selecting) { busy = true; scope.launch { refresh() } }
            }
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
            val action = current.action ?: return@Column
            val rules = current.rules ?: return@Column
            if (action == SubmissionAction.FINAL) {
                Text("Ao finalizar, você envia o rascunho salvo sem alterações.")
            } else {
                Text(if (rules.drafts) "Depois de salvar, finalize a entrega." else "Entrega direta, sem rascunho.")
                if (text.isNotBlank() || file != null) Text("Alterações ainda não salvas.", style = MaterialTheme.typography.bodySmall)
                if (rules.online) {
                    OutlinedTextField(value = text, onValueChange = { text = it }, enabled = idle,
                        label = { Text("Texto da entrega") }, minLines = 3, maxLines = 10, modifier = Modifier.fillMaxWidth())
                    rules.words?.let { Text("Limite: $it palavras", style = MaterialTheme.typography.bodySmall) }
                }
                rules.bytes?.let { bytes ->
                    Text("Um arquivo de até ${submissionSize(bytes.toLong())}" + if (rules.types.isEmpty()) "" else " · ${rules.types.joinToString()}")
                    if (file == null) OutlinedButton(onClick = {
                        if (!busy && !selecting) {
                            selecting = true
                            try { picker.launch(arrayOf("*/*")) }
                            catch (_: Exception) { selecting = false; notice = "Seletor de arquivos indisponível." }
                        }
                    }, enabled = idle) { Text("Escolher arquivo") }
                    file?.let {
                        Text("${it.name} · ${submissionSize(it.bytes.size.toLong())}")
                        TextButton(onClick = { file = null }, enabled = idle) { Text("Remover arquivo local") }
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
            Button(onClick = { review = input }, modifier = Modifier.fillMaxWidth(), elevation = null, enabled = idle && !checkAgain && problem == null) { Text(action.label) }
            review?.let { pending ->
                CampusAlert(onDismissRequest = { review = null }, title = { Text("${action.label}?") }, text = {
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
                }, dismissButton = { TextButton({ review = null }) { Text("Cancelar") } }, confirmButton = {
                    Button(onClick = {
                        if (!busy && review === pending && !checkAgain) {
                            review = null; busy = true; sending=true; notice = "Conferindo envio…"
                            scope.launch {
                                try {
                                    val result = campus.scoped(course) { token, user ->
                                        campus.api.commitSubmission(token, SubmissionTarget(course, module, assignment, user), current, pending)
                                    }
                                    view = result.view
                                    checkAgain = !result.verified
                                    if (result.verified) {
                                        text = ""; file = null
                                        notice = ""
                                    }
                                } catch (x: CancellationException) { throw x }
                                catch (_: Exception) { checkAgain = true }
                                finally {
                                    if (checkAgain) notice = "Sem confirmação. Atualize a situação antes de reenviar."
                                    busy = false; sending=false
                                }
                            }
                        }
                    }) { Text(action.label) }
                })
            }
        }
    }
}
