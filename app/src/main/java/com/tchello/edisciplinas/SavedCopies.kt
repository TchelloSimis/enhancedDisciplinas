package com.tchello.edisciplinas

import com.tchello.edisciplinas.auth.previewType
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

// Receipt for a completed export, not a bookmark, a cache hit or a claim that
// the user still has the file. Never retain the destination URI or its grant.
internal data class SavedCopy(val id:String, val path:String, val modified:Long,
    val revision:String?, val bytes:Long)

internal fun copyDigest(bytes:ByteArray):String = Base64.getUrlEncoder().withoutPadding()
    .encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))

private val contentSlot=Regex("^(/webservice/pluginfile[.]php/[0-9]+/mod_(?:resource|folder|page)/content/)[0-9]+/")
private fun Entry.copyId():String? {
    val course=courseId ?: return null
    val url=preview ?: return null
    // Direct resources keep the module id across replacement/rename. Child ids
    // contain a URL-derived UUID, so use the parent and logical path instead.
    val identity=when(kind) {
        "resource", "url" -> id
        "file", "attachment" -> {
            val parent=if(kind=="file") id.substringBeforeLast(':') else id.substringBefore(":attachment:")
            val path=contentSlot.replaceFirst(URI(url).path,"$1")
            "$parent:$path"
        }
        else -> return null
    }
    return copyDigest("$course:$kind:$identity".toByteArray())
}
private fun Entry.pathStamp()=copyDigest(URI(requireNotNull(preview)).path.toByteArray())

// MoodleJson encodes modified:bytes:created:contenthash:revision. Size or
// creation time alone is not a version. A disappeared field is not an update.
private class Version(val modified:Long, signature:String?) {
    private val parts=signature?.split(':')?.takeIf { it.size==5 }
    private fun positive(i:Int)=parts?.get(i)?.toLongOrNull()?.takeIf { it>0 }
    val time=positive(0)
    val created=positive(2)
    val hash=parts?.get(3)?.takeUnless { it=="null" }
    val revision=positive(4)
    val identifiable get()=modified>0 || time!=null || hash!=null || revision!=null
}

internal class SavedCopies(internal val records:Map<String,SavedCopy> = emptyMap()) {
    fun label(e:Entry,fresh:Boolean):String? {
        if(records.isEmpty()) return null
        val saved=records[e.copyId() ?: return null] ?: return null
        if(!fresh || e.kind=="attachment") return UNKNOWN
        if(e.fileBytes!=null && e.fileBytes!=saved.bytes) return OLD
        val before=Version(saved.modified,saved.revision)
        val now=Version(e.modified,e.fileRevision)
        if(!before.identifiable || !now.identifiable) return UNKNOWN
        fun changed(a:Any?,b:Any?)=a!=null && b!=null && a!=b
        if(saved.path!=e.pathStamp() || changed(before.modified.takeIf {it>0},now.modified.takeIf {it>0}) ||
            changed(before.time,now.time) || changed(before.revision,now.revision) ||
            changed(before.created,now.created) || (before.hash?.length==now.hash?.length && changed(before.hash,now.hash))) return OLD
        if(saved.modified!=e.modified || saved.revision!=e.fileRevision) return UNKNOWN
        return "Versão atual salva"
    }
    private companion object {
        const val UNKNOWN="Cópia salva · versão não verificável"
        const val OLD="Cópia desatualizada"
    }
}

/** Only return after *both* provider streams closed successfully and the exact
 * bytes were read back. A failed or write-only provider cannot issue a receipt. */
internal fun verifiedCopy(entry:Entry, source:File, open:()->OutputStream?, reopen:()->InputStream?,
    checkpoint:()->Unit={}):SavedCopy {
    require(previewType(requireNotNull(entry.preview))!=null)
    val id=requireNotNull(entry.copyId())
    val size=source.length()
    check(size>0 && (entry.fileBytes==null || entry.fileBytes==size))
    val hash=Version(entry.modified,entry.fileRevision).hash
    val sha1=if(hash?.length==40) MessageDigest.getInstance("SHA-1") else null
    val sha256=MessageDigest.getInstance("SHA-256")
    val buffer=ByteArray(64*1024)
    fun transfer(input:InputStream,output:OutputStream?):ByteArray {
        var total=0L
        while(true) {
            checkpoint()
            val n=input.read(buffer)
            if(n<0) break
            total+=n
            check(n>0 && total<=size)
            sha256.update(buffer,0,n)
            if(output!=null) {
                sha1?.update(buffer,0,n)
                output.write(buffer,0,n)
            }
        }
        check(total==size)
        return sha256.digest()
    }
    checkpoint()
    val expected=checkNotNull(open()).use { out -> source.inputStream().use { transfer(it,out) } }
    checkpoint()
    val actual=checkNotNull(reopen()).use { transfer(it,null) }
    check(expected.contentEquals(actual))
    if(hash!=null) {
        val digest=sha1?.digest() ?: expected
        check(hash==digest.joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') })
    }
    checkpoint()
    return SavedCopy(id,entry.pathStamp(),entry.modified,entry.fileRevision,size)
}
