package com.tchello.edisciplinas.ui

import org.junit.Assert.*
import org.junit.Test

class PdfLargeMathTest {
    @Test fun tallScanStartsAtTopAndReachesLastLine() {
        val frame = PdfFrame(1080, 1800, 500, 50000)
        val top = frame.fitWidth()
        assertEquals(1080f, frame.paperWidth * top.zoom, .01f)
        val start = frame.region(top)
        assertEquals(0, start.top)
        assertTrue(start.height >= 1800)
        val end = frame.region(frame.move(top, dy = -1e7f))
        assertEquals(end.fullHeight, end.top + end.height)
        assertTrue(end.top > 100000)
        assertTrue(end.width.toLong() * end.height <= PDF_DETAIL_PIXELS)
        assertEquals(PdfView(), frame.move(top, .001f))
    }

    @Test fun detailBudgetAndEdgesAtEveryScale() {
        for (w in listOf(1, 1080, 2160, 7680)) for (h in listOf(1, 1920, 4320)) {
            for (ratio in listOf(1, 10, 1000, Int.MAX_VALUE)) {
                val frame = PdfFrame(w, h, 1, ratio)
                val last = frame.region(frame.move(PdfView(), 1000f, dx = -1e9f, dy = -1e9f))
                assertTrue(last.width in 1..4096 && last.height in 1..4096)
                assertTrue(last.width.toLong() * last.height <= PDF_DETAIL_PIXELS)
                assertEquals(last.fullWidth, last.left + last.width)
                assertEquals(last.fullHeight, last.top + last.height)
            }
        }
    }

    @Test fun panReusesOverscanUntilViewportLeavesIt() {
        val f = PdfFrame(800, 1200, 800, 1200)
        val view = PdfView(4f)
        val detail = f.region(view)
        assertTrue(detail.covers(f.region(f.move(view, dy = 30f), false)))
        assertFalse(detail.covers(f.region(f.move(view, dy = 800f), false)))
        assertFalse(detail.covers(f.region(PdfView(5f), false)))
    }

    @Test fun largePageJumpDoesNotWrap() {
        assertEquals(Int.MAX_VALUE - 1, pdfIndex("2147483647", Int.MAX_VALUE))
        assertNull(pdfIndex("2147483648", Int.MAX_VALUE))
    }
}
