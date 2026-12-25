package com.tchello.edisciplinas.ui

import com.tchello.edisciplinas.ui.Setting.*

internal enum class Setting(val group: String, val sheet: Boolean = false) {
    START("Uso diário", true), PRIORITY("Uso diário"), MATERIALS("Uso diário"),
    REFRESH("Conta USP e avisos"), NOTICES("Conta USP e avisos", true),
    PORTAL("Conta USP e avisos"), EXIT("Conta USP e avisos"),
    IMPORT("Modo local e calendário"), EXPORT("Modo local e calendário"), REMOVE("Modo local e calendário"),
    LOGIN("Moodle USP"), PUBLIC_PORTAL("Moodle USP"), CHECK("Moodle USP"), RETURN("Moodle USP"), CLEAR("Moodle USP"),
    PRIVACY("Aplicativo", true), UPDATES("Aplicativo", true)
}

internal data class SettingRow(val id: Setting, val top: Int, val bottom: Int)
internal fun settingsRows(connected: Boolean, calendar: Boolean): List<SettingRow> {
    val ids = buildList {
        add(START); add(PRIORITY)
        if (connected || !calendar) add(MATERIALS)
        if (connected) addAll(listOf(REFRESH, NOTICES, PORTAL, EXIT)) else {
            add(IMPORT); add(EXPORT)
            if (calendar) add(REMOVE)
            addAll(listOf(LOGIN, PUBLIC_PORTAL, CHECK, RETURN, CLEAR))
        }
        add(PRIVACY); add(UPDATES)
    }
    return ids.mapIndexed { i, id -> SettingRow(id,
        if (id.group == ids.getOrNull(i - 1)?.group) 4 else 20,
        if (id.group == ids.getOrNull(i + 1)?.group) 4 else 20) }
}
internal fun inlineModes(available: Int, widest: Int, density: Float) =
    available - 6 * density >= 3 * maxOf(48 * density, widest + 12 * density)
internal fun stackValue(label: Int, value: Int, available: Int, density: Float) =
    value > 0 && label + value + 14 * density > available