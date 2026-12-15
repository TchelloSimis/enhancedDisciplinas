package com.tchello.edisciplinas.ui

import java.io.IOException
import java.io.OutputStream

internal class PdfTooLarge : IOException()

// The loader borrows the sink. The reader owns both descriptors until the loader returns.
internal class PdfStream(
    private val sink: OutputStream,
    private val checkActive: () -> Unit,
    private val progress: (Long) -> Unit,
    private val limit: Long = 512L * 1024 * 1024
) : OutputStream() {
    var received = 0L
        private set

    private inline fun append(size: Int, writeChunk: () -> Unit) {
        checkActive()
        if (size > limit - received) throw PdfTooLarge()
        writeChunk()
        val before = received
        received += size
        if (received / 1048576 != before / 1048576) progress(received)
    }

    override fun write(b: Int) = append(1) { sink.write(b) }
    override fun write(b: ByteArray, off: Int, len: Int) = append(len) { sink.write(b, off, len) }
    override fun flush() = sink.flush()
}
