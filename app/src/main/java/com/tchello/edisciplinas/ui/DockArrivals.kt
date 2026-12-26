package com.tchello.edisciplinas.ui

internal const val dockThicknessDp = 67
internal const val dockBottomDp = 17
internal const val pageBottomDp = dockThicknessDp + dockBottomDp + 28

internal fun dockContentDp(viewport: Float, minSlot: Float = 48f) = maxOf(viewport, 4 * minSlot)

internal class DockTapGuard(private val slop: Float) {
    private var cancelled = false
    private var scrolling = false
    val consumeUp get() = cancelled && !scrolling

    fun track(single: Boolean, inside: Boolean, distance: Float): Boolean {
        if (!single || !inside || distance > slop) cancelled = true
        return !cancelled
    }

    fun scrollClaimed() {
        scrolling = true
        cancelled = true
    }
}

internal fun dockInsetDp(length: Float, minSlot: Float = 48f) = ((length - 4 * minSlot) / 2).coerceIn(0f, 7f)

// Four independent touch targets plus the two ends of the capsule.
internal fun useStudyRail(widthDp: Float, heightDp: Float) =
    widthDp >= 840f && heightDp >= 4 * 48f + 2 * 7f

/** Keep physical pages for Back/cancel, logical destinations for selection and arrival. */
internal class DockArrivals(initialPage: Int, private val arrive: (Int) -> Unit = {}) {
    var confirmed = initialPage
        private set
    private var requested: Int? = null
    private enum class Drag { None, Active, Released }
    private var drag = Drag.None
    private var restoring = false
    val selected get() = dockIndex(confirmed)

    fun tap(page: Int, fromDock: Boolean = true): Int {
        restoring = false
        drag = Drag.None
        requested = page
        return dockIndex(page).also { if (fromDock) arrive(it) }
    }

    fun beginDrag() {
        drag = Drag.Active
        restoring = false
        requested = null
    }

    fun release() {
        if (drag == Drag.Active) drag = Drag.Released
    }

    fun frame(page: Int, idle: Boolean): Int? {
        // Foundation may finish a scroll mutation before dispatching DragInteraction.Cancel.
        if (drag == Drag.Active || !idle || (restoring && page != confirmed)) return null
        // An interrupted programmatic scroll can publish its old idle frame before
        // the replacement scroll takes ownership. Never commit that intermediate page.
        if (requested != null && page != requested) return null
        restoring = false
        val next = dockIndex(page)
        // The first settle spends the release, even on reversal or Tudo ↔ Salvos.
        val play = drag == Drag.Released && next != selected
        drag = Drag.None
        confirmed = page
        requested = null
        return next.takeIf { play }?.also(arrive)
    }

    fun cancel(): Int {
        drag = Drag.None
        requested = null
        restoring = true
        return confirmed
    }
}

internal fun shouldPlay(index: Int, playing: Int, running: Boolean, reduced: Boolean) =
    !reduced && (index != playing || !running)
