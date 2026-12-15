package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.auth.PreviewType
import java.io.*

internal fun previewLimit(kind:PreviewType,maxBytes:Long) = minOf(maxBytes,when(kind) {
    PreviewType.PDF -> 512L
    PreviewType.IMAGE -> 64L
    PreviewType.TEXT -> 1L
} * 1024 * 1024)

// This is a format gate, not a decoder. Keep login/error pages out of the
// encrypted cache and exports even when a download uses a generic Content-Type.
private fun rasterHeader(header: ByteArray): Boolean {
    val bytes = header.toString(Charsets.ISO_8859_1)
    return when {
        bytes.startsWith("\u0089PNG\r\n\u001a\n") -> bytes.startsWith("IHDR", 12)
        bytes.startsWith("\u00ff\u00d8\u00ff") -> true
        bytes.startsWith("GIF87a") || bytes.startsWith("GIF89a") -> true
        bytes.startsWith("BM") -> true
        bytes.startsWith("\u0000\u0000\u0001\u0000") -> true
        bytes.startsWith("RIFF") -> bytes.startsWith("WEBPVP8", 8)
        bytes.startsWith("ftyp", 4) -> bytes.substring(8, 12) in setOf(
            "avif", "avis", "heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs", "mif1", "msf1")
        else -> false
    }
}

/** A speculative request cannot opt into the interactive download budget. */
internal fun copyPreview(source:InputStream,sink:OutputStream,kind:PreviewType,length:Long,maxBytes:Long) {
    val limit=previewLimit(kind,maxBytes)
    if(length>limit)throw MoodleException(MoodleException.Reason.LIMIT)
    val input=source.buffered(64*1024)
    var written=0L
    if (kind == PreviewType.IMAGE) {
        if (limit < 16) throw MoodleException(MoodleException.Reason.LIMIT)
        val header = ByteArray(16)
        input.mark(header.size)
        DataInputStream(input).readFully(header)
        check(rasterHeader(header))
        input.reset()
    }
    if(kind==PreviewType.PDF) {
        if(limit<5)throw MoodleException(MoodleException.Reason.LIMIT)
        val magic=ByteArray(5);DataInputStream(input).readFully(magic)
        check(magic.decodeToString()=="%PDF-");sink.write(magic);written=5
    }
    val buf=ByteArray(64*1024)
    while(true) {
        if(Thread.currentThread().isInterrupted)throw InterruptedIOException()
        val n=input.read(buf);if(n<0)break
        written+=n
        if(written>limit)throw MoodleException(MoodleException.Reason.LIMIT)
        check(length<0 || written<=length)
        sink.write(buf,0,n)
    }
    check(written>0 && (length<0 || length==written))
}
