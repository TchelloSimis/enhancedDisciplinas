package com.tchello.edisciplinas.ui

import android.content.Context
import android.content.SharedPreferences
import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle

private const val KEY = "mode"
internal const val PDF_APPEARANCE = "pdf.web.appearance"
internal val LocalAppearance = compositionLocalOf { Appearance.System }

private fun Context.appearancePreferences() = getSharedPreferences("suite_appearance", Context.MODE_PRIVATE)

internal fun Context.chooseAppearance(value: Appearance) {
    appearancePreferences().edit().putInt(KEY, value.code).apply()
}

@Composable
private fun rememberAppearance(): Appearance {
    val context = LocalContext.current
    val preferences = remember(context) { context.appearancePreferences() }
    fun current() = Appearance.read(preferences.all[KEY])
    var mode by remember(preferences) { mutableStateOf(current()) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY || key == null) mode = current()
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { mode = current() }
    return mode
}

private fun Window.applyBarContrast(dark: Boolean) {
    val controller = WindowCompat.getInsetsController(this, decorView)
    controller.isAppearanceLightStatusBars = !dark
    controller.isAppearanceLightNavigationBars = !dark
}

@Composable
internal fun DialogBars(fullScreen: Boolean = false) {
    // Dialog content is hosted by a separate window, not the Activity decor.
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val dark = LocalAppearance.current.dark(isSystemInDarkTheme())
    SideEffect {
        if (fullScreen) {
            window.isNavigationBarContrastEnforced = false
            if (android.os.Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
            }
        }
        window.applyBarContrast(dark)
    }
}

@Composable
internal fun CampusTheme(window: Window, readerMode: Appearance? = null, content: @Composable () -> Unit) {
    // :pdfweb receives the mode explicitly; SharedPreferences is not process-safe.
    val mode = readerMode ?: rememberAppearance()
    val dark = mode.dark(isSystemInDarkTheme())
    val context = LocalContext.current
    val colors = remember(context, dark, LocalConfiguration.current) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    SideEffect { window.applyBarContrast(dark) }
    CompositionLocalProvider(LocalAppearance provides mode) {
        MaterialTheme(colorScheme = colors, typography = campusType, content = content)
    }
}

@Composable
internal fun CampusAlert(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = title, text = text, dismissButton = dismissButton,
        confirmButton = { DialogBars(); confirmButton() },
    )
}
