package com.tchello.edisciplinas

import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Blocking, single-process cache. The directory belongs exclusively to the shelf.
 * Neither the caller's stream nor the network callback runs under the directory lock. */
internal class FileShelf(root: File, secret: ByteArray, private val now: () -> Long) {
    constructor(root: File, secret: ByteArray) : this(root, secret, System::currentTimeMillis)
    private val root = root.absoluteFile
    private companion object {
        const val CHUNK = 64 * 1024
        const val TAG = 16
        const val HEADER = 8 + 16 // creation time and random per-write salt
        const val LIMIT = 64L * 1024 * 1024
        const val MAX_FILES = 128
        const val TTL = 5 * 60_000L
        val lock = Any()
        val active = mutableSetOf<File>()
        val random = SecureRandom()
    }

    private val master = secret.copyOf().also { require(it.size == 32) }
    private var closed = false
    private var initialized = false

    fun clear() {
        synchronized(lock) {
            if (closed) return
            closed = true
            master.fill(0)
            // Flat directory: never recurse through a link. Open descriptors may
            // finish a transfer, but their unlinked files cannot be published.
            optional { root.listFiles()?.forEach { it.delete() } }
        }
    }

    fun copy(entry: Entry, sink: OutputStream, fetch: (OutputStream) -> Unit) {
        // Do not write a second, doomed copy of a known oversized document.
        if ((entry.fileBytes ?: 0L) >= LIMIT) return fetch(sink)
        val id = synchronized(lock) {
            if (closed || entry.preview.isNullOrBlank()) null else optional {
                if (!initialized) {
                    root.mkdirs()
                    trim()
                    initialized = true
                }
                val fields = listOf(entry.courseId, entry.course, entry.id, entry.modified, entry.preview, entry.fileRevision, entry.fileBytes)
                val identity = fields.joinToString("") { "$it".let { s -> "${s.length}:$s" } }
                mac(master, "FileShelf1:$identity".toByteArray())
            }
        } ?: return fetch(sink)
        val name = id.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        val target = File(root, "$name.bin")
        val input = synchronized(lock) {
            if (closed) null else optional { FileInputStream(target) }
        }
        if (input != null) {
            try {
                // Verify the entire immutable inode before exposing even one byte.
                // A replacement or eviction cannot redirect the second pass.
                val verified = optional {
                    val header = ByteArray(HEADER).also { DataInputStream(input).readFully(it) }
                    if (entry.modified <= 0) check(now() - ByteBuffer.wrap(header).long in 0L until TTL)
                    key(id, header).also { read(input, it, null) }
                }
                if (verified != null) {
                    synchronized(lock) { if (!closed) optional { target.setLastModified(now()) } }
                    read(input, verified, sink)
                    return
                }
            } finally { optional { input.close() } }
        }

        val temp = synchronized(lock) {
            if (closed || active.count { it.parentFile == root } >= 2) null else optional {
                root.mkdirs()
                File.createTempFile("doc", ".part", root).also { active.add(it) }
            }
        } ?: return fetch(sink)
        try {
            // Open under the same fence as clear: FileOutputStream can recreate an unlinked file.
            val file = synchronized(lock) {
                if (closed) null else optional { temp.outputStream() }
            } ?: return fetch(sink)
            try {
                val writer = optional { Encoder(file, id) } ?: return fetch(sink)
                var caching = true
                fetch(object : OutputStream() {
                    private val single = ByteArray(1)
                    override fun write(b: Int) {
                        single[0] = b.toByte()
                        write(single, 0, 1)
                    }
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        sink.write(b, off, len)
                        if (caching) caching = optional { writer.append(b, off, len) } != null
                    }
                    override fun flush() = sink.flush()
                })
                if (!caching || optional { writer.finish(); file.close() } == null) return
                synchronized(lock) {
                    if (!closed) optional {
                        if (temp.renameTo(target)) trim()
                    }
                }
            } finally { optional { file.close() } }
        } finally {
            synchronized(lock) {
                active.remove(temp)
                optional { temp.delete() }
            }
        }
    }

    private fun trim() {
        var bytes = 0L
        var count = 0
        val files = root.listFiles() ?: return
        val recent = files.filterNot { it in active }.map { it to it.lastModified() }.sortedByDescending { it.second }
        for ((file, _) in recent) {
            val size = file.length()
            if (file.extension != "bin" || count >= MAX_FILES || size > LIMIT - bytes) file.delete()
            else { bytes += size; count++ }
        }
    }

    // The opaque filename is public, so also use the secret in the file KDF.
    private fun key(id: ByteArray, header: ByteArray) = synchronized(lock) {
        check(!closed)
        SecretKeySpec(mac(master, byteArrayOf(0) + id + header), "AES")
    }

    private fun mac(secret: ByteArray, input: ByteArray) = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(secret, "HmacSHA256"))
        doFinal(input)
    }

    // Each fresh file key starts at nonce zero. A mandatory short last record
    // (empty for exact multiples) prevents truncation at a valid tag boundary.
    private class Records(private val key: SecretKeySpec, private val mode: Int) {
        private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        private var index = 0
        fun transform(bytes: ByteArray, length: Int): ByteArray {
            val nonce = ByteBuffer.allocate(12).putInt(index++).array()
            cipher.init(mode, key, GCMParameterSpec(128, nonce))
            return cipher.doFinal(bytes, 0, length)
        }
    }

    private inner class Encoder(private val out: OutputStream, id: ByteArray) {
        private val buffer = ByteArray(CHUNK)
        private var used = 0
        private var written = HEADER.toLong()
        private val records: Records
        init {
            val header = ByteBuffer.allocate(HEADER).putLong(now())
                .put(ByteArray(16).also(random::nextBytes)).array()
            records = Records(key(id, header), Cipher.ENCRYPT_MODE)
            out.write(header)
        }
        fun append(bytes: ByteArray, offset: Int, length: Int) {
            var pos = offset
            while (pos < offset + length) {
                val n = minOf(CHUNK - used, offset + length - pos)
                bytes.copyInto(buffer, used, pos, pos + n)
                pos += n
                used += n
                if (used == CHUNK) emit()
            }
        }
        fun finish() = emit()
        private fun emit() {
            written += used + TAG
            check(written <= LIMIT)
            out.write(records.transform(buffer, used))
            used = 0
        }
    }

    private fun read(file: FileInputStream, key: SecretKeySpec, sink: OutputStream?) {
        file.channel.position(HEADER.toLong())
        val input = DataInputStream(file)
        var remaining = file.channel.size() - HEADER
        check(remaining in TAG.toLong()..(LIMIT - HEADER))
        val records = Records(key, Cipher.DECRYPT_MODE)
        val buffer = ByteArray(CHUNK + TAG)
        while (true) {
            val n = minOf(remaining, buffer.size.toLong()).toInt()
            check(n >= TAG)
            input.readFully(buffer, 0, n)
            val plain = records.transform(buffer, n)
            sink?.write(plain)
            remaining -= n
            if (n < buffer.size) return
        }
    }

    // Only cache operations are optional; never retry fetch or swallow sink failures.
    private inline fun <T> optional(block: () -> T): T? = try { block() } catch (_: Exception) { null }
}