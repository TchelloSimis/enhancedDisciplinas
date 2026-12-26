package com.tchello.edisciplinas.ui

import org.junit.Assert.*
import org.junit.Test

class DockArrivalsTest {
    @Test fun compactInsetYieldsBeforeTouchTargetsAndPageClearsSafeDock() {
        for (length in 192..286) {
            val inset = dockInsetDp(length.toFloat())
            assertTrue((length - 2 * inset) / 4 >= 48f)
            if (length >= 206) assertEquals(7f, inset, 0f)
        }
        assertEquals(84, dockThicknessDp + dockBottomDp)
        assertEquals(28, pageBottomDp - dockThicknessDp - dockBottomDp)
    }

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
        assertEquals(3, dock.tap(4)) // explicit retap; active cycles are guarded by StudyPager
    }

    @Test fun swipeConfirmsOnlyAtRest() {
        val dock = DockArrivals(0)
        dock.beginDrag()
        assertNull(dock.frame(1, idle = true))
        dock.release()
        assertNull(dock.frame(1, idle = false))
        assertEquals(0, dock.selected)
        assertEquals(1, dock.frame(1, idle = true))
        assertNull(dock.frame(1, idle = true))
    }

    @Test fun dragBackAndCancellationNeverAnnounceAnIntermediatePage() {
        val dock = DockArrivals(4)
        dock.beginDrag()
        assertNull(dock.frame(3, idle = false))
        dock.release()
        assertNull(dock.frame(4, idle = true))
        assertEquals(1, dock.tap(1))
        assertNull(dock.frame(2, idle = false))
        assertEquals(4, dock.cancel())
        assertNull(dock.frame(4, idle = true))
        assertEquals(3, dock.selected)
    }

    @Test fun libraryIsOneDestinationButCancelRestoresThePhysicalFilter() {
        val dock = DockArrivals(2)
        dock.tap(3, fromDock = false)
        assertNull(dock.frame(3, idle = true))
        assertEquals(2, dock.selected)
        assertNull(dock.frame(2, idle = false))
        assertEquals(3, dock.cancel())
        assertNull(dock.frame(3, idle = true))
        dock.beginDrag()
        dock.release()
        assertNull(dock.frame(2, idle = true))
        dock.beginDrag()
        dock.release()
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
        assertNull(dock.frame(4, idle = true)) // external idle is not a swipe
        dock.beginDrag()
        dock.release()
        assertEquals(0, dock.frame(0, idle = true))
        dock.beginDrag()
        dock.release()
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

    @Test fun releaseIsSingleUseEvenOnReversalFilterAndSupersession() {
        val starts = mutableListOf<Int>()
        val dock = DockArrivals(0) { starts += it }
        dock.release() // no Start
        assertNull(dock.frame(1, true))
        assertEquals(1, dock.confirmed)
        dock.beginDrag()
        dock.release()
        assertNull(dock.frame(1, true)) // reversed
        assertNull(dock.frame(2, true))
        dock.beginDrag()
        dock.release()
        assertNull(dock.frame(3, true)) // filter
        assertEquals(3, dock.confirmed)
        assertNull(dock.frame(4, true))
        dock.beginDrag()
        dock.release()
        dock.cancel()
        dock.release()
        assertNull(dock.frame(4, true))
        assertNull(dock.frame(0, true))
        dock.beginDrag()
        dock.tap(3, fromDock = false)
        dock.release() // superseded drag
        assertNull(dock.frame(3, true))
        assertNull(dock.frame(1, true))
        assertTrue(starts.isEmpty())
        dock.beginDrag()
        dock.release()
        dock.tap(4)
        assertNull(dock.frame(4, true))
        assertNull(dock.frame(0, true))
        assertEquals(listOf(3), starts)
        dock.beginDrag()
        dock.release()
        assertEquals(1, dock.frame(1, true))
        assertNull(dock.frame(4, true))
        assertEquals(listOf(3, 1), starts)
    }

    @Test fun narrowViewportScrollsInsteadOfShrinkingTargets() {
        val rounded = dockContentDp(192f, minSlot = 48.25f)
        assertEquals(193f, rounded, 0f)
        assertEquals(0f, dockInsetDp(rounded, minSlot = 48.25f), 0f)
        for (viewport in 1..286) {
            val length = dockContentDp(viewport.toFloat())
            assertEquals(if (viewport < 192) 192f else viewport.toFloat(), length, 0f)
            assertTrue((length - 2 * dockInsetDp(length)) / 4 >= 48f)
        }
    }

    @Test fun tapGuardRejectsSlopExitReentryAndMultiplePointersButLeavesScrollAlone() {
        val tap = DockTapGuard(8f)
        assertTrue(tap.track(single = true, inside = true, distance = 8f))
        assertFalse(tap.consumeUp)
        assertFalse(tap.track(true, true, 8.01f))
        assertFalse(tap.track(true, true, 0f))
        assertTrue(tap.consumeUp)
        tap.scrollClaimed()
        assertFalse(tap.consumeUp)
        for (multiple in listOf(false, true)) {
            val rejected = DockTapGuard(8f)
            assertFalse(rejected.track(!multiple, multiple, 1f))
            assertFalse(rejected.track(true, true, 0f))
            assertTrue(rejected.consumeUp)
        }
    }

    @Test fun activeRetapAndReducedMotionNeverStartAnotherCycle() {
        assertFalse(shouldPlay(1, playing = 1, running = true, reduced = false))
        assertFalse(shouldPlay(2, playing = 1, running = true, reduced = true))
        assertTrue(shouldPlay(1, playing = 1, running = false, reduced = false))
        assertTrue(shouldPlay(2, playing = 1, running = true, reduced = false))
    }

    @Test fun actualDispatchClockDistinguishesClickDragCancelFilterAndHistory() {
        val starts = mutableListOf<Pair<Int, Int>>()
        val dock = DockArrivals(0) { starts += it to FamilyGlyph.durationMs(it) }
        dock.tap(4)
        assertEquals(listOf(3 to 470), starts) // before a single pager frame
        dock.tap(1)
        assertNull(dock.frame(4, true)) // replaced travel posted a late idle
        assertEquals(0, dock.confirmed)
        dock.frame(1, true)
        assertEquals(listOf(3 to 470, 1 to 630), starts)
        dock.beginDrag()
        dock.frame(2, true)
        dock.release()
        dock.frame(2, false)
        assertEquals(2, starts.size)
        dock.frame(2, true)
        assertEquals(2 to 590, starts.last())
        dock.frame(2, true)
        dock.tap(3, fromDock = false)
        dock.frame(3, true)
        dock.beginDrag()
        dock.frame(4, false)
        dock.cancel()
        dock.frame(4, true)
        dock.frame(3, true)
        dock.tap(0, fromDock = false)
        dock.frame(0, true)
        assertEquals(3, starts.size)
        dock.tap(0)
        assertEquals(listOf(3 to 470, 1 to 630, 2 to 590, 0 to 520), starts)
    }
}
