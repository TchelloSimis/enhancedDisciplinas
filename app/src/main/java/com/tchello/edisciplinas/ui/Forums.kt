package com.tchello.edisciplinas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.Campus
import com.tchello.edisciplinas.WatchKind
import com.tchello.edisciplinas.ForumReading
import com.tchello.edisciplinas.LastRead
import com.tchello.edisciplinas.deniesAccess
import com.tchello.edisciplinas.forumWindow
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.tchello.edisciplinas.Entry
import com.tchello.edisciplinas.auth.previewType
import com.tchello.edisciplinas.moodle.*
import com.tchello.edisciplinas.pt
import com.tchello.edisciplinas.uspZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter

private val forumDate = DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm", pt).withZone(uspZone)
private fun stamp(seconds: Long) = forumDate.format(Instant.ofEpochSecond(seconds))
private fun Exception.forumError(): String = when (this) {
    is CancellationException -> throw this
    is MoodleException -> reason.description
    else -> "Não foi possível carregar o fórum."
}

@Composable
internal fun Forums(campus: Campus, e: Entry, close: () -> Unit) {
    key(campus, e.courseId, e.moduleId) {
        val reading = remember { campus.forumReading(e) }
        var selected by remember { mutableStateOf(reading.selected) }
        var revision by remember { mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(selected == null) }
        val topic = selected
        val back: () -> Unit = { if (topic == null) close() else { selected = null; reading.selected = null } }
        BackHandler(onBack = back)
        val title = topic?.moment?.title ?: e.title
        var clipped by remember(title) { mutableStateOf(false) }
        Surface(Modifier.fillMaxSize().semantics { paneTitle = title }, color = c.surface) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 700.dp).fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar") }
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            if (topic != null && e.title != title) Text(e.title, style = type.labelLarge,
                                color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(title, Modifier.semantics { heading() }, style = type.titleLarge,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = SemiBold,
                                onTextLayout = { clipped = it.hasVisualOverflow })
                        }
                        if (topic == null) FilledTonalIconButton(onClick = { if (!loading) { loading = true; revision++ } }, enabled = !loading) {
                            Icon(Icons.Rounded.Refresh, "Atualizar tópicos")
                        }
                    }
                    ForumContents(campus, e, reading, topic, title.takeUnless { clipped }, revision, loading,
                        setLoading = { loading = it }) { selected = it; reading.selected = it }
                }
            }
        }
    }
}

@Composable
private fun ForumContents(campus: Campus, e: Entry, reading: ForumReading, selected: ForumTopic?,
                          visibleTitle: String?, revision: Int, loading: Boolean,
                          setLoading: (Boolean) -> Unit, select: (ForumTopic?) -> Unit) {
    var append by remember(revision) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf(reading.result) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf(reading.query) }
    val list = rememberLazyListState()
    fun failed(ex: Exception) {
        error = ex.forumError()
        snapshot = snapshot?.afterFailure(ex)
        reading.result = snapshot
        if (snapshot == null) { append = false; select(null) }
        if (ex.deniesAccess()) { query = ""; reading.query = "" }
    }
    LaunchedEffect(revision, attempt) {
        if (selected != null) return@LaunchedEffect
        setLoading(true)
        error = null
        val prior = snapshot?.data
        val next = append
        val anchor = list.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? Long
        try {
            val course = requireNotNull(e.courseId)
            val window = campus.scoped(course, WatchKind.FORUM) { token, _ ->
                val id = if (next) requireNotNull(prior).id
                    else campus.api.resolveForum(token, course, requireNotNull(e.moduleId))
                forumWindow(prior, id, next, anchor) { page -> campus.api.forumPage(token, id, page) }
            }
            snapshot = LastRead(window)
            reading.result = snapshot
        } catch (ex: Exception) { failed(ex) }
        finally { setLoading(false) }
    }
    if (selected != null) {
        key(selected.moment.id) {
            Conversation(campus, e, requireNotNull(snapshot).data.id, selected.moment.id, visibleTitle, ::failed)
        }
        return
    }
    val topics = snapshot?.data?.topics.orEmpty()
    val matches = remember(query, topics) { topics.matchingTopics(query) }
    val scope = rememberCoroutineScope()
    fun search(value: String) {
        query = value
        reading.query = value
        scope.launch { list.scrollToItem(0) }
    }
    CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides null) {
        OutlinedTextField(query, ::search, Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            label = { Text("Buscar tópicos carregados") }, singleLine = true, shape = RoundedCornerShape(22.dp),
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = {
                if (query.isNotEmpty()) IconButton({ search("") }) { Icon(Icons.Rounded.Close, "Limpar busca") }
            })
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error != null && snapshot != null) Text("${error.orEmpty()} Última leitura: ${snapshot?.stamp}.",
        Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = type.bodySmall, color = c.error)
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(20.dp, 14.dp, 20.dp, 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (matches.isEmpty() && !loading && error == null) item {
            Text(if (query.isBlank()) "Sem tópicos." else "Nenhum tópico encontrado.", style = type.bodyLarge)
        }
        items(matches, key = { it.moment.id }) { topic ->
            val moment = topic.moment
            Card(onClick = { select(topic) }, enabled = !loading, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = c.surfaceContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (topic.pinned) Text("Fixado", style = type.labelMedium, color = c.primary)
                    Text(moment.title, style = type.titleMedium, fontWeight = SemiBold)
                    if (topic.author.isNotBlank()) Text(topic.author, style = type.labelLarge, color = c.primary)
                    if (topic.excerpt.isNotBlank()) Text(topic.excerpt, style = type.bodyMedium,
                        color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val replies = if (moment.replies == 1) "1 resposta" else "${moment.replies} respostas"
                    Text("$replies · ${stamp(moment.modified)}", style = type.labelMedium, color = c.onSurfaceVariant)
                    if (moment.replies > 0 && topic.latest.isNotBlank())
                        Text("Última resposta: ${topic.latest}", style = type.labelMedium, color = c.onSurfaceVariant)
                }
            }
        }
        item {
            when {
                loading -> Unit
                error != null -> ForumRetry(if (snapshot == null) error.orEmpty() else "") { setLoading(true); attempt++ }
                snapshot?.data?.more == true -> FilledTonalButton({ setLoading(true); append = true; attempt++ }, Modifier.fillMaxWidth()) {
                    Text(if (query.isBlank()) "Carregar mais tópicos" else "Buscar na próxima página")
                }
            }
        }
    }
}

@Composable
private fun ForumRetry(message: String, retry: () -> Unit) {
    Column(Modifier.padding(16.dp)) {
        if (message.isNotBlank()) Text(message, color = c.error)
        TextButton(retry) { Text("Tentar novamente") }
    }
}

@Composable
private fun Conversation(campus: Campus, e: Entry, forumId: Long, discussion: Long, visibleTitle: String?, denied: (Exception) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var posts by remember(attempt) { mutableStateOf<List<ForumPost>?>(null) }
    var error by remember(attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(attempt) {
        try {
            val course = requireNotNull(e.courseId)
            posts = campus.scoped(course, WatchKind.FORUM) { token, _ -> campus.api.forumPosts(token, course, forumId, discussion) }
        } catch (ex: Exception) {
            if (ex.deniesAccess()) denied(ex) else error = ex.forumError()
        }
    }
    val rows = posts
    if (rows == null) {
        if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else ForumRetry(error.orEmpty()) { attempt++ }
        return
    }
    val positions = remember(rows) { rows.indices.associateBy { rows[it].id } }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (rows.isEmpty()) item { Text("Sem publicações.") }
        items(rows, key = { it.id }) { post ->
            val parentIndex = post.parent?.let { positions[it] }
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                color = if (post.parent == null) c.secondaryContainer else c.surfaceContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (parentIndex != null) TextButton({ scope.launch { list.animateScrollToItem(parentIndex) } }) {
                        Text("Em resposta a ${rows[parentIndex].author.ifBlank { "uma publicação anterior" }}")
                    } else if (post.parent != null && !post.privateReply) Text("Resposta", style = type.labelMedium)
                    if (post.privateReply) Text("Resposta privada", style = type.labelLarge, color = c.primary)
                    if (post.author.isNotBlank()) Text(post.author, style = type.titleMedium, fontWeight = SemiBold)
                    post.created?.let { Text(stamp(it), style = type.labelMedium) }
                    if (post.subject.isNotBlank() && (visibleTitle == null ||
                        (post.subject != visibleTitle && (post.parent == null || post.subject != "Re: $visibleTitle")))) {
                        Text(post.subject, style = type.titleSmall)
                    }
                    if (post.message.isNotBlank()) SelectionContainer { Text(post.message, style = type.bodyLarge) }
                    for (file in post.files) {
                        if (previewType(file.address) != null) {
                            FilledTonalButton({ campus.readAttachment(e, file.address, file.title) }) {
                                Icon(Icons.Rounded.AttachFile, null)
                                Text(file.title)
                            }
                        } else Text("Anexo sem prévia: ${file.title}", style = type.bodyMedium)
                    }
                }
            }
        }
    }
}