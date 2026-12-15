package com.tchello.edisciplinas

import com.tchello.edisciplinas.moodle.Course
import com.tchello.edisciplinas.moodle.Enrollment
import java.io.*
import java.time.Instant
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// A new login has its own namespace. No password, session token or raw Moodle response on disk.
internal fun sessionKey(token:String,label:String):ByteArray = Mac.getInstance("HmacSHA256").run {
    init(SecretKeySpec(token.toByteArray(),"HmacSHA256"));doFinal("edisc/07/$label".toByteArray())
}
internal class FastIndex(private val root:File,token:String,private val now:()->Long=System::currentTimeMillis) {
    private val key=SecretKeySpec(sessionKey(token,"index"),"AES")
    private val names=SecretKeySpec(sessionKey(token,"names"),"HmacSHA256")
    private var closed=false
    private fun file(id:String)=File(root,java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
        Mac.getInstance("HmacSHA256").run {init(names);doFinal(id.toByteArray())}))
    private fun DataOutputStream.text(s:String) { val b=s.toByteArray();require(b.size<=MAX && size()+b.size<=MAX);writeInt(b.size);write(b) }
    private fun DataInputStream.text():String {val n=readInt();require(n in 0..available());return ByteArray(n).also {readFully(it)}.decodeToString(throwOnInvalidSequence=true)}
    private fun DataOutputStream.writeCourse(c:Course) {writeLong(c.id);text(c.title);text(c.code);writeLong(c.start);writeLong(c.end);text(c.format)}
    private fun DataInputStream.readCourse()=Course(readLong(),text(),text(),readLong(),readLong(),text())
    private fun DataInputStream.count()=readInt().also {require(it in 0..30000)}
    private fun key(user:Long,id:Long)="rows/$user/$id"
    fun enrollment()=load("enrollment") {
        Enrollment(readLong().also { require(it>0) },List(count()) {readCourse()})
    }
    fun saveEnrollment(data:Enrollment)=save("enrollment") {
        writeLong(data.owner);writeInt(data.courses.size);data.courses.forEach { writeCourse(it) }
    }
    fun course(user:Long,c:Course)=load(key(user,c.id)) {
        require(readCourse()==c && readInt()==-11)
        List(count()) {
            Entry(text(),text(),text(),text(),text(),readLong().takeUnless {it==Long.MIN_VALUE}?.let(Instant::ofEpochSecond),
                readBoolean(),text().ifEmpty {null},text().ifEmpty {null},text().ifEmpty {null},c.id,text(),readInt(),readLong(),
                readLong().takeIf {it>0},readLong().takeIf {it>0},text().ifEmpty {null},text().ifEmpty {null},readLong().takeIf {it>=0})
        }
    }
    fun saveCourse(user:Long,c:Course,rows:List<Entry>)=save(key(user,c.id)) {
        writeCourse(c);writeInt(-11);writeInt(rows.size)
        for(e in rows) {
            require(e.courseId==c.id);text(e.id);text(e.course);text(e.section);text(e.title);text(e.text)
            writeLong(e.date?.epochSecond?:Long.MIN_VALUE);writeBoolean(e.allDay);text(e.link.orEmpty());text(e.pdf.orEmpty())
            text(e.kind.orEmpty());text(e.sectionKey);writeInt(e.indent);writeLong(e.modified);writeLong(e.moduleId?:0L)
            writeLong(e.assignmentId?:0L);text(e.preview.orEmpty());text(e.fileRevision.orEmpty());writeLong(e.fileBytes?:-1L)
        }
    }
    @Synchronized fun forget(user:Long,id:Long) { if(!closed) file(key(user,id)).delete() }
    @Synchronized fun clear() { closed=true;root.deleteRecursively() }
    @Synchronized private fun <T> load(id:String,decode:DataInputStream.()->T):T? {
        if(closed)return null
        return try {
            val src=file(id);if(src.length() !in 36L..MAX+28L)return null
            val b=src.readBytes();val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,b,0,12));cipher.updateAAD(id.toByteArray())
            val input=DataInputStream(cipher.doFinal(b,12,b.size-12).inputStream())
            require(now()-input.readLong() in 0L..7L*86400000)
            input.decode().also {require(input.available()==0)}
        } catch(_:Exception){null}
    }
    @Synchronized private fun save(id:String,encode:DataOutputStream.()->Unit) {
        if(closed)return
        try {
            val dst=file(id);val buffer=ByteArrayOutputStream();val out=DataOutputStream(buffer)
            out.writeLong(now());out.encode();require(buffer.size()<=MAX)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key);cipher.updateAAD(id.toByteArray());require(cipher.iv.size==12)
            root.mkdirs();val temp=File.createTempFile("new-",null,root)
            try {
                temp.outputStream().use { it.write(cipher.iv);it.write(cipher.doFinal(buffer.toByteArray())) }
                Files.move(temp.toPath(),dst.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
            } finally { temp.delete() }
            var bytes=0L
            root.listFiles()?.sortedByDescending { it.lastModified() }?.forEach { f ->
                bytes+=f.length();if(bytes>32L*1024*1024 && f!=file("enrollment"))f.delete()
            }
        } catch(_:Exception) { runCatching { file(id).delete() } }
    }
    companion object { private const val MAX=6*1024*1024 }
}