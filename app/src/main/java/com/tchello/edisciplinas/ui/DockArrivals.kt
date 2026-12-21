package com.tchello.edisciplinas.ui

// Four independent touch targets plus the two ends of the capsule.
internal fun useStudyRail(widthDp: Float, heightDp: Float) =
    widthDp >= 840f && heightDp >= 4 * 48f + 2 * 7f

/** Keep physical pages for Back/cancel, logical destinations for selection and arrival. */
internal class DockArrivals(initialPage: Int) {
    var confirmed = initialPage
        private set
    private var requested: Int? = null
    private var dragging = false
    private var restoring = false
    val selected get() = dockIndex(confirmed)

    fun tap(page: Int): Int {
        restoring = false
        return dockIndex(page).also { requested = it }
    }

    fun beginDrag() {
        dragging = true
        restoring = false
        requested = null
    }

    fun release() { dragging = false }

    fun frame(page: Int, idle: Boolean): Int? {
        // Foundation may finish a scroll mutation before dispatching DragInteraction.Cancel.
        if (dragging || !idle || (restoring && page != confirmed)) return null
        restoring = false
        val next = dockIndex(page)
        val play = next != selected && next != requested
        confirmed = page
        requested = null
        return next.takeIf { play }
    }

    fun cancel(): Int {
        dragging = false
        requested = null
        restoring = true
        return confirmed
    }
}

internal fun shouldPlay(index: Int, playing: Int, running: Boolean, reduced: Boolean) =
    !reduced && (index != playing || !running)
