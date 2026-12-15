package com.tchello.edisciplinas

import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.OutputStream

/** Single speculative transfer for the document in focus. All bookkeeping is main-confined. */
internal class PdfAhead(private val scope:CoroutineScope, private val now:()->Long={System.nanoTime()/1_000_000}) {
    private class Pending(val entry:Entry,val at:Long,val work:Deferred<ByteArrayOutputStream?>)
    private var current:Pending?=null
    private var expiry:Job?=null
    fun clear(){expiry?.cancel();current?.work?.cancel();current=null}
    fun start(entry:Entry,load:suspend (OutputStream)->Unit) {
        val prev=current
        if(prev!=null && (!prev.work.isCompleted || (entry==prev.entry && now()-prev.at in 0..60000)))return
        val work=scope.async {
            try {
                val buffer=object:ByteArrayOutputStream(32768){
                    override fun write(b:ByteArray,off:Int,len:Int) {check(count+len<=LIMIT);super.write(b,off,len)}
                    override fun write(b:Int) {check(count<LIMIT);super.write(b)}
                }
                load(buffer);buffer.takeIf {it.size()>0}
            }catch(c:CancellationException){throw c}catch(_:Exception){null}
        }
        current=Pending(entry,now(),work)
        expiry?.cancel();expiry=scope.launch {delay(60000);if(current?.work===work)clear()}
    }
    suspend fun copy(entry:Entry,sink:OutputStream):Boolean {
        val p=current?.takeIf {it.entry==entry && now()-it.at in 0..60000}?:return false
        val bytes=try {p.work.await()}catch(c:CancellationException){currentCoroutineContext().ensureActive();null}
        if(bytes==null || current!==p)return false
        withContext(Dispatchers.IO){bytes.writeTo(sink)}
        return true
    }
    companion object {const val LIMIT=6*1024*1024}
}