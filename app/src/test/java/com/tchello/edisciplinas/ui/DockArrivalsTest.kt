package com.tchello.edisciplinas.ui

import org.junit.Assert.*
import org.junit.Test

class DockArrivalsTest {
    @Test fun railNeedsFourFullHeightTargetsInsideSafeBounds() {
        assertFalse(useStudyRail(1024f, 190f))
        assertFalse(useStudyRail(840f, 205.9f))
        assertFalse(useStudyRail(839f, 560f))
        assertTrue(useStudyRail(840f, 206f))
        assertTrue(useStudyRail(920f, 400f))
    }

    @Test fun tapStartsBeforePagerMovesAndDoesNotReplayAtRest() {
        val dock = DockArrivals(0)
        assertNull(dock.frame(0, idle = true))
        assertEquals(3, dock.tap(4))
        for (page in 1..4) {
            assertNull(dock.frame(page, idle = false))
            assertEquals(0, dock.selected)
        }
        assertNull(dock.frame(4, idle = true))
        assertEquals(3, dock.selected)
        assertEquals(3, dock.tap(4)) // explicit retap; active cycles are guarded by DockMotion
    }

    @Test fun swipeConfirmsOnlyAtRest() {
        val dock = DockArrivals(0)
        assertNull(dock.frame(1, idle = false))
        assertEquals(0, dock.selected)
        assertEquals(1, dock.frame(1, idle = true))
        assertNull(dock.frame(1, idle = true))
    }

    @Test fun dragBackAndCancellationNeverAnnounceAnIntermediatePage() {
        val dock = DockArrivals(4)
        assertNull(dock.frame(3, idle = false))
        assertNull(dock.frame(4, idle = true))
        assertEquals(1, dock.tap(1))
        assertNull(dock.frame(2, idle = false))
        assertEquals(4, dock.cancel())
        assertNull(dock.frame(4, idle = true))
        assertEquals(3, dock.selected)
    }

    @Test fun libraryIsOneDestinationButCancelRestoresThePhysicalFilter() {
        val dock = DockArrivals(2)
        assertNull(dock.frame(3, idle = true))
        assertEquals(2, dock.selected)
        assertNull(dock.frame(2, idle = false))
        assertEquals(3, dock.cancel())
        assertNull(dock.frame(3, idle = true))
        assertNull(dock.frame(2, idle = true))
        assertEquals(1, dock.frame(1, idle = true))
        assertEquals(2, dock.tap(dockTarget(2, 1, true)))
        assertNull(dock.frame(3, idle = true))
    }

    @Test fun rapidRetargetNeverReplaysAnOldRequest() {
        val dock = DockArrivals(0)
        assertEquals(3, dock.tap(4))
        assertEquals(1, dock.tap(1))
        assertNull(dock.frame(4, idle = false))
        assertNull(dock.frame(1, idle = true))
        assertEquals(1, dock.selected)
        assertEquals(3, dock.frame(4, idle = true))
    }

    @Test fun cancelIgnoresTransientIdleUntilOriginalPhysicalPageIsRestored() {
        val dock = DockArrivals(3)
        dock.beginDrag()
        assertNull(dock.frame(4, idle = true))
        assertEquals(3, dock.cancel())
        assertNull(dock.frame(4, idle = true))
        assertEquals(2, dock.selected)
        assertNull(dock.frame(3, idle = true))
        dock.beginDrag()
        dock.release()
        assertEquals(3, dock.frame(4, idle = true))
    }

    @Test fun activeRetapAndReducedMotionNeverStartAnotherCycle() {
        assertFalse(shouldPlay(1, playing = 1, running = true, reduced = false))
        assertFalse(shouldPlay(2, playing = 1, running = true, reduced = true))
        assertTrue(shouldPlay(1, playing = 1, running = false, reduced = false))
        assertTrue(shouldPlay(2, playing = 1, running = true, reduced = false))
    }
}
