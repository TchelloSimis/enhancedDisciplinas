package com.tchello.edisciplinas.ui

import java.io.OutputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class PdfStreamTest {
    private class Counter : OutputStream() {
        var total = 0L
        override fun write(b: Int) { total++ }
        override fun write(b: ByteArray, off: Int, len: Int) { total += len }
    }

    @Test fun streamsToExactLimitAndRejectsOverflowBeforeWriting() {
        val sink = Counter()
        var reports = 0
        val stream = PdfStream(sink, {}, { reports++ })
        val chunk = ByteArray(32768)
        repeat(16384) { stream.write(chunk) }
        assertEquals(512, reports)
        assertThrows(PdfTooLarge::class.java) { stream.write(1) }
        assertThrows(PdfTooLarge::class.java) { stream.write(chunk) }
        assertEquals(536870912L, sink.total)
    }

    @Test fun cancellationStopsBothWritePaths() {
        val sink = Counter()
        var active = true
        val stream = PdfStream(sink, { if (!active) throw CancellationException() }, {})
        stream.write(1)
        stream.write(ByteArray(10), 2, 3)
        active = false
        assertThrows(CancellationException::class.java) { stream.write(2) }
        assertThrows(CancellationException::class.java) { stream.write(ByteArray(1)) }
        assertEquals(4L, sink.total)
    }
}
