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
@Composable internal fun FollowButton(campus: Campus, course: Course) {
    val rule = campus.watchRules[course.id] ?: WatchRule()
    val name = campus.courseOptions[course.id] ?: course.displayTitle()
    IconButton({ campus.editingCourse = course.id }, enabled = campus.preferencesReady && !campus.writingRule) {
        Icon(when {
            rule.notify.isNotEmpty() -> Icons.Rounded.NotificationsActive
            rule.follow.isNotEmpty() -> Icons.Rounded.Bookmarks
            else -> Icons.Rounded.MoreHoriz
        }, "Opções de $name")
    }
}

@Composable internal fun RuleProgress(campus: Campus, id: Long) {
    val text = when {
        campus.writingRule -> "Salvando preferências…"
        campus.saving -> "Aguarde o fim da cópia."
        campus.refreshing -> "Aguarde a atualização das matrículas."
        campus.ruleDrafts.receipt == (id to false) -> "Não foi possível salvar. Tente novamente."
        else -> return
    }
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = type.bodyMedium,
        color = if (campus.ruleDrafts.receipt == (id to false)) c.error else c.onSurfaceVariant)
}

@Composable internal fun MaterialAlertWarning() {
    Text("Nomes de arquivos podem aparecer na tela bloqueada, conforme os ajustes do Android.",
        style = type.bodySmall, color = c.onSurfaceVariant)
}

// Hosted above the lazy list: rotation or a relayout of the course cards cannot orphan a save.
@Composable internal fun FollowEditor(campus: Campus, id: Long) {
    val context = LocalContext.current
    val rule = campus.watchRules[id] ?: WatchRule()
    val topics = rememberTopics(campus, id)
    val edit = campus.ruleDrafts.edits[id] ?: WatchEdit(rule)
    val chosen = edit.result(topics.labels.keys, topics.complete)
    val dirty = chosen != rule
    val waiting = campus.permissionRule != null || !campus.ruleDrafts.canClose
    val available = campus.locks.visibility && !waiting
    var discard by remember { mutableStateOf(false) }
    fun change(next: WatchEdit) {
        if (campus.permissionRule == null) campus.ruleDrafts = campus.ruleDrafts.edit(id,
            next.takeUnless { it.result(topics.labels.keys, topics.complete) == rule })
    }
    fun close() {
        if (!waiting) {
            campus.ruleDrafts = campus.ruleDrafts.edit(id, null)
            campus.editingCourse = null
        }
    }
    fun dismiss() { if (!waiting) { if (dirty) discard = true else close() } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        val candidate = campus.permissionRule
        campus.permissionRule = null
        if (candidate?.first == id && campus.editingCourse == id && chosen == candidate.second &&
            (campus.watchRules[id] ?: WatchRule()) == edit.original) campus.configure(id, candidate.second)
    }
    CampusSheet("Acompanhar em Hoje", ::dismiss, canDismiss = !waiting) {
        Text(campus.names[id] ?: "Disciplina $id", style = type.titleMedium, color = c.primary)
        RuleProgress(campus, id)
        WatchKind.entries.forEach { kind ->
            val on = kind in edit.follow
            val ring = kind in edit.alerts
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 52.dp)
                    .toggleable(on, enabled = !waiting, role = Role.Checkbox) { checked ->
                        change(if (checked) edit.copy(follow = edit.follow + kind)
                            else edit.copy(follow = edit.follow - kind, alerts = edit.alerts - kind))
                    }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null, Modifier.padding(horizontal = 10.dp))
                    Text(kind.label, style = type.titleMedium)
                }
                IconToggleButton(ring, { enable ->
                    change(edit.alert(kind, enable).copy(follow = if (enable) edit.follow + kind else edit.follow))
                }, enabled = !waiting) {
                    Icon(if (ring) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        "Notificar: ${kind.label} · ${campus.courseOptions[id]}")
                }
            }
            if (kind == WatchKind.MATERIAL && on && !waiting) TopicPicker(topics, edit, ::change)
        }
        if (WatchKind.MATERIAL in edit.alerts &&
            (WatchKind.MATERIAL !in rule.notify || !Changes.enabled(context))) MaterialAlertWarning()
        if (edit.alerts.isNotEmpty() && !Changes.enabled(context))
            Text("Notificações bloqueadas pelo Android. O acompanhamento em Hoje continua.", style = type.bodyMedium, color = c.error)
        Button({
            if (chosen != null && campus.locks.visibility && campus.permissionRule == null) {
                if (edit.alerts.isNotEmpty() && Build.VERSION.SDK_INT >= 33 && !Changes.enabled(context)) {
                    campus.permissionRule = id to chosen
                    try { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
                    catch (_: Exception) { campus.permissionRule = null; campus.configure(id, chosen) }
                } else campus.configure(id, chosen)
            }
        }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = chosen != null && dirty && available) {
            Text("Salvar preferências")
        }
        if (dirty) Text("Salve ou descarte as alterações antes de ocultar.", style = type.bodySmall)
        else Text("Ocultar pausa os avisos e preserva suas escolhas e novidades.", style = type.bodySmall)
        TextButton({ campus.configure(id, rule.copy(hidden = true)) },
            Modifier.fillMaxWidth(), enabled = available && !dirty) { Text("Ocultar neste semestre") }
        if (discard) CampusAlert(onDismissRequest = { discard = false }, title = { Text("Descartar alterações?") },
            confirmButton = { TextButton(::close) { Text("Descartar") } },
            dismissButton = { TextButton({ discard = false }) { Text("Continuar editando") } })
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
    if (!choosing && missing.isNotEmpty()) Text("Há tópicos indisponíveis.", style = type.bodySmall, color = c.error)
}

@Composable internal fun HiddenCourses(campus: Campus) {
    val hidden = campus.offerings.filter { campus.watchRules[it.id]?.hidden == true }
    if (hidden.isNotEmpty()) TextButton({ campus.showingHidden = true }) {
        Icon(Icons.Rounded.VisibilityOff, null); Spacer(Modifier.width(8.dp)); Text("Ocultas (${hidden.size})")
    }
}

@Composable internal fun HiddenEditor(campus: Campus) {
    val hidden = campus.offerings.filter { campus.watchRules[it.id]?.hidden == true }
    CampusSheet("Ocultas · ${campus.selected?.label}", { if (!campus.writingRule) campus.showingHidden = false }, canDismiss = !campus.writingRule) {
        if (hidden.isEmpty()) Text("Nenhuma disciplina oculta.")
        hidden.forEach { course -> key(course.id) {
            val rule = campus.watchRules.getValue(course.id)
            val title = "${course.displayTitle()} · ${course.id}"
            Text(title, style = type.titleMedium)
            RuleProgress(campus, course.id)
            TextButton({ campus.configure(course.id, rule.copy(hidden = false)) }, Modifier.fillMaxWidth()
                .semantics { contentDescription = "Reexibir $title" }, enabled = campus.locks.visibility) { Text("Reexibir") }
        } }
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
            if(tracked.isNotEmpty()) IconButton({campus.checkNow(true)},enabled=!campus.syncing && !campus.checkingNow && !campus.writingRule && !campus.saving) {
                if(campus.checkingNow)CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp) else Icon(Icons.Rounded.Refresh,"Verificar novidades")
            }
        }
        if(tracked.isEmpty()) {
            FilledTonalButton({go(1)}) {Text("Escolher disciplinas")}
        } else {
            if(tracked.any {it in campus.watchFailures}) Text("Não foi possível verificar todas as novidades.",style=type.bodyMedium,color=c.error)
            if(tracked.any {campus.watchRules[it]?.notify?.isNotEmpty()==true} && !Changes.enabled(context)) Text("Notificações bloqueadas pelo Android.",style=type.bodyMedium,color=c.error)
            if(list.isEmpty())Text(when {
                campus.checking.isNotEmpty() || campus.syncing -> "Verificando…"
                campus.localCopy || tracked.any { it in campus.failed || it in campus.watchFailures } -> "Nenhuma novidade na última leitura."
                else -> "Sem novidades"
            },style=type.bodyMedium,color=c.onSurfaceVariant)
            (if(expanded)list else list.take(3)).forEach { n ->
                Surface({
                    val item=campus.catalog.entries.firstOrNull {it.courseId==n.courseId && it.id==n.entryId}
                    if(n.kind==WatchKind.GRADE)campus.showGrades(n.courseId)
                    else if(item!=null)m.detail=item
                    else {m.course=campus.names[n.courseId];campus.select(n.courseId)}
                    campus.markNews(setOf(n.id));Changes.cancelCourse(context,n.courseId)
                },Modifier.fillMaxWidth().padding(top=5.dp).semantics {
                    stateDescription = if (n.read) "Lida" else "Não lida"
                },shape=RoundedCornerShape(18.dp),color=if(n.read)c.surfaceContainerLow else c.secondaryContainer) {
                    Column(Modifier.padding(16.dp)) {
                        if (!n.read) Text("Não lida", style = type.labelLarge, fontWeight = SemiBold)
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
