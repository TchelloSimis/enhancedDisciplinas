package com.tchello.edisciplinas.ui

internal const val dockThicknessDp = 67
internal const val dockBottomDp = 17
internal const val pageBottomDp = dockThicknessDp + dockBottomDp + 28

internal fun dockInsetDp(length: Float) = ((length - 4 * 48f) / 2).coerceIn(0f, 7f)

// Four independent touch targets plus the two ends of the capsule.
internal fun useStudyRail(widthDp: Float, heightDp: Float) =
    widthDp >= 840f && heightDp >= 4 * 48f + 2 * 7f

/** Keep physical pages for Back/cancel, logical destinations for selection and arrival. */
internal class DockArrivals(initialPage: Int, private val arrive: (Int) -> Unit = {}) {
    var confirmed = initialPage
        private set
    private var requested: Int? = null
    private var dragging = false
    private var restoring = false
    val selected get() = dockIndex(confirmed)

    fun tap(page: Int, fromDock: Boolean = true): Int {
        restoring = false
        requested = page
        return dockIndex(page).also { if (fromDock) arrive(it) }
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
        // An interrupted programmatic scroll can publish its old idle frame before
        // the replacement scroll takes ownership. Never commit that intermediate page.
        if (requested != null && page != requested) return null
        restoring = false
        val next = dockIndex(page)
        val play = next != selected && requested == null
        confirmed = page
        requested = null
        return next.takeIf { play }?.also(arrive)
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
