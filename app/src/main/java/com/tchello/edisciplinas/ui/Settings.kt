package com.tchello.edisciplinas.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.text.font.FontWeight.Companion.Normal
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.*
import suite.updates.UpdateSection

@Composable internal fun WebButton(m: StudyModel, label: String, path: String) {
    TextButton(onClick = {m.campus.web("https://edisciplinas.usp.br/$path")}) {
        Text(label)
    }
}

@Composable internal fun Settings(m: StudyModel) {
    var confirm by remember { mutableStateOf(false) }
    var replace by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !m.busy) m.importFile(uri)
    }
    fun select() { picker.launch(arrayOf("*/*")) }
    val hasCalendar = m.imported != null || m.failedLoad
    if (confirm || replace) CampusAlert(onDismissRequest = { confirm = false; replace = false },
        title = { Text(if (replace) "Substituir a agenda local?" else "Apagar a agenda local?") },
        text = { Text(if (replace) "O novo arquivo substitui os eventos salvos no app. O calendário da USP não muda." else "O app volta a mostrar exemplos. O calendário da USP não muda.") },
        confirmButton = { TextButton({ if (replace) select() else m.remove(); confirm = false; replace = false }) { Text(if (replace) "Escolher arquivo" else "Apagar") } },
        dismissButton = { TextButton({ confirm = false; replace = false }) { Text("Cancelar") } })
    val campus = m.campus
    var notificationsOpen by rememberSaveable(campus.connected) { mutableStateOf(false) }
    val alerts = remember(campus.terms, campus.watchRules, campus.selected) {
        alertCourses(campus.terms, campus.watchRules, campus.selected)
    }
    val notificationStatus = if (campus.connected) rememberNotificationStatus(campus, notificationsOpen) else null
    if (campus.connected && notificationsOpen) {
        NotificationCenter(campus, alerts, notificationStatus) { notificationsOpen = false }
    }
    var choosingStart by rememberSaveable { mutableStateOf(false) }
    if (choosingStart) StartDialog(m) { choosingStart = false }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = pageSpace,
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { Header("Ajustes") }
        item { Account(m) }
        item {
            Column(Modifier.fillMaxWidth().clip(groupShape), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth().background(c.surfaceContainerLow)
                    .clickable(role = Role.Button) { choosingStart = true }
                    .heightIn(min = 76.dp).padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Tela inicial", style = type.bodyLarge)
                        Text(m.start.label, style = type.bodyMedium, color = c.primary, fontWeight = SemiBold)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
                }
                Text("Na aba Hoje", Modifier.padding(start = 18.dp, top = 16.dp, bottom = 6.dp).semantics { heading() },
                    style = type.titleMedium, color = c.primary)
                val priority = if (m.showMaterials && (m.campus.active || !hasCalendar))
                    "Salvos e materiais primeiro" else "Salvos primeiro"
                PreferenceSwitch(priority, !m.eventsFirst) { m.prioritize(!it) }
                if (m.campus.active || !hasCalendar) {
                    PreferenceSwitch("Mostrar materiais", m.showMaterials) { m.showMaterials(it) }
                }
            }
        }
        if (campus.connected) item {
            NotificationHealth(alerts.size, notificationStatus) { notificationsOpen = true }
        }
        if (!m.campus.active) {
            item {
                LocalSection("Calendário") {
                    Text(when {
                        m.failedLoad -> "Não foi possível abrir a agenda. Importe o arquivo de novo."
                        hasCalendar -> "Horário de Brasília · Atualização manual"
                        else -> "Agenda de exemplo"
                    }, style = type.bodyMedium, color = if (m.failedLoad) c.error else c.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton({ if (hasCalendar) replace = true else select() },
                        Modifier.fillMaxWidth(), enabled = !m.busy) {
                        Text(if (hasCalendar) "Substituir arquivo .ics" else "Importar arquivo .ics")
                    }
                    WebButton(m, "Exportar no e-Disciplinas", "calendar/export.php")
                    if (hasCalendar) TextButton({ confirm = true }, enabled = !m.busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = c.error)) {
                        Text("Apagar agenda local")
                    }
                }
            }
            item {
                LocalSection("Moodle USP") {
                    WebButton(m, "Portal da USP", "my/")
                    FilledTonalButton(m::checkUsp, Modifier.fillMaxWidth(), enabled = !m.checking) {
                        Text(if (m.checking) "Consultando…" else "Verificar conexão")
                    }
                    m.status?.let {
                        Text(it, Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = type.bodyMedium)
                    }
                }
            }
        }
        item { ThemeSection() }
        item { UpdateSection() }
    }
}

@Composable private fun ThemeSection() {
    val chosen = LocalAppearance.current
    val context = androidx.compose.ui.platform.LocalContext.current
    Column {
        Text("Tema", Modifier.padding(start = 18.dp, bottom = 6.dp).semantics { heading() },
            style = type.titleMedium, color = c.primary)
        Column(Modifier.fillMaxWidth().clip(groupShape).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Appearance.entries.forEach { mode ->
                val selected = chosen == mode
                Row(Modifier.fillMaxWidth().background(if (selected) c.secondaryContainer else c.surfaceContainerLow)
                    .selectable(selected, role = Role.RadioButton) { context.chooseAppearance(mode) }
                    .heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected, onClick = null)
                    Text(mode.label, Modifier.weight(1f), style = type.bodyLarge,
                        color = if (selected) c.onSecondaryContainer else c.onSurface,
                        fontWeight = if (selected) SemiBold else Normal)
                }
            }
        }
    }
}

@Composable private fun PreferenceSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().background(c.surfaceContainerLow)
        .toggleable(checked, role = Role.Switch, onValueChange = change)
        .heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = type.bodyLarge)
        Switch(checked, onCheckedChange = null)
    }
}

@Composable private fun StartDialog(m: StudyModel, close: () -> Unit) {
    CampusAlert(onDismissRequest = close, title = { Text("Tela inicial") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
            Start.entries.forEach { value ->
                val chosen = m.start == value
                Row(Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton) {
                    m.choose(value)
                    close()
                }.heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RadioButton(chosen, onClick = null)
                    Text(value.label, Modifier.weight(1f).padding(vertical = 10.dp), style = type.bodyLarge,
                        fontWeight = if (chosen) SemiBold else Normal)
                }
            }
        }
    }, confirmButton = { TextButton(close) { Text("Cancelar") } })
}

@Composable private fun LocalSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = groupShape, color = c.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text(title, Modifier.padding(bottom = 6.dp).semantics { heading() }, style = type.titleMedium)
            content()
        }
    }
}
