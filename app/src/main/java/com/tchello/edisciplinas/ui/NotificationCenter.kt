package com.tchello.edisciplinas.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tchello.edisciplinas.*

@Composable internal fun NotificationCenter(
    campus: Campus, courses: List<AlertCourse>, status: NotificationStatus?, close: () -> Unit
) {
    val state = campus.ruleDrafts
    val drafts = state.edits
    val pending = state.pending
    var discard by remember { mutableStateOf(false) }
    fun leave() {
        if (campus.ruleDrafts.canClose) { campus.ruleDrafts = RuleDrafts(); close() }
    }
    fun dismiss() {
        if (!campus.ruleDrafts.canClose) return
        if (campus.ruleDrafts.edits.isNotEmpty()) discard = true else leave()
    }
    fun save(course: AlertCourse, rule: WatchRule) {
        val id = course.id
        if (campus.writingRule || pending != null || campus.saving || campus.refreshing ||
            drafts[id]?.original != campus.watchRules[id] || campus.watchRules[id]?.hidden != false) return
        if (campus.terms[course.period].orEmpty().none { it.id == id }) return
        campus.configure(id, rule)
    }

    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        DialogBars(fullScreen = true)
        val closeFocus = remember { FocusRequester() }
        val list = rememberLazyListState()
        LaunchedEffect(Unit) { if (state.canClose) closeFocus.requestFocus() }
        LaunchedEffect(state.receipt) {
            val receipt = state.receipt ?: return@LaunchedEffect
            if (receipt.second && courses.none { it.id == receipt.first }) list.scrollToItem(0)
        }
        Surface(Modifier.fillMaxSize(), color = c.surface) {
            Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 700.dp).fillMaxSize().semantics { paneTitle = "Notificações" }) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(::dismiss, Modifier.focusRequester(closeFocus), enabled = state.canClose) { Icon(Icons.Rounded.Close, "Fechar notificações") }
                        Text("Notificações", Modifier.weight(1f).semantics { heading() }, style = type.titleLarge)
                    }
                    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (state.receipt != null) item(key = "receipt") {
                            val (id, ok) = state.receipt
                            val course = campus.terms.values.flatten().firstOrNull { it.id == id }
                            val label = course?.let { courseTitles(campus.terms[periodOf(it)].orEmpty())[id] } ?: "Disciplina $id"
                            Text(if (ok) "Preferências salvas: $label" else "Falha ao salvar: $label. Tente novamente.",
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = type.bodyMedium, color = if (ok) c.primary else c.error)
                        }
                        if (status != null) item(key = "status") { DeliveryStatus(campus, status, courses.isNotEmpty()) }
                        if (courses.isEmpty()) item(key = "empty") {
                            Text("Ative o sino nas opções da disciplina.", style = type.bodyLarge, color = c.onSurfaceVariant)
                        }
                        items(courses, key = { it.id }) { course ->
                            val rule = campus.watchRules[course.id] ?: return@items
                            if (rule.hidden || rule.notify.isEmpty()) return@items
                            val edit = drafts[course.id]?.takeIf { it.original == rule } ?: WatchEdit(rule)
                            AlertCourseRow(campus, course, edit, pending?.first == course.id,
                                onEdit = { campus.ruleDrafts = campus.ruleDrafts.edit(course.id, it) },
                                onSave = { save(course, it) })
                        }
                    }
                }
            }
        }
        if (discard) CampusAlert(onDismissRequest = { discard = false },
            title = { Text("Descartar alterações?") },
            confirmButton = { TextButton(::leave) { Text("Descartar") } },
            dismissButton = { TextButton({ discard = false }) { Text("Continuar editando") } })
    }
}

@Composable private fun AlertCourseRow(
    campus: Campus, course: AlertCourse, edit: WatchEdit, saving: Boolean,
    onEdit: (WatchEdit?) -> Unit, onSave: (WatchRule) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val topics = if (expanded) rememberTopics(campus, course.id) else null
    val rule = edit.original
    val dirty = edit != WatchEdit(rule)
    Surface(shape = groupShape, color = c.surfaceContainerLow) {
        Column {
            Row(Modifier.fillMaxWidth().semantics { stateDescription = if (expanded) "Expandido" else "Recolhido" }
                .clickable(role = Role.Button) { expanded = !expanded }.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(course.period.label, style = type.labelLarge, color = c.primary)
                    Text(course.title, style = type.titleMedium, fontWeight = SemiBold)
                    if (!expanded) {
                        val labels = campus.sectionNames[course.id].orEmpty()
                        val summary = WatchKind.entries.filter { it in rule.notify }.joinToString(" · ") {
                            if (it == WatchKind.MATERIAL) "${it.label}: ${edit.topicLabel(labels)}" else it.label
                        }
                        Text(if (dirty) "Alterações não salvas" else summary, style = type.bodyMedium,
                            color = if (dirty) c.primary else c.onSurfaceVariant)
                    }
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
            if (campus.ruleDrafts.receipt == (course.id to true)) {
                Text("Preferências salvas", Modifier.padding(horizontal = 18.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = type.bodyMedium, color = c.primary)
            }
            if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (topics != null) {
                val next = edit.result(topics.labels.keys, topics.complete)
                fun change(value: WatchEdit) {
                    onEdit(value.takeUnless { it.result(topics.labels.keys, topics.complete) == rule })
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp)) {
                    WatchKind.entries.forEach { kind ->
                        val on = kind in edit.alerts
                        TopicRow(kind.label, on) {
                            val updated = edit.alert(kind, !on)
                            // Muting materials leaves their existing scope in Hoje untouched.
                            change(if (on && kind == WatchKind.MATERIAL) WatchEdit(rule, alerts = updated.alerts) else updated)
                        }
                        if (on && kind == WatchKind.MATERIAL) TopicPicker(topics, edit, ::change)
                    }
                    if (dirty) {
                        RuleProgress(campus, course.id)
                        FilledTonalButton({ if (next != null) onSave(next) },
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                            enabled = next != null && !campus.writingRule && !campus.saving && !campus.refreshing) {
                            Text("Salvar notificações")
                        }
                        TextButton({ onEdit(null) }, Modifier.fillMaxWidth()) { Text("Cancelar") }
                    }
                }
            }
        }
    }
}