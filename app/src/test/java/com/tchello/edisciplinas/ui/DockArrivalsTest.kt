package com.tchello.edisciplinas.ui

import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DockArrivalsTest {
    private fun arrivals(initial: Int, vararg samples: Int?) = runBlocking {
        samples.asList().asFlow().dockArrivals(initial).toList()
    }

    @Test fun tapStartsBeforePagerMovesAndDoesNotReplayAtRest() {
        val target = dockTarget(3, 0, false)
        val tap = dockCandidate(target, false, 0, 0)
        assertEquals(listOf(3), arrivals(0, tap))
        val crossing = (1..4).map { dockCandidate(target, false, it, 4) }
        assertEquals(listOf(3), arrivals(0, tap, *crossing.toTypedArray(), null, 4, 4))
    }

    @Test fun swipeStartsOnEnteringItsTargetWithoutWaitingForSettle() {
        val held = dockCandidate(null, true, 1, 1)
        val released = dockCandidate(null, false, 1, 1)
        assertEquals(emptyList<Int>(), arrivals(0, held))
        assertEquals(listOf(1), arrivals(0, held, released))
        assertEquals(listOf(1), arrivals(0, held, released, null, 1))
    }

    @Test fun dragBackAndCrossedPagesDoNotAnimate() {
        val held = dockCandidate(null, true, 3, 3)
        val back = dockCandidate(null, false, 3, 4)
        assertEquals(emptyList<Int>(), arrivals(4, 4, held, back, 4))
        val crossing = (3 downTo 0).map { dockCandidate(null, false, it, 0) }
        assertEquals(listOf(0), arrivals(4, *crossing.toTypedArray(), 0))
    }

    @Test fun libraryIsOneDestinationEvenThroughAnInterruptedSwipe() {
        assertEquals(emptyList<Int>(), arrivals(2, null, 3, null, 2))
        assertEquals(emptyList<Int>(), arrivals(3, 2, 3))
        val tap = dockCandidate(dockTarget(2, 4, true), false, 4, 4)
        assertEquals(listOf(2, 1, 2), arrivals(4, tap, 3, null, 2, 1, null, 2, 3))
    }

    @Test fun rapidRetargetNeverReplaysAnOldRequest() {
        val first = dockCandidate(4, false, 0, 4)
        val second = dockCandidate(1, false, 2, 4)
        assertEquals(listOf(3, 1), arrivals(0, first, second, null, 1, 1))
    }
}
