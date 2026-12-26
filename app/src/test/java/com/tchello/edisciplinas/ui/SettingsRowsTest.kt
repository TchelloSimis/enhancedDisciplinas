package com.tchello.edisciplinas.ui

import com.tchello.edisciplinas.ui.Setting.*
import org.junit.Assert.*
import org.junit.Test

class SettingsRowsTest {
    @Test fun localAndConnectedGroupsFollowCapabilitiesRecomputeCornersAndKeepActionRoles() {
        for (connected in listOf(true, false)) for (calendar in listOf(true, false)) {
            val rows = settingsRows(connected, calendar)
            val ids = rows.map { it.id }
            assertEquals(ids.size, ids.distinct().size)
            assertEquals(UPDATES, ids.last())
            assertEquals(listOf(UPDATES), ids.filter { it.group == "Aplicativo" })
            val headers = if (connected) listOf("Uso diário", "Conta USP e avisos", "Aplicativo")
                else listOf("Uso diário", "Modo local e calendário", "Moodle USP", "Aplicativo")
            assertEquals(headers, rows.filter { it.top == 20 }.map { it.id.group })
            assertEquals(headers, rows.filter { it.bottom == 20 }.map { it.id.group })
            assertEquals(if (connected) EXIT else CLEAR, ids[ids.lastIndex - 1])
            assertEquals(connected || !calendar, MATERIALS in ids)
            assertEquals(connected, NOTICES in ids)
            assertEquals(!connected && calendar, REMOVE in ids)
            assertEquals(if (connected || !calendar) 4 else 20, rows.single { it.id == PRIORITY }.bottom)
            assertEquals(20, rows.single { it.id == UPDATES }.bottom)
            assertEquals(20, rows.single { it.id == UPDATES }.top)
            assertEquals(connected, REFRESH in ids)
            assertFalse(REFRESH.sheet || IMPORT.sheet || CHECK.sheet)
            assertEquals(listOf(START, NOTICES, UPDATES), Setting.entries.filter { it.sheet })
            assertEquals(if (connected) listOf(START, NOTICES, UPDATES) else listOf(START, UPDATES),
                ids.filter { it.sheet })
        }
    }
    @Test fun finalPixelWidthsDecideModeAndValueStacking() {
        assertTrue(inlineModes(288, 75, 1f))
        assertFalse(inlineModes(288, 95, 1f))
        assertFalse(inlineModes(140, 22, 1f))
        assertTrue(stackValue(123, 110, 246, 1f))
        assertFalse(stackValue(123, 110, 247, 1f))
    }
}
