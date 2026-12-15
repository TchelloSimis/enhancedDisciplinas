package com.tchello.edisciplinas.ui

import kotlin.math.roundToInt
import kotlin.math.sqrt

internal const val PDF_MAX_ZOOM = 5f

// ARGB_8888: at most 16 MiB per page, even for unusually large PDF media boxes.
internal fun pdfRaster(width: Int, height: Int): Pair<Int, Int> {
    require(width > 0 && height > 0)
    val scale = minOf(4096.0 / maxOf(width, height), sqrt(4194304.0 / width / height))
    return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
}

internal fun pdfRaster(width: Int, height: Int, viewportWidth: Int, viewportHeight: Int,
                       zoom: Float): Pair<Int, Int> {
    require(viewportWidth > 0 && viewportHeight > 0)
    val (maxWidth, maxHeight) = pdfRaster(width, height)
    val fit = minOf(viewportWidth.toDouble() / width, viewportHeight.toDouble() / height)
    val scale = fit * zoom.coerceIn(1f, PDF_MAX_ZOOM)
    return (width * scale).roundToInt().coerceIn(1, maxWidth) to
        (height * scale).roundToInt().coerceIn(1, maxHeight)
}

// Main-thread only. Keep a single resolution per page and never recycle published images.
internal class PdfPageCache<T : Any>(private val maxBytes: Int, private val maxItems:Int=4, private val bytes: (T) -> Int) {
    private val pages = LinkedHashMap<Int, T>(4, .75f, true)
    private var used = 0

    operator fun get(index: Int): T? = pages[index]

    operator fun set(index: Int, value: T) {
        val size = bytes(value)
        if (size !in 1..maxBytes) return
        pages.remove(index)?.let { used -= bytes(it) }
        while (used > maxBytes - size || pages.size >= maxItems) {
            val oldest = pages.entries.iterator()
            used -= bytes(oldest.next().value)
            oldest.remove()
        }
        pages[index] = value
        used += size
    }

    fun clear() {
        pages.clear()
        used = 0
    }
}

internal fun pdfIndex(input: String, count: Int): Int? =
    input.toIntOrNull()?.takeIf { it in 1..count }?.minus(1)

// Offsets are fractions of the scaled page, not pixels, so rotation preserves the focal point.
internal data class PdfView(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f)

internal class PdfFrame(val width: Int, val height: Int, pageWidth: Int, pageHeight: Int) {
    private val fit = minOf(width.toFloat() / pageWidth, height.toFloat() / pageHeight)
    val paperWidth = fit * pageWidth
    val paperHeight = fit * pageHeight

    val widthZoom = (width / paperWidth).coerceIn(1f, 256f)
    val maxZoom = (widthZoom * 2f).coerceIn(PDF_MAX_ZOOM, 256f)

    fun fitWidth() = move(PdfView(), widthZoom, dy = Float.MAX_VALUE)

    fun move(view: PdfView, factor: Float = 1f, focusX: Float = 0f, focusY: Float = 0f,
             dx: Float = 0f, dy: Float = 0f): PdfView {
        if (width <= 0 || height <= 0 || !factor.isFinite() || factor <= 0f) return view
        val zoom = (view.zoom * factor).coerceIn(1f, maxZoom)
        if (zoom == 1f) return PdfView()
        fun axis(offset: Float, paper: Float, viewport: Int, focus: Float, delta: Float): Float {
            val span = paper * zoom
            val limit = ((span - viewport) / (2 * span)).coerceAtLeast(0f)
            val next = offset + (delta + focus * (1f - zoom / view.zoom)) / span
            return if (next.isFinite()) next.coerceIn(-limit, limit) else 0f
        }
        return PdfView(zoom, axis(view.x, paperWidth, width, focusX, dx),
            axis(view.y, paperHeight, height, focusY, dy))
    }
}

// A single detail window, independent of the number of pages or the zoomed page area.
internal const val PDF_DETAIL_PIXELS = 3 * 1024 * 1024
internal data class PdfRegion(val fullWidth: Int, val fullHeight: Int, val left: Int, val top: Int,
                             val width: Int, val height: Int) {
    fun covers(other: PdfRegion) = fullWidth == other.fullWidth && fullHeight == other.fullHeight &&
        left <= other.left && top <= other.top && left + width >= other.left + other.width &&
        top + height >= other.top + other.height
}

internal fun PdfFrame.region(view: PdfView, overscan: Boolean = true): PdfRegion {
    require(width > 0 && height > 0)
    val visible = move(view)
    // Reserve rounding room. Spend surplus pixels on a pan margin, never reduce sharpness for it.
    val scale = minOf(1.0, 4094.0 / maxOf(width, height),
        sqrt(PDF_DETAIL_PIXELS.toDouble() / (width + 2.0) / (height + 2.0)))
    val fullW = (paperWidth * visible.zoom * scale).roundToInt().coerceAtLeast(1)
    val fullH = (paperHeight * visible.zoom * scale).roundToInt().coerceAtLeast(1)
    val w = minOf(fullW, kotlin.math.ceil(width * scale).toInt() + 1)
    val h = minOf(fullH, kotlin.math.ceil(height * scale).toInt() + 1)
    val extra = if (!overscan) 1.0 else minOf(1.4, sqrt(PDF_DETAIL_PIXELS.toDouble() / w / h))
    val rw = minOf(fullW, 4096, (w * extra).toInt())
    val rh = minOf(fullH, 4096, (h * extra).toInt())
    fun start(full: Int, span: Int, shift: Float) =
        ((.5 - shift) * full - span / 2.0).roundToInt().coerceIn(0, full - span)
    return PdfRegion(fullW, fullH, start(fullW, rw, visible.x), start(fullH, rh, visible.y), rw, rh)
}