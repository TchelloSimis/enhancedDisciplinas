package com.tchello.edisciplinas.ui

import android.view.Gravity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

// A single scroll owner below a fixed header. A dismissal request never hides a dirty form by itself.
@Composable internal fun CampusSheet(title: String, dismiss: () -> Unit, canDismiss: Boolean = true, body: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL) }
        DialogBars()
        val close = remember { FocusRequester() }
        LaunchedEffect(close, canDismiss) { if (canDismiss) close.requestFocus() }
        Surface(Modifier.widthIn(max = 540.dp).fillMaxWidth().semantics { paneTitle = title },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = c.surface) {
            Column(Modifier.imePadding().padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = type.titleLarge)
                    IconButton(dismiss, Modifier.size(48.dp).focusRequester(close), enabled = canDismiss) {
                        Icon(Icons.Rounded.Close, "Fechar: $title")
                    }
                }
                Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = body)
            }
        }
    }
}