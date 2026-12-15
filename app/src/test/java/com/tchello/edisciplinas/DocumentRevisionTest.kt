package com.tchello.edisciplinas

import com.tchello.edisciplinas.moodle.*
import com.tchello.edisciplinas.auth.*
import java.nio.file.Files
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class DocumentRevisionTest {
    private val base="https://edisciplinas.usp.br/webservice/pluginfile.php/88"
    private fun rows(size:Long,hash:String,folder:Boolean=false):List<Entry> {
        val kind=if(folder) "folder" else "resource"
        val path="$base/mod_$kind/content/0"
        val extra=if(!folder) "" else """,{"fileurl":"$path/B.png","filename":"B.png","timemodified":70,"filesize":31}"""
        val s=parseSections("""[{"id":74,"name":"Listas","modules":[{"id":20,"name":"Lista","modname":"$kind","contentsinfo":{"lastmodified":90},"contents":[{"fileurl":"$path/A.pdf","filename":"A.pdf","timemodified":9,"filesize":$size,"contenthash":"$hash"}$extra]}]}]""")
        return projectCourse(17,"MAT",s)
    }
    @Test fun sameAddressAndTimeNewHashOrSizeReplacesBytes() {
        val a=rows(34,"a".repeat(40)).single();val b=rows(34,"b".repeat(40)).single();val c=rows(35,"b".repeat(40)).single()
        assertEquals(a.id,b.id);assertEquals(a.modified,b.modified);assertEquals(a.preview,b.preview)
        assertNotNull(a.fileRevision);assertNotEquals(a.fileRevision,b.fileRevision);assertNotEquals(b.fileRevision,c.fileRevision)
        val root=Files.createTempDirectory("revisions").toFile()
        try {
            val cache=FileShelf(root.resolve("cache"),ByteArray(32));val db=FastIndex(root.resolve("index"),"session");val course=Course(17,"MAT","M")
            val seen=mutableListOf<Int>()
            for((i,e) in listOf(a,a,b,b,c).withIndex()) {
                db.saveCourse(1,course,listOf(e));val cold=db.course(1,course)!!.single();assertEquals(e,cold)
                val out=ByteArrayOutputStream();cache.copy(cold,out) {seen+=i;it.write(i)}
                assertEquals(listOf(0,0,2,2,4)[i],out.toByteArray().single().toInt())
            }
            assertEquals(listOf(0,2,4),seen)
        } finally {root.deleteRecursively()}
    }
    @Test fun folderVersionsArePerChild() {
        val a=rows(15,"a".repeat(40),true);val b=rows(16,"c".repeat(40),true)
        assertNotEquals(a[1],b[1]);assertEquals(a[2],b[2]);assertEquals(31L,a[2].fileBytes)
        assertEquals(PreviewType.IMAGE,previewType(a[2].preview!!))
    }
    @Test fun annotatedFeedbackAndRasterAllowlistAreScoped() {
        val url="$base/assignfeedback_editpdf/download/8/correcao.pdf"
        assertTrue(attachmentAllowed("assign",url));assertFalse(attachmentAllowed("forum",url))
        for(area in listOf("draft","pages","temp"))assertNull(previewType(url.replace("download",area)))
        for(ext in listOf("png","jpeg","webp","gif","heic","avif"))assertEquals(PreviewType.IMAGE,previewType("$base/mod_resource/content/2/x.$ext"))
        for(ext in listOf("svg","html","js"))assertNull(previewType("$base/mod_resource/content/2/x.$ext"))
        assertNull(previewType(url+"?token=secret"))
    }
    @Test fun streamsPastOldCapAndRejectsOversizedEarly() {
        val count=70L*1024*1024;var writes=0L;var maxBuffer=0
        val out=object:java.io.OutputStream(){override fun write(b:Int){writes++};override fun write(b:ByteArray,off:Int,len:Int){maxBuffer=maxOf(maxBuffer,len);writes+=len}}
        val incoming=object:java.io.InputStream(){var n=0L;override fun read():Int=error("bulk reads only")
            override fun read(b:ByteArray,off:Int,len:Int):Int { if(n>=count)return -1;val size=minOf(len.toLong(),count-n).toInt();if(n==0L)"%PDF-".toByteArray().copyInto(b,off);n+=size;return size }}
        copyPreview(incoming,out,PreviewType.PDF,count,Long.MAX_VALUE);assertEquals(count,writes);assertTrue(maxBuffer<=131072)
        assertThrows(MoodleException::class.java){copyPreview(incoming,out,PreviewType.PDF,513L*1024*1024,Long.MAX_VALUE)}
        assertThrows(MoodleException::class.java){copyPreview(incoming,out,PreviewType.PDF,count,6L*1024*1024)}
        assertEquals(count,writes)
    }
}
