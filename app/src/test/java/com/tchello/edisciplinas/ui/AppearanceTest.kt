package com.tchello.edisciplinas.ui

import org.junit.Assert.*
import org.junit.Test

class AppearanceTest {
    @Test fun validatesStoredModeAndFollowsSystemOnlyWhenRequested() {
        for (night in listOf(false, true)) {
            for (raw in listOf(null, -1, 0, 3, "2", true, 2L)) {
                assertEquals(Appearance.System, Appearance.read(raw))
                assertEquals(night, Appearance.read(raw).dark(night))
            }
            assertFalse(Appearance.read(1).dark(night))
            assertTrue(Appearance.read(2).dark(night))
        }
        Appearance.entries.forEach { assertEquals(it, Appearance.read(it.code)) }
    }

    @Test fun isolatedReaderUsesChosenAppearanceWithoutTrustingPageStyles() {
        for (dark in listOf(false, true)) {
            val page = themedPdfPage(pdfWebHtml("<style>body{color:red}</style><p>Notas</p>", "https://example.org"), dark)
            assertTrue(page.contains(if (dark) "color-scheme:dark" else "color-scheme:light"))
            assertFalse(page.contains("color:red"))
            assertTrue(page.contains("Notas"))
        }
    }
}
