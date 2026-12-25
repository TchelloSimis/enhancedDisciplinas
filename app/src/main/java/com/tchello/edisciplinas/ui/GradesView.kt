package com.tchello.edisciplinas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import com.tchello.edisciplinas.GradeAnchors
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.unit.dp
import com.tchello.edisciplinas.Campus
import com.tchello.edisciplinas.LastRead
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.tchello.edisciplinas.moodle.GradeItem
import com.tchello.edisciplinas.moodle.GradeReport
import com.tchello.edisciplinas.moodle.MoodleException
import kotlinx.coroutines.CancellationException

@Composable
internal fun GradesView(
    campus: Campus, title: String,
    load: suspend () -> GradeReport,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember(attempt) { mutableStateOf(true) }
    var failure by remember(attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(attempt) {
        try {
            campus.gradeRead = LastRead(load())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            campus.gradeRead = campus.gradeRead?.afterFailure(e)
            failure = (e as? MoodleException)?.reason?.description ?: "Não foi possível carregar as notas."
        } finally { loading = false }
    }
    val report = campus.gradeRead
    val rows = report?.data?.items
    val anchors = remember { GradeAnchors() }
    val rowKeys = remember(rows) { anchors.keys(rows.orEmpty()) }
    val error = failure
    Surface(Modifier.fillMaxSize().semantics { paneTitle = "Notas" }, color = c.surface) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 700.dp).fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar")
                    }
                    Text("Notas", Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
                        style = type.headlineMedium, fontWeight = SemiBold)
                    FilledTonalIconButton(onClick = { attempt++ }, enabled = !loading) {
                        Icon(Icons.Rounded.Refresh, "Atualizar notas")
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().semantics {
                    contentDescription = "Carregando notas"
                })
                if (error != null && report != null) Text("$error Última leitura: ${report.stamp}.",
                    Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = type.bodySmall, color = c.error)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text(title, Modifier.padding(bottom = 10.dp), style = type.titleLarge,
                            color = c.onSurfaceVariant)
                    }
                    when {
                        error != null && rows == null -> item {
                            Surface(shape = RoundedCornerShape(28.dp), color = c.errorContainer) {
                                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(error, style = type.bodyLarge)
                                    Button(onClick = { attempt++ }) { Text("Tentar novamente") }
                                }
                            }
                        }
                        rows == null -> Unit
                        rows.isEmpty() -> item {
                            Text("Nenhuma nota disponível.", style = type.bodyLarge, color = c.onSurfaceVariant)
                        }
                        else -> items(rows.size, key = { rowKeys[it] }) { GradeCard(rows[it]) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeCard(item: GradeItem) {
    val total = item.courseTotal
    val fill = if (total && item.grade != null) c.primaryContainer else c.surfaceContainerLow
    Surface(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        color = fill, shape = RoundedCornerShape(if (total) 32.dp else 20.dp)) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.name, style = type.titleMedium, fontWeight = SemiBold)
            if (item.grade == null) {
                Text("Sem nota", style = type.bodyLarge, color = c.onSurfaceVariant)
            } else {
                Text(item.grade, style = if (total) type.displaySmall else type.headlineSmall, fontWeight = SemiBold)
            }
        }
    }
}