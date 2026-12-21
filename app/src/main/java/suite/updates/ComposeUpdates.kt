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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable private fun releaseState(): Updates.Info {
    val context = LocalContext.current
    var info by remember(context) { mutableStateOf(Updates.info(context)) }
    DisposableEffect(context) {
        val dispose = Updates.watch { info = Updates.info(context) }
        onDispose { dispose() }
    }
    return info
}

@Composable internal fun UpdateDot(modifier: Modifier = Modifier) {
    if (releaseState().url != null) {
        val text = label("Atualização disponível", "Update available")
        Box(modifier.offset(x=4.dp,y=(-4).dp).size(7.dp).background(MaterialTheme.colorScheme.primary,CircleShape)
            .semantics { contentDescription = text })
    }
}

@Composable internal fun UpdateSection() {
    val context = LocalContext.current
    val info = releaseState()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(info.title, style = MaterialTheme.typography.titleMedium)
        Text(info.status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).toggleable(info.auto,role=Role.Switch) { Updates.auto(context,it) }, verticalAlignment=Alignment.CenterVertically) {
            Text(label("Verificar automaticamente", "Check automatically"), Modifier.weight(1f).padding(end=8.dp))
            Switch(checked=info.auto, onCheckedChange=null)
        }
        if (info.url != null) Button(onClick={ Updates.open(context) }) {
            Text(label("Abrir versão no GitHub", "Open release on GitHub"))
        }
        TextButton(onClick={ Updates.check(context,true) }, enabled=!info.busy) {
            Text(label("Verificar agora", "Check now"))
        }
    }
}
