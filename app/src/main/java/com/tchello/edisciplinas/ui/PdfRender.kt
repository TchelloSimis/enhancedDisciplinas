package com.tchello.edisciplinas.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.io.OutputStream
import kotlin.math.sqrt
import kotlinx.coroutines.*

// Both descriptors are open before unlinking. No named file contains even partial downloads.
internal suspend fun readPdf(directory: File, load: suspend (OutputStream) -> Unit,
                            progress: (Long) -> Unit, display: suspend (PdfRenderer,PaperText?,PaperDestinations) -> Unit) {
    val file = File.createTempFile("book-", ".pdf", directory)
    var removed = false
    try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { input ->
            val aux=if(android.os.Build.VERSION.SDK_INT<35 && android.os.ext.SdkExtensions.getExtensionVersion(android.os.Build.VERSION_CODES.S)>=13)
                ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY) else null
            aux.use { java.io.RandomAccessFile(file,"r").use { source ->
            file.outputStream().use { output ->
                removed = file.delete()
                check(removed)
                val job = currentCoroutineContext().job
                job.ensureActive()
                val stream = PdfStream(output, { job.ensureActive() }, progress)
                load(stream)
                job.ensureActive()
                check(stream.received > 0)
                progress(stream.received)
            }
            currentCoroutineContext().ensureActive()
            // PdfRenderer owns input on success; the outer use also covers constructor failure.
            PdfRenderer(input).use { renderer ->
                check(renderer.pageCount > 0)
                paperText(renderer,aux).use { text -> display(renderer,text,PaperDestinations(source,renderer.pageCount)) }
            }
            } }
        }
    } finally {
        if (!removed) file.delete()
    }
}

internal class RenderedPage(val image: ImageBitmap, val bytes: Int, val width: Int, val height: Int,
                            val region: PdfRegion) {
    fun frame(size: IntSize) = PdfFrame(size.width, size.height, width, height)
}

// Keep a lightweight full-page underlay while zoom and pan move the sharp window.
internal fun renderPage(renderer: PdfRenderer, index: Int, viewport: IntSize,
                        detail: PdfRegion? = null): RenderedPage = renderer.openPage(index).use { page ->
    val region = detail ?: run {
        val (w, h) = pdfRaster(page.width, page.height, viewport.width, viewport.height, 1f)
        val scale = minOf(1.0, sqrt(1048576.0 / w / h))
        val width = (w * scale).toInt().coerceAtLeast(1)
        val height = (h * scale).toInt().coerceAtLeast(1)
        PdfRegion(width, height, 0, 0, width, height)
    }
    val bitmap = Bitmap.createBitmap(region.width, region.height, Bitmap.Config.ARGB_8888)
    try {
        bitmap.eraseColor(android.graphics.Color.WHITE)
        val matrix = Matrix().apply {
            setScale(region.fullWidth.toFloat() / page.width, region.fullHeight.toFloat() / page.height)
            postTranslate(-region.left.toFloat(), -region.top.toFloat())
        }
        page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        RenderedPage(bitmap.asImageBitmap(), bitmap.allocationByteCount, page.width, page.height, region)
    } catch (failure: Throwable) {
        // Only unpublished bitmaps can safely be recycled; Compose may still draw a previous page.
        bitmap.recycle()
        throw failure
    }
}