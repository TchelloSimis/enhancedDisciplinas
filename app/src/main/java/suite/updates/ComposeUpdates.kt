package suite.updates

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

@Composable internal fun releaseState(): Updates.Info {
    val context = LocalContext.current
    var info by remember(context) { mutableStateOf(Updates.info(context)) }
    DisposableEffect(context) {
        val dispose = Updates.watch { info = Updates.info(context) }
        onDispose { dispose() }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val deadline = info.display.deadline
    LaunchedEffect(context, lifecycle, deadline) {
        if (deadline == 0L) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val remaining = deadline * 1000L - System.currentTimeMillis()
                if (remaining <= 0 || remaining > 86_400_000L) break
                delay(minOf(remaining, 60_000L))
            }
            info = Updates.info(context) // reevaluate admission only; never issue a request here
        }
    }
    return info
}

@Composable internal fun UpdateDot(modifier: Modifier = Modifier) {
    val display = releaseState().display
    if (display.url == null) return
    val text = display.summary
    Box(
        modifier.offset(x = 4.5.dp, y = (-4.5).dp).size(10.dp)
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            .semantics { contentDescription = text },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(7.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
    }
}

@Composable internal fun UpdateSection() {
    val context = LocalContext.current
    val info = releaseState()
    val action = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text("Versão instalada: ${info.installed.ifBlank { "indisponível" }}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(info.display.status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(info.auto, role = Role.Switch) {
            Updates.auto(context, it)
        }, verticalAlignment = Alignment.CenterVertically) {
            Text(label("Busca automática", "Check automatically"), Modifier.weight(1f).padding(end = 8.dp),
                style = MaterialTheme.typography.bodyLarge)
            Switch(checked = info.auto, onCheckedChange = null)
        }
        if (info.url != null) Button(onClick = { Updates.open(context) }, modifier = action) {
            Text(label("Abrir versão no GitHub", "Open release on GitHub"), textAlign = TextAlign.Center)
        }
        TextButton(onClick = { Updates.check(context, true) }, enabled = info.display.canCheck, modifier = action) {
            Text(label("Verificar agora", "Check now"), textAlign = TextAlign.Center)
        }
    }
}