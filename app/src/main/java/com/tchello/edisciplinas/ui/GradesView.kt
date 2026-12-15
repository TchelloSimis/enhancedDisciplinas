package com.tchello.edisciplinas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.tchello.edisciplinas.moodle.GradeItem
import com.tchello.edisciplinas.moodle.GradeReport
import com.tchello.edisciplinas.moodle.MoodleException
import kotlinx.coroutines.CancellationException

@Composable
internal fun GradesView(
    title: String,
    load: suspend () -> GradeReport,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    var attempt by remember(title) { mutableIntStateOf(0) }
    var report by remember(title, attempt) { mutableStateOf<GradeReport?>(null) }
    var failure by remember(title, attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(title, attempt) {
        try {
            report = load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: MoodleException) {
            failure = e.reason.description
        } catch (_: Exception) {
            failure = "Não foi possível carregar as notas."
        }
    }
    val rows = report?.items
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
                    FilledTonalIconButton(onClick = { attempt++ }, enabled = rows != null || error != null) {
                        Icon(Icons.Rounded.Refresh, "Atualizar notas")
                    }
                }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text(title, Modifier.padding(bottom = 10.dp), style = type.titleLarge,
                            color = c.onSurfaceVariant)
                    }
                    when {
                        error != null -> item {
                            Surface(shape = RoundedCornerShape(28.dp), color = c.errorContainer) {
                                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(error, style = type.bodyLarge)
                                    Button(onClick = { attempt++ }) { Text("Tentar novamente") }
                                }
                            }
                        }
                        rows == null -> item {
                            LinearProgressIndicator(Modifier.fillMaxWidth().semantics {
                                contentDescription = "Carregando notas"
                            })
                        }
                        rows.isEmpty() -> item {
                            Text("Nenhuma nota disponível.", style = type.bodyLarge, color = c.onSurfaceVariant)
                        }
                        else -> items(rows) { GradeCard(it) }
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
