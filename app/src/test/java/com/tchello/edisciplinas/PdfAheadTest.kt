package com.tchello.edisciplinas
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
class PdfAheadTest {
    private val entry=Entry("a","A","S","Doc","",courseId=4,kind="resource",pdf="a.pdf")
    @Test fun joinsTheSameTransferNotAnotherVersion()=runBlocking {
        val ahead=PdfAhead(this);val count=AtomicInteger();val ready=CompletableDeferred<Unit>();val gate=CompletableDeferred<Unit>()
        ahead.start(entry) {count.incrementAndGet();ready.complete(Unit);gate.await();it.write(77)}
        ready.await();ahead.start(entry){error("duplicated")}
        assertFalse(ahead.copy(entry.copy(modified=1),ByteArrayOutputStream()))
        val sink=ByteArrayOutputStream();val result=async { ahead.copy(entry,sink) };gate.complete(Unit)
        assertTrue(result.await());assertEquals(1,count.get());assertArrayEquals(byteArrayOf(77),sink.toByteArray());ahead.clear()
        assertFalse(ahead.copy(entry,ByteArrayOutputStream()))
    }
    @Test fun noStaleDataOrPartialBytes()=runBlocking {
        var time=0L;val ahead=PdfAhead(this){time};val out=ByteArrayOutputStream()
        ahead.start(entry){it.write(1);error("failed download")};assertFalse(ahead.copy(entry,out));assertEquals(0,out.size())
        ahead.start(entry.copy(modified=1)){it.write(11)};time+=70000;assertFalse(ahead.copy(entry.copy(modified=1),out));ahead.clear()
    }
}
