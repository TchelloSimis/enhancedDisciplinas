package com.tchello.edisciplinas.ui

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorPath
import com.tchello.edisciplinas.Entry
import org.junit.Assert.*
import org.junit.Test

class CampusIconsTest {
    private fun contours(icon: ImageVector) = (icon.root[0] as VectorPath).pathData

    @Test fun pdfBandWinsOverPreviewAndOnlyTheListAssignmentMirrors() {
        val task = Entry("1", "Curso", "Seção", "Tarefa", "", kind = "assign")
        val pdf = glyph(task.copy(pdf = "a.pdf", preview = "a.pdf"))
        assertSame(CampusIcons.PictureAsPdf, pdf)
        assertFalse(pdf.autoMirror)
        // Folha, dobra, faixa e cinco contornos das letras e seus vazios.
        assertEquals(8, contours(pdf).count { it is PathNode.MoveTo })
        val row = glyph(task)
        assertTrue(row.autoMirror)
        assertFalse(CampusIcons.Assignment.autoMirror)
        assertEquals(contours(CampusIcons.Assignment), contours(row))
    }

    @Test fun unsavedKeepsTheOuterRibbonAndCutsOutItsCentre() {
        val saved = contours(CampusIcons.Bookmark)
        val empty = contours(CampusIcons.BookmarkBorder)
        assertEquals(saved, empty.take(saved.size))
        assertTrue(empty.size > saved.size)
        assertNotEquals(saved, contours(CampusIcons.Bookmarks))
        assertNotEquals(contours(CampusIcons.NotificationsNone), contours(CampusIcons.NotificationsActive))
    }
}
