package com.tchello.edisciplinas.ui

import android.app.ActivityManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.SemiBold
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.tchello.edisciplinas.*
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

internal data class NotificationStatus(
    val allowed: Boolean?, val scheduled: Boolean?, val powerSave: Boolean,
    val restricted: Boolean, val stamps: Map<String, *>
) {
    private fun time(key: String) = stamps[key] as? Long ?: 0L
    val failed get() = time("background") > time("bgOk")
    fun stamp(key: String) = time(key).takeIf { it > 0 }?.let {
        Instant.ofEpochMilli(it).atZone(uspZone).format(DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm", pt))
    }
    val warning get() = when {
        allowed == false -> "Bloqueadas pelo Android"
        scheduled == false -> "Verificação automática desativada"
        restricted -> "Segundo plano restrito"
        powerSave -> "Economia de bateria ativa"
        failed -> "Falha na última verificação automática"
        else -> null
    }
}

private fun status(context: Context): NotificationStatus {
    // Optimized is Android's default, not evidence of a restriction or a missed alert.
    val restricted = runCatching { context.getSystemService(ActivityManager::class.java).isBackgroundRestricted }
        .getOrDefault(false) || runCatching {
        context.getSystemService(UsageStatsManager::class.java).appStandbyBucket >= UsageStatsManager.STANDBY_BUCKET_RESTRICTED
    }.getOrDefault(false)
    return NotificationStatus(
        allowed = runCatching { Changes.enabled(context) }.getOrNull(),
        scheduled = runCatching { Changes.scheduled(context) }.getOrNull(),
        powerSave = runCatching { context.getSystemService(PowerManager::class.java).isPowerSaveMode }.getOrDefault(false),
        restricted = restricted,
        stamps = runCatching { Changes.diagnostics(context).all }.getOrNull().orEmpty()
    )
}

@Composable internal fun rememberNotificationStatus(campus: Campus, open: Boolean): NotificationStatus? {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var state by remember(context) { mutableStateOf<NotificationStatus?>(null) }
    LaunchedEffect(context, lifecycle, open, campus.watchRules, campus.checkingNow) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val changes = Channel<Unit>(Channel.CONFLATED)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { changes.trySend(Unit) }
            }
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
                addAction(NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED)
                addAction(NotificationManager.ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED)
            }
            val registered = runCatching {
                ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            }.isSuccess
            try {
                while (isActive) {
                    state = withContext(Dispatchers.IO) { status(context) }
                    // Job status, diagnostics and background limits have no shared broadcast.
                    withTimeoutOrNull(5_000L) { changes.receive() }
                }
            } finally {
                if (registered) context.unregisterReceiver(receiver)
                changes.close()
            }
        }
    }
    return state
}

@Composable internal fun NotificationHealth(count: Int, status: NotificationStatus?, open: () -> Unit) {
    val warning = status?.warning?.takeIf { count > 0 }
    val summary = when (count) {
        0 -> "Desativadas"
        1 -> "1 disciplina"
        else -> "$count disciplinas"
    }
    Surface(onClick = open, color = c.surfaceContainerLow, shape = groupShape, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 76.dp).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Notificações", style = type.bodyLarge)
                Text(summary, style = type.bodyMedium, color = c.primary, fontWeight = SemiBold)
                if (warning != null) Text(warning, style = type.bodyMedium, color = c.error)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
        }
    }
}

// Some Android variants omit specific settings panels. Never request an exemption.
private fun Context.openSettings(panel: Intent? = null) {
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
    for (target in listOfNotNull(panel, details)) {
        if (runCatching { startActivity(target) }.isSuccess) return
    }
    Toast.makeText(this, "Ajustes indisponíveis neste aparelho.", Toast.LENGTH_SHORT).show()
}

@Composable internal fun DeliveryStatus(campus: Campus, health: NotificationStatus, active: Boolean) {
    val context = LocalContext.current
    if (!active && !health.restricted && !health.powerSave) return
    Surface(color = c.surfaceContainerLow, shape = groupShape) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (active) {
                if (health.allowed == false) {
                    Text("Notificações bloqueadas pelo Android", style = type.titleMedium, color = c.error)
                    TextButton({ context.openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }) { Text("Permitir no Android") }
                }
                if (health.scheduled == false) {
                    Text("Verificação automática desativada", style = type.titleMedium, color = c.error)
                    TextButton({
                        if (!runCatching { Changes.schedule(context, campus.watchRules) }.getOrDefault(false))
                            Toast.makeText(context, "Não foi possível reagendar.", Toast.LENGTH_SHORT).show()
                    }, enabled = !campus.writingRule) { Text("Reagendar") }
                }
                if (health.allowed == null || health.scheduled == null)
                    Text("Estado do Android indisponível", style = type.bodyMedium, color = c.onSurfaceVariant)
            }
            if (health.restricted) {
                Text("Atividade em segundo plano restrita.", style = type.titleMedium, color = c.error)
                TextButton({ context.openSettings() }) { Text("Ajustes do app") }
            }
            if (health.powerSave) {
                Text("A economia de bateria pode atrasar os avisos.", style = type.titleMedium, color = c.error)
                TextButton({ context.openSettings(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }) { Text("Economia de bateria") }
            }
            if (active) {
                if (health.failed) Text("Falha na última verificação automática", style = type.bodyMedium, color = c.error)
                if (health.scheduled == true) Text("Intervalo solicitado: 15 min", style = type.bodyMedium)
                health.stamp("bgOk")?.let { Text("Última verificação bem-sucedida: $it", style = type.bodyMedium) }
                health.stamp("posted")?.let { Text("Última notificação: $it", style = type.bodyMedium) }
            }
        }
    }
}
