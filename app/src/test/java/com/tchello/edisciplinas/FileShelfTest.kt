package com.tchello.edisciplinas

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileShelfTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root
    private val secret = ByteArray(32) { it.toByte() }
    private val entry = Entry("private-id", "course", "", "", "", courseId = 5, modified = 8, preview = "private.pdf")
    private val data = ByteArray(131072) { it.toByte() }
    private fun hit(shelf: FileShelf, row: Entry = entry): ByteArray = ByteArrayOutputStream().apply {
        shelf.copy(row, this) { fail("unexpected fetch") }
    }.toByteArray()

    @Test fun restartBinaryBoundariesAndOpaqueStorage() {
        val shelf = FileShelf(root, secret.copyOf())
        for ((index, ext) in listOf("pdf", "png", "txt").withIndex()) {
            val row = entry.copy(preview = "private.$ext")
            val payload = data.copyOf(data.size - index)
            val sink = ByteArrayOutputStream()
            shelf.copy(row, sink) {
                it.write(0)
                it.write(payload, 1, 12000)
                it.flush()
                it.write(payload, 12001, payload.size - 12001)
            }
            assertArrayEquals(payload, sink.toByteArray())
            assertArrayEquals(payload, hit(FileShelf(root, secret), row))
        }
        assertEquals(3, root.listFiles()!!.size)
        root.listFiles()!!.forEach {
            assertFalse(it.name.contains("private"))
            val raw = it.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(raw.contains("private"))
            assertFalse(raw.contains(data.copyOf(64).toString(Charsets.ISO_8859_1)))
        }
    }

    @Test fun scopeAndCiphertextSubstitution() {
        val shelf = FileShelf(root, secret)
        val rows = listOf(entry, entry.copy(id = "id"), entry.copy(course = "other"),
            entry.copy(courseId = 6), entry.copy(modified = 9), entry.copy(preview = "new.pdf"))
        rows.forEachIndexed { i, row -> shelf.copy(row, ByteArrayOutputStream()) { it.write(i) } }
        rows.forEachIndexed { i, row -> assertArrayEquals(byteArrayOf(i.toByte()), hit(shelf, row)) }
        val files = root.listFiles()!!
        val source = files.first().readBytes()
        files.drop(1).forEach { it.writeBytes(source) }
        var calls = 0
        rows.forEach { row -> shelf.copy(row, ByteArrayOutputStream()) { calls++; it.write(1) } }
        assertEquals(rows.size - 1, calls)
        FileShelf(root, ByteArray(32)).copy(entry, ByteArrayOutputStream()) { calls++; it.write(2) }
        assertEquals(rows.size, calls)
    }

    @Test fun damagedLastTagAndRemovedFinalRecordNeverLeakPrefix() {
        val shelf = FileShelf(root, secret)
        shelf.copy(entry, ByteArrayOutputStream()) { it.write(data) }
        val file = root.listFiles()!!.single()
        val bytes = file.readBytes()
        for (bad in listOf(bytes.copyOf().apply { this[lastIndex] = (last() + 1).toByte() },
            bytes.copyOf(bytes.size - 16), bytes + 0.toByte(), bytes.copyOf(5))) {
            file.writeBytes(bad)
            val out = ByteArrayOutputStream()
            shelf.copy(entry, out) { assertEquals(0, out.size()); it.write(7) }
            assertArrayEquals(byteArrayOf(7), out.toByteArray())
            assertArrayEquals(byteArrayOf(7), hit(shelf))
        }
    }

    @Test fun unversionedExpiryIsNotExtendedByAccess() {
        var time = System.currentTimeMillis()
        val shelf = FileShelf(root, secret) { time }
        val row = entry.copy(modified = 0)
        shelf.copy(row, ByteArrayOutputStream()) { it.write(1) }
        time += 299_999
        assertArrayEquals(byteArrayOf(1), hit(shelf, row))
        time++
        shelf.copy(row, ByteArrayOutputStream()) { it.write(2) }
        assertArrayEquals(byteArrayOf(2), hit(shelf, row))
    }

    @Test fun cacheFailureDoesNotRepeatFetch() {
        val shelf = FileShelf(root, secret)
        var calls = 0
        val sink = ByteArrayOutputStream()
        shelf.copy(entry, sink) {
            calls++
            it.write(data)
            assertTrue(root.listFiles()!!.single().delete()) // eviction before rename
        }
        FileShelf(folder.newFile(), secret).copy(entry, sink) { calls++; it.write(data) }
        assertEquals(2, calls)
        assertArrayEquals(data + data, sink.toByteArray())
    }

    @Test fun oversizedStreamBypassesCacheWithoutBufferingOrRetry() {
        var delivered = 0L
        var calls = 0
        val sink = object : OutputStream() {
            override fun write(b: Int) { delivered++ }
            override fun write(b: ByteArray, off: Int, len: Int) { delivered += len }
        }
        FileShelf(root, secret).copy(entry, sink) {
            calls++
            repeat(513) { _ -> it.write(data) }
        }
        assertEquals(1, calls)
        assertEquals(513L * data.size, delivered)
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun callerFailuresPropagateAndAbortWrites() {
        val shelf = FileShelf(root, secret)
        val broken = object : OutputStream() { override fun write(b: Int) { throw IOException() } }
        assertThrows(IOException::class.java) { shelf.copy(entry, broken) { it.write(data) } }
        assertThrows(IOException::class.java) {
            shelf.copy(entry, ByteArrayOutputStream()) { it.write(data); throw IOException() }
        }
        assertTrue(root.listFiles()!!.isEmpty())
        shelf.copy(entry, ByteArrayOutputStream()) { it.write(data) }
        assertThrows(IOException::class.java) { shelf.copy(entry, broken) { fail("retry") } }
        assertArrayEquals(data, hit(shelf))
    }

    @Test fun trimRetainsRecentlyReadAndCleansOrphans() {
        val shelf = FileShelf(root, secret)
        val orphan = folder.newFile("old.part")
        shelf.copy(entry, ByteArrayOutputStream()) { it.write(1) }
        assertFalse(orphan.exists())
        val first = root.listFiles()!!.single()
        shelf.copy(entry.copy(id = "two"), ByteArrayOutputStream()) { it.write(2) }
        val second = root.listFiles()!!.single { it != first }
        assertTrue(first.setLastModified(1000))
        assertTrue(second.setLastModified(2000))
        hit(shelf)
        val large = folder.newFile("large.bin")
        RandomAccessFile(large, "rw").use { it.setLength(64L * 1024 * 1024 - first.length()) }
        assertArrayEquals(byteArrayOf(1), hit(FileShelf(root, secret)))
        assertFalse(second.exists())
        assertTrue(large.exists())
    }

    @Test fun inFlightWriterSurvivesOtherCommitButCannotPublishAfterClear() {
        val shelf = FileShelf(root, secret)
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val worker = Executors.newSingleThreadExecutor()
        try {
            val pending = worker.submit {
                shelf.copy(entry, ByteArrayOutputStream()) {
                    it.write(data); started.countDown(); check(resume.await(5, SECONDS)); it.write(4)
                }
            }
            assertTrue(started.await(5, SECONDS))
            val other = entry.copy(id = "other")
            FileShelf(root, secret).copy(other, ByteArrayOutputStream()) { it.write(9) }
            assertEquals(2, root.listFiles()!!.size)
            assertArrayEquals(byteArrayOf(9), hit(shelf, other))
            shelf.clear()
            assertTrue(root.listFiles()!!.isEmpty())
            resume.countDown()
            pending.get(5, SECONDS)
            val out = ByteArrayOutputStream()
            shelf.copy(entry, out) { it.write(3) }
            assertArrayEquals(byteArrayOf(3), out.toByteArray())
            assertTrue(root.listFiles()!!.isEmpty())
        } finally { resume.countDown(); worker.shutdownNow() }
    }
}
