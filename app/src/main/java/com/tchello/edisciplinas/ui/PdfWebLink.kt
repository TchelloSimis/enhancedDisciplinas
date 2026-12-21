package com.tchello.edisciplinas.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.net.URI

internal const val PDF_WEB_URL = "pdf.web.url"

internal fun Context.copyPdfLink(url: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Link", url))
}

@Composable
internal fun PdfWebLink(url: String, dismiss: () -> Unit) {
    val context = LocalContext.current
    val appearance = LocalAppearance.current
    val link = remember(url) { safePdfLink(url) }
    var unavailable by remember(url) { mutableStateOf(false) }
    CampusAlert(
        onDismissRequest = dismiss,
        title = { Text(when {
            link == null -> "Link bloqueado"
            unavailable -> "Navegador indisponível"
            else -> "Abrir link?"
        }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (link != null) Text(URI(link).host, style = MaterialTheme.typography.titleMedium)
                Text(link ?: url.take(8192))
                if (url.length in 1..8192) TextButton(onClick = {
                    context.copyPdfLink(link ?: url)
                    dismiss()
                }) { Text("Copiar link") }
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } },
        confirmButton = {
            if (link != null && !unavailable) TextButton(onClick = {
                val intent = Intent(context, PdfWebActivity::class.java).putExtra(PDF_WEB_URL, link)
                    .putExtra(PDF_APPEARANCE, appearance.code)
                val info = intent.resolveActivityInfo(context.packageManager, 0)
                if (info == null || info.exported || info.processName != "${context.packageName}:pdfweb") {
                    unavailable = true
                } else {
                    try {
                        context.startActivity(intent)
                        dismiss()
                    } catch (_: RuntimeException) {
                        unavailable = true
                    }
                }
            }) { Text("Abrir") }
        }
    )
}
