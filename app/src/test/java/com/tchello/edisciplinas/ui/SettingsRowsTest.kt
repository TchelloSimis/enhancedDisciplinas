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
            assertEquals(listOf(PRIVACY, UPDATES), ids.takeLast(2))
            assertEquals(connected || !calendar, MATERIALS in ids)
            assertEquals(connected, NOTICES in ids)
            assertEquals(!connected && calendar, REMOVE in ids)
            assertEquals(if (connected || !calendar) 4 else 20, rows.single { it.id == PRIORITY }.bottom)
            assertEquals(20, rows.single { it.id == UPDATES }.bottom)
            assertEquals(20, rows.single { it.id == PRIVACY }.top)
            assertEquals(connected, REFRESH in ids)
            assertFalse(REFRESH.sheet || IMPORT.sheet || CHECK.sheet)
            assertTrue(START.sheet && NOTICES.sheet && UPDATES.sheet && PRIVACY.sheet)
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
