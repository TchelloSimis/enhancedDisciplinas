package com.tchello.edisciplinas.ui

import android.Manifest
import androidx.compose.animation.AnimatedVisibility
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.*
import com.tchello.edisciplinas.moodle.Course
import java.time.Instant
import java.time.format.DateTimeFormatter

internal val WatchKind.label get()=when(this) {
    WatchKind.MATERIAL->"Materiais"
    WatchKind.TASK->"Tarefas e prazos"
    WatchKind.FORUM->"Fóruns"
    WatchKind.GRADE->"Notas"
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun FollowButton(campus:Campus, course:Course) {
    var open by remember(course.id){mutableStateOf(false)}
    val rule=campus.watchRules[course.id]?:WatchRule()
    val name=course.badge().ifBlank {course.displayTitle()}
    IconButton({open=true},enabled=!campus.writingRule) {
        Icon(when {rule.notify.isNotEmpty()->Icons.Rounded.NotificationsActive;rule.follow.isNotEmpty()->Icons.Rounded.Bookmarks;else->Icons.Rounded.MoreHoriz},"Opções de $name")
    }
    if(!open)return
    val context=LocalContext.current
    var edit by remember(rule) { mutableStateOf(WatchEdit(rule)) }
    val topics = rememberTopics(campus, course.id)
    val chosen = edit.result(topics.labels.keys, topics.complete)
    fun save() {
        if (chosen != null && (campus.watchRules[course.id] ?: WatchRule()) == rule &&
            !campus.writingRule && !campus.saving) {
            campus.configure(course.id, chosen)
            open = false
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        save()
    }
    ModalBottomSheet(onDismissRequest={open=false},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        DialogBars()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=24.dp)) {
            Text("Acompanhar na aba Hoje",style=type.headlineMedium,fontWeight=SemiBold)
            Text(listOf(course.badge(),course.displayTitle()).filter { it.isNotBlank() }.joinToString(" · "),
                style=type.titleMedium,color=c.primary,modifier=Modifier.padding(vertical=10.dp))
            WatchKind.entries.forEach { kind ->
                val on = kind in edit.follow
                val ring = kind in edit.alerts
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).heightIn(min = 52.dp).toggleable(on, role = Role.Checkbox) { checked ->
                        edit = if (checked) edit.copy(follow = edit.follow + kind)
                            else edit.copy(follow = edit.follow - kind, alerts = edit.alerts - kind)
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, null, Modifier.padding(horizontal = 10.dp))
                        Text(kind.label, style = type.titleMedium)
                    }
                    IconToggleButton(ring, { enable ->
                        edit = edit.alert(kind, enable).copy(follow = if (enable) edit.follow + kind else edit.follow)
                    }) {
                        Icon(if (ring) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                            "Notificar: ${kind.label}")
                    }
                }
                if (kind == WatchKind.MATERIAL && on) TopicPicker(topics, edit) { edit = it }
            }
            if (edit.alerts.isNotEmpty() && !Changes.enabled(context))
                Text("Permita as notificações no Android.", style = type.bodyMedium, color = c.error)
            Button({
                if (edit.alerts.isNotEmpty() && Build.VERSION.SDK_INT >= 33 && !Changes.enabled(context))
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else save()
            }, Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 52.dp),
                enabled = chosen != null && !campus.writingRule && !campus.saving) { Text("Salvar preferências") }
            TextButton({campus.configure(course.id,WatchRule(hidden=true));open=false},Modifier.fillMaxWidth(),enabled=!campus.refreshing && !campus.writingRule) {
                Text("Ocultar neste semestre")
            }
        }
    }
}

internal data class CourseTopics(val labels: Map<String, String>, val complete: Boolean, val loading: Boolean)

@Composable internal fun rememberTopics(campus: Campus, id: Long): CourseTopics {
    val snapshot = campus.sectionNames[id]
    val catalog = if (snapshot == null && id in campus.loaded) campus.catalog else null
    val labels = remember(snapshot, catalog, id) {
        snapshot?.filterKeys { it.isSectionOf(id) } ?: catalog?.entries?.asSequence()
            ?.filter { it.courseId == id && it.sectionKey.isSectionOf(id) }
            ?.associate { it.sectionKey to it.section }.orEmpty()
    }
    return CourseTopics(labels, snapshot != null, campus.syncing && id in campus.names && id !in campus.failed)
}

internal fun WatchEdit.topicLabel(labels: Map<String, String>): String {
    val sections = selected(labels.keys)
    return when {
        all -> "Todos os tópicos"
        sections.isEmpty() -> if (auto) "Só novos tópicos" else "Nenhum tópico"
        sections.size == 1 -> labels[sections.first()] ?: "1 tópico"
        else -> "${sections.size} tópicos"
    } + if (auto && sections.isNotEmpty()) " + novos" else ""
}

@Composable internal fun TopicPicker(topics: CourseTopics, edit: WatchEdit, change: (WatchEdit) -> Unit) {
    val labels = topics.labels
    if (labels.isEmpty() && edit.all && !topics.complete) {
        Text(if (topics.loading) "Carregando tópicos…" else "Atualize a disciplina para escolher tópicos.",
            style = type.bodySmall, color = c.onSurfaceVariant)
        return
    }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val sections = edit.selected(labels.keys)
    val missing = sections - labels.keys
    Row(Modifier.fillMaxWidth().semantics { stateDescription = if (choosing) "Expandido" else "Recolhido" }
        .clickable(role = Role.Button) { choosing = !choosing }.heightIn(min = 50.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(if (choosing) "Tópicos de Hoje e dos avisos" else edit.topicLabel(labels),
            Modifier.weight(1f).padding(horizontal = 12.dp), style = type.labelLarge, color = c.primary)
        Icon(if (choosing) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, "Escolher tópicos")
    }
    AnimatedVisibility(choosing) {
        val counts = remember(labels) { labels.values.groupingBy { it }.eachCount() }
        Column(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 10.dp)) {
            TopicRow("Todos os tópicos", edit.all) { change(edit.chooseAll()) }
            if (topics.complete || edit.auto) {
                TopicRow("Incluir novos tópicos", edit.auto) { change(edit.choose(sections, !edit.auto, labels.keys)) }
            } else Text("Atualize a disciplina para incluir novos tópicos.", style = type.bodySmall, color = c.onSurfaceVariant)
            for ((id, label) in labels) {
                val text = if (counts.getValue(label) > 1) "$label · ${id.substringAfter(':')}" else label
                TopicRow(text, id in sections) {
                    change(edit.choose(if (id in sections) sections - id else sections + id, edit.auto, labels.keys))
                }
            }
            for (id in missing) TopicRow("Indisponível · ${id.substringAfter(':')}", true) {
                change(edit.choose(sections - id, edit.auto, labels.keys))
            }
        }
    }
    if (edit.result(labels.keys, topics.complete) == null) {
        Text(if (edit.auto) "Atualize a disciplina para incluir novos tópicos." else "Selecione pelo menos um tópico.",
            style = type.bodySmall, color = c.error)
    }
    if (missing.isNotEmpty()) Text("Há tópicos indisponíveis.", style = type.bodySmall, color = c.error)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun HiddenCourses(campus:Campus) {
    val hidden=campus.offerings.filter {campus.watchRules[it.id]?.hidden==true}
    if(hidden.isEmpty()) return
    var open by remember(campus.selected){mutableStateOf(false)}
    TextButton({open=true}) {Icon(Icons.Rounded.VisibilityOff,null);Spacer(Modifier.width(8.dp));Text("Ocultas (${hidden.size})")}
    if(open)ModalBottomSheet(onDismissRequest={open=false}) {
        DialogBars()
        LazyColumn(Modifier.fillMaxWidth(),contentPadding=PaddingValues(start=22.dp,end=22.dp,bottom=30.dp)) {
            item {Text("Ocultas · ${campus.selected?.label}",style=type.headlineSmall,fontWeight=SemiBold)}
            items(hidden,key={it.id}) {course ->
                Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)){Text("${course.code} · ${course.id}",style=type.labelLarge,color=c.primary);Text(course.displayTitle(),style=type.titleMedium)}
                    TextButton({campus.configure(course.id,WatchRule());open=false},enabled=!campus.writingRule&&!campus.refreshing){Text("Reexibir")}
                }
            }
        }
    }
}

@Composable internal fun Updates(m:StudyModel,go:(Int)->Unit) {
    val campus=m.campus
    val context=LocalContext.current
    val tracked=remember(campus.names,campus.watchRules) {campus.names.keys.filterTo(hashSetOf()) { campus.watchRules[it]?.follow?.isNotEmpty()==true }}
    val list=remember(campus.updates,tracked){campus.updates.filter {it.courseId in tracked}}
    val unread=list.filterNot { it.read }
    var expanded by remember(campus.selected){mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().padding(top=16.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(if(unread.isEmpty())"Novidades" else "Novidades · ${unread.size}",Modifier.weight(1f),style=type.titleLarge,fontWeight=SemiBold)
            if(tracked.isNotEmpty()) IconButton({campus.checkNow(true)},enabled=!campus.syncing && !campus.checkingNow && !campus.writingRule) {
                if(campus.checkingNow)CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp) else Icon(Icons.Rounded.Refresh,"Verificar novidades")
            }
        }
        if(tracked.isEmpty()) {
            FilledTonalButton({go(1)}) {Text("Escolher disciplinas")}
        } else {
            if(tracked.any {it in campus.watchFailures}) Text("Não foi possível verificar todas as novidades.",style=type.bodyMedium,color=c.error)
            if(tracked.any {campus.watchRules[it]?.notify?.isNotEmpty()==true} && !Changes.enabled(context)) Text("Notificações bloqueadas pelo Android.",style=type.bodyMedium,color=c.error)
            if(list.isEmpty())Text(if(campus.checking.isEmpty()) "Sem novidades" else "Verificando…",style=type.bodyMedium,color=c.onSurfaceVariant)
            (if(expanded)list else list.take(3)).forEach { n ->
                Surface({
                    val item=campus.catalog.entries.firstOrNull {it.courseId==n.courseId && it.id==n.entryId}
                    if(n.kind==WatchKind.GRADE)campus.showGrades(n.courseId)
                    else if(item!=null)m.detail=item
                    else {m.course=campus.names[n.courseId];campus.select(n.courseId)}
                    campus.markNews(setOf(n.id));Changes.cancelCourse(context,n.courseId)
                },Modifier.fillMaxWidth().padding(top=5.dp),shape=RoundedCornerShape(18.dp),color=if(n.read)c.surfaceContainerLow else c.secondaryContainer) {
                    Column(Modifier.padding(16.dp)) {
                        val label = when {
                            n.fileUpdated -> "Arquivo atualizado"
                            n.kind == WatchKind.MATERIAL -> "Novo material"
                            else -> n.kind.label
                        }
                        Text("$label · ${Instant.ofEpochMilli(n.time).atZone(uspZone).format(DateTimeFormatter.ofPattern("dd MMM · HH:mm",pt))}",style=type.labelMedium)
                        Text(n.title,style=type.titleMedium,fontWeight=SemiBold)
                        Text(campus.names[n.courseId].orEmpty(),style=type.bodyMedium)
                    }
                }
            }
            if(list.size>3)TextButton({expanded=!expanded}) {Text(if(expanded) "Mostrar menos" else "Ver todas (${list.size})")}
            if(unread.isNotEmpty())TextButton({campus.markNews(unread.mapTo(hashSetOf()){it.id});tracked.forEach {Changes.cancelCourse(context,it)}}) {Text("Marcar todas como lidas")}
        }
    }
}
