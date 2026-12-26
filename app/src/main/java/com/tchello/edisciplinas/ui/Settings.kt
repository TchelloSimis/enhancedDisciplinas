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
import suite.updates.releaseState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import com.tchello.edisciplinas.ui.Setting.*

@Composable internal fun WebButton(m: StudyModel, label: String, path: String) {
    TextButton(onClick = {m.campus.web("https://edisciplinas.usp.br/$path")}) {
        Text(label)
    }
}

@Composable internal fun Settings(m: StudyModel) {
    val campus = m.campus
    val hasCalendar = m.imported != null || m.failedLoad
    val rows = settingsRows(campus.connected, hasCalendar)
    val list = rememberLazyListState()
    val info = releaseState()
    var pending by rememberSaveable { mutableStateOf<Setting?>(null) }
    var returnTo by remember { mutableStateOf<Setting?>(null) }
    val alerts = remember(campus.terms, campus.watchRules, campus.selected) {
        alertCourses(campus.terms, campus.watchRules, campus.selected)
    }
    val health = if (campus.connected) rememberNotificationStatus(campus, m.settingsSheet == NOTICES) else null
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !m.busy && !campus.active) m.importFile(uri)
    }
    fun select() {
        if (!m.busy && !campus.active) try { picker.launch(arrayOf("*/*")) }
        catch (_: Exception) { m.pickerFailure() }
    }
    fun close() {
        returnTo = m.settingsSheet
        m.settingsSheet = null
    }
    when (m.settingsSheet) {
        START -> StartSheet(m, ::close)
        NOTICES -> if (campus.connected && campus.preferencesReady) NotificationCenter(campus, alerts, health, ::close)
        UPDATES -> CampusSheet("Atualizações", ::close) { UpdateSection() }
        PRIVACY -> CampusSheet("Privacidade", ::close) { Privacy() }
        else -> Unit
    }
    if ((pending == EXIT && campus.connected) || (pending == CLEAR && !campus.active)) ExitConfirmation(m) { pending = null }
    if ((pending == IMPORT || pending == REMOVE) && !campus.active) {
        val replace = pending == IMPORT
        CampusAlert(onDismissRequest = { pending = null },
            title = { Text(if (replace) "Substituir a agenda local?" else "Apagar a agenda local?") },
            text = { Text(if (replace) "O novo arquivo substitui os eventos salvos no app. O calendário da USP não muda."
                else "O app volta a mostrar exemplos. O calendário da USP não muda.") },
            confirmButton = { TextButton({ pending = null; if (replace) select() else m.remove() }, enabled = !m.busy) {
                Text(if (replace) "Escolher arquivo" else "Apagar") } },
            dismissButton = { TextButton({ pending = null }) { Text("Cancelar") } })
    }
    LaunchedEffect(returnTo) {
        val id = returnTo ?: return@LaunchedEffect
        if (list.layoutInfo.visibleItemsInfo.none { it.key == id.name }) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) list.scrollToItem(index + 2)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val narrow = maxWidth < 356.dp
        val margin = if (narrow) 16.dp else 20.dp
        val spacing = PaddingValues(start = margin, end = margin, top = 20.dp, bottom = pageBottomDp.dp)
        LazyColumn(Modifier.widthIn(max = 506.dp).fillMaxSize(), state = list, contentPadding = spacing) {
            item("title") {
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    Text("Ajustes", Modifier.semantics { heading() }, style = type.headlineLarge,
                        fontSize = if (narrow) 27.sp else 30.sp, fontWeight = FontWeight(680))
                }
            }
            item("appearance") { Section("Aparência", first = true); ThemeSection(narrow) }
            items(rows, key = { it.id.name }) { row ->
                val id = row.id
                if (row.top == 20) Section(id.group) else Spacer(Modifier.height(3.dp))
                val shape = RoundedCornerShape(row.top.dp, row.top.dp, row.bottom.dp, row.bottom.dp)
                val focus = remember { FocusRequester() }
                if (returnTo == id) LaunchedEffect(id) {
                    withFrameNanos { }
                    focus.requestFocus(); returnTo = null
                }
                val base = Modifier.fillMaxWidth().clip(shape).background(c.surfaceContainer).focusRequester(focus)
                val open: () -> Unit = {
                    if (id.sheet) m.settingsSheet = id
                }
                when (id) {
                    START -> SettingEntry(base, "Tela inicial", m.start.label, open = open)
                    PRIORITY -> PreferenceSwitch(base,
                        if (m.showMaterials && (campus.active || !hasCalendar)) "Salvos e materiais primeiro em Hoje" else "Salvos primeiro em Hoje",
                        !m.eventsFirst) { m.prioritize(!it) }
                    MATERIALS -> PreferenceSwitch(base, "Mostrar materiais em Hoje", m.showMaterials, m::showMaterials)
                    REFRESH -> Column {
                        Action(base, when {
                            campus.saving -> "Salvando cópia…"
                            campus.writingRule -> "Salvando preferências…"
                            campus.opening != null -> "Abrindo disciplina…"
                            campus.syncing -> "Atualizando disciplinas…"
                            else -> "Atualizar disciplinas"
                        }, enabled = campus.canRefresh, click = campus::refresh)
                        Coverage(campus)
                    }
                    NOTICES -> {
                        val value = when (alerts.size) { 0 -> "Desativadas"; 1 -> "1 disciplina"; else -> "${alerts.size} disciplinas" }
                        if (campus.preferencesReady) {
                            SettingEntry(base, "Notificações", value, health?.warning?.takeIf { alerts.isNotEmpty() }, open)
                        } else Action(base, "Notificações indisponíveis", enabled = false, click = {})
                    }
                    PUBLIC_PORTAL, PORTAL -> Action(base, "Abrir portal da USP") { campus.web() }
                    EXIT -> Action(base, "Sair neste aparelho", enabled = !campus.saving && !campus.writingRule,
                        danger = true) { pending = EXIT }
                    LOGIN -> Action(base, "Entrar com a USP", enabled = !m.busy) { m.local(false); campus.signIn() }
                    RETURN -> Action(base, "Voltar à entrada", enabled = !m.busy) { m.local(false) }
                    CLEAR -> Action(base, "Limpar sessão local da USP", enabled = !m.busy, danger = true) { pending = CLEAR }
                    IMPORT -> Action(base, if (hasCalendar) "Substituir arquivo .ics" else "Importar arquivo .ics",
                        enabled = !m.busy, status = listOfNotNull(when {
                            m.busy || m.failedLoad -> null
                            hasCalendar -> "Horário de Brasília · Atualização manual"
                            else -> "Agenda de exemplo"
                        }, m.agendaStatus).joinToString("\n"), failed = m.agendaError) {
                            if (hasCalendar) pending = IMPORT else select()
                        }
                    EXPORT -> Action(base, "Exportar no e-Disciplinas") { campus.web("${com.tchello.edisciplinas.auth.SITE}/calendar/export.php") }
                    REMOVE -> Action(base, "Apagar agenda local", enabled = !m.busy, danger = true) { pending = REMOVE }
                    CHECK -> Action(base, if (m.checking) "Consultando…" else "Verificar conexão", enabled = !m.checking,
                        status = m.status, click = m::checkUsp)
                    PRIVACY -> SettingEntry(base, "Privacidade", open = open)
                    UPDATES -> SettingEntry(base, "Atualizações", info.display.summary, open = open)
                }
            }
        }
    }
}

@Composable private fun Section(label: String, first: Boolean = false) {
    Text(label, Modifier.padding(top = if (first) 9.dp else 18.dp, bottom = 6.dp).semantics { heading() },
        style = type.titleMedium, fontSize = 18.sp, fontWeight = FontWeight(640))
}

@Composable private fun ThemeSection(narrow: Boolean) {
    val chosen = LocalAppearance.current
    val context = LocalContext.current
    val measure = rememberTextMeasurer()
    val style = type.labelLarge.copy(fontSize = if (narrow) 13.sp else 14.sp, fontWeight = FontWeight.Medium)
    val width = Appearance.entries.maxOf { measure.measure(it.label, style, softWrap = false).size.width }
    val density = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val horizontal = inlineModes(constraints.maxWidth, width, density)
        val shape = RoundedCornerShape(28.dp)
        val base = Modifier.fillMaxWidth().clip(shape).background(c.surfaceContainer).selectableGroup().padding(3.dp)
        val option: @Composable (Appearance, Modifier) -> Unit = { mode, modifier ->
            val selected = chosen == mode
            Box(modifier.clip(RoundedCornerShape(26.dp))
                .then(if (selected) Modifier.background(c.primary) else Modifier)
                .selectable(selected, role = Role.RadioButton) { context.chooseAppearance(mode) }
                .heightIn(min = 48.dp).padding(6.dp), contentAlignment = Alignment.Center) {
                Text(mode.label, style = style, textAlign = TextAlign.Center,
                    color = if (selected) c.surface else c.onSurface)
            }
        }
        if (horizontal) Row(base) { Appearance.entries.forEach { option(it, Modifier.weight(1f)) } }
        else Column(base, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Appearance.entries.forEach { option(it, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable private fun SettingEntry(modifier: Modifier, label: String, value: String = "", warning: String? = null, open: () -> Unit) {
    val measure = rememberTextMeasurer()
    val name = type.bodyLarge.copy(fontWeight = FontWeight(550))
    val detail = type.bodyMedium.copy(fontSize = 15.sp)
    val density = LocalDensity.current.density
    Row(modifier.clickable(role = Role.Button, onClick = open).heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stack = stackValue(measure.measure(label, name, softWrap = false).size.width,
                    measure.measure(value, detail, softWrap = false).size.width, constraints.maxWidth, density)
                if (stack) Column {
                    Text(label, style = name); Text(value, style = detail, color = c.onSurfaceVariant)
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), style = name)
                    if (value.isNotBlank()) Text(value, style = detail, color = c.onSurfaceVariant)
                }
            }
            if (warning != null) Text(warning, color = c.error, style = type.bodyMedium)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(21.dp), tint = c.primary)
    }
}

@Composable private fun Action(modifier: Modifier, label: String, enabled: Boolean = true, danger: Boolean = false,
                               status: String? = null, failed: Boolean = false, click: () -> Unit) {
    Column(modifier.clickable(enabled = enabled, role = Role.Button, onClick = click).heightIn(min = 52.dp)
        .padding(horizontal = 14.dp, vertical = 7.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.Center) {
        Text(label, style = type.bodyLarge, fontWeight = SemiBold,
            color = if (!enabled) c.onSurfaceVariant else if (danger) c.error else c.primary)
        if (!status.isNullOrBlank()) Text(status, style = type.bodyMedium, color = if (failed) c.error else c.onSurfaceVariant)
    }
}

@Composable private fun PreferenceSwitch(modifier: Modifier, label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(modifier.toggleable(checked, role = Role.Switch, onValueChange = change)
        .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = type.bodyLarge)
        Switch(checked, onCheckedChange = null)
    }
}

@Composable private fun StartSheet(m: StudyModel, close: () -> Unit) {
    CampusSheet("Tela inicial", close) {
        Column(Modifier.selectableGroup()) {
            Start.entries.forEach { value ->
                val chosen = m.start == value
                Row(Modifier.fillMaxWidth().clip(groupShape).background(if (chosen) c.secondaryContainer else c.surface)
                    .selectable(chosen, role = Role.RadioButton) { m.choose(value); close() }
                    .heightIn(min = 54.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RadioButton(chosen, onClick = null)
                    Text(value.label, Modifier.weight(1f).padding(vertical = 10.dp), style = type.bodyLarge,
                        color = if (chosen) c.onSecondaryContainer else c.onSurface, fontWeight = if (chosen) SemiBold else Normal)
                }
            }
        }
        Text("A última aba de estudo pode ser Hoje, Disciplinas ou Biblioteca. A Biblioteca abre em Tudo.",
            style = type.bodyMedium, color = c.onSurfaceVariant)
    }
}

@Composable private fun Privacy() {
    Text("Conta USP", style = type.titleMedium, modifier = Modifier.semantics { heading() })
    Text("Você entra na página da USP. O app guarda o acesso protegido no aparelho, não a senha. Ao confirmar uma entrega, o texto e o arquivo escolhidos vão para o Moodle.")
    Text("Avisos", style = type.titleMedium, modifier = Modifier.semantics { heading() })
    Text("O app pode consultar novidades em segundo plano. Os avisos podem mostrar títulos de materiais. Confira a tela bloqueada nas configurações do Android.")
    Text("Neste aparelho", style = type.titleMedium, modifier = Modifier.semantics { heading() })
    Text("Sair remove o acesso salvo, cookies, dados de leitura, marcadores e avisos da conta. Não revoga o acesso na USP. A agenda importada é apagada separadamente no modo local. Cópias exportadas ficam no destino que você escolheu.")
    Text("Atualizações", style = type.titleMedium, modifier = Modifier.semantics { heading() })
    Text("A consulta pública ao GitHub informa seu endereço IP, mas não envia dados acadêmicos nem a sessão USP. Você pode desativar a busca automática em Atualizações.")
}
