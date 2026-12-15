package com.tchello.edisciplinas.ui

import org.junit.Assert.*
import org.junit.Test

class PdfMathTest {
    @Test fun rasterFitsMeasuredViewportBeforeZooming() {
        assertEquals(720 to 960, pdfRaster(600, 800, 720, 1400, 1f))
        assertEquals(540 to 720, pdfRaster(600, 800, 1400, 720, 1f))
        assertEquals(1080 to 1440, pdfRaster(600, 800, 720, 1400, 1.5f))
        assertEquals(720 to 540, pdfRaster(800, 600, 720, 1400, 1f))
        assertEquals(720 to 960, pdfRaster(60000, 80000, 720, 1400, 1f))
    }

    @Test fun zoomRetainsFullResolutionCeiling() {
        for ((w, h) in listOf(595 to 842, 842 to 595, 1 to Int.MAX_VALUE, 1 to 1)) {
            val max = pdfRaster(w, h)
            assertEquals(max, pdfRaster(w, h, 1080, 1920, PDF_MAX_ZOOM))
            assertEquals(max, pdfRaster(w, h, Int.MAX_VALUE, Int.MAX_VALUE, 1f))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun unmeasuredViewport() { pdfRaster(600, 800, 0, 800, 1f) }

    @Test fun readerCacheBoundsBytesAndPromotesHits() {
        val pages = PdfPageCache<String>(10) { it.length }
        pages[0] = "aaaa"
        pages[1] = "bbbb"
        assertEquals("aaaa", pages[0])
        pages[2] = "ccc"
        assertNull(pages[1])
        assertEquals("aaaa", pages[0])
        pages[0] = "1234567"
        assertEquals("ccc", pages[2])
        pages[3] = "1234567890"
        assertNull(pages[0])
        assertNull(pages[2])
        pages[4] = "12345678901"
        assertNull(pages[4])
        assertEquals("1234567890", pages[3])
        assertNull(PdfPageCache<String>(10) { it.length }[3])
    }

    @Test fun cacheAlsoBoundsTinyPagesAndReleasesOnPressure() {
        val pages = PdfPageCache<Int>(100) { 1 }
        for (i in 0..4) pages[i] = i
        assertNull(pages[0])
        for (i in 1..4) assertEquals(i, pages[i])
        pages.clear()
        for (i in 1..4) assertNull(pages[i])
        pages[0] = 42
        assertEquals(42, pages[0])
    }

    @Test fun rasterLimitsAndAspect() {
        for (w in listOf(1, 595, 4096, Int.MAX_VALUE)) {
            for (h in listOf(1, 842, 9000, Int.MAX_VALUE)) {
                val (x, y) = pdfRaster(w, h)
                assertTrue(x in 1..4096 && y in 1..4096 && x * y <= 4194304)
            }
        }
        val (x, y) = pdfRaster(595, 842)
        assertEquals(595.0 / 842, x.toDouble() / y, .001)
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyPage() { pdfRaster(0, 42) }

    @Test fun pageNumbers() {
        assertEquals(0, pdfIndex("1", 1))
        assertEquals(99, pdfIndex("100", 100))
        for (bad in listOf("", "0", "-1", "2", "a", "2147483648")) assertNull(pdfIndex(bad, 1))
        assertNull(pdfIndex("1", 0))
    }

    @Test fun fingerAnchorAndPan() {
        val frame = PdfFrame(400, 400, 300, 300)
        val v = frame.move(PdfView(), 2f, 100f, -100f, 20f, -20f)
        assertEquals(PdfView(2f, -.1f, .1f), v)
        assertEquals(PdfView(2f, .25f, -.25f), frame.move(v, dx = 999f, dy = -999f))
        assertEquals(PdfView(), frame.move(v, .1f))
    }

    @Test fun rotationAndBounds() {
        val portrait = PdfFrame(400, 800, 1, 2)
        val v = portrait.move(PdfView(), 2f, dx = 80f, dy = 160f)
        assertEquals(PdfView(2f, .1f, .1f), v)
        assertEquals(PdfView(2f, 0f, .1f), PdfFrame(800, 400, 1, 2).move(v))
        assertEquals(5f, portrait.move(v, 20f).zoom, 0f)
        assertEquals(v, portrait.move(v, Float.NaN))
        assertEquals(v, PdfFrame(0, 0, 1, 2).move(v))
    }
}
