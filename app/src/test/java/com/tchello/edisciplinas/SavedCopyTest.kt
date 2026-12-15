package com.tchello.edisciplinas

import java.io.*
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedCopyTest {
    @get:Rule val temp = TemporaryFolder()
    private val root get() = temp.root.resolve("copies")
    private val data = "%PDF-sintético".toByteArray()
    private val base = "https://edisciplinas.usp.br/webservice/pluginfile.php/7"
    private val entry = Entry("usp:8:3", "MAT", "Semana", "Lista", "", courseId=8, kind="resource",
        pdf="$base/mod_resource/content/1/A.pdf", modified=10, fileBytes=data.size.toLong(),
        fileRevision="10:${data.size}:8:null:1")
    private val current = "Versão atual salva"
    private val old = "Cópia desatualizada"
    private val unknown = "Cópia salva · versão não verificável"
    private fun store(account:Int=1) = SavedCopyStore(root, ByteArray(32) { account.toByte() })
    private fun source() = temp.newFile().apply { writeBytes(data) }
    private fun receipt(e:Entry=entry):SavedCopy {
        val target=temp.newFile()
        return verifiedCopy(e,source(),{ target.outputStream() },{ target.inputStream() }).also {
            assertArrayEquals(data,target.readBytes())
        }
    }
    private fun hash(algorithm:String) = MessageDigest.getInstance(algorithm).digest(data)
        .joinToString("") { "%02x".format(it) }

    @Test fun coldStartNeedsCourseRefreshNotJustCachedRowsOrFavorites() {
        val db=store()
        val catalog=StudyCatalog(listOf(entry))
        assertEquals(listOf(entry),catalog.search("",setOf(entry.id)))
        assertNull(db.read().label(entry,true))
        val copy=receipt()
        assertNull(db.read().label(entry,true))
        db.record(copy)
        val restored=store().read()
        assertEquals(unknown,restored.label(entry,false))
        assertEquals(current,restored.label(entry.copy(title="Outro título",section="Nova",course="Renomeada"),true))
        assertNull(restored.label(entry.copy(courseId=9),true))
        assertNull(restored.label(entry.copy(id="usp:8:4"),true))
        assertNull(restored.label(entry.copy(preview=null),true))
        assertNull(store(2).read().label(entry,true))
        assertFalse(root.listFiles()!!.single().readBytes().decodeToString().contains(entry.id))
    }

    @Test fun revisionSizeTimeAndResourcePathCanChangeIndependently() {
        val db=store()
        val saved=db.record(receipt())
        val next=entry.copy(fileRevision="10:${data.size}:8:null:2")
        for(e in listOf(next,entry.copy(fileBytes=77),entry.copy(modified=12),
            entry.copy(fileRevision="11:${data.size}:8:null:1"),
            entry.copy(preview=entry.preview!!.replace("/1/","/2/")))) {
            assertEquals(old,saved.label(e,true))
            assertEquals(unknown,saved.label(e,false))
        }
        assertEquals(current,db.record(receipt(next)).label(next,true))
        assertEquals(current,store().read().label(next,true))
    }

    @Test fun hashIsCheckedAgainstBytesNotJustAgainstEarlierMetadata() {
        for(algorithm in listOf("SHA-1","SHA-256")) {
            val hash=hash(algorithm)
            val e=entry.copy(fileRevision="10:${data.size}:8:$hash:1")
            val changed=e.copy(fileRevision=e.fileRevision!!.replace(hash,"0".repeat(hash.length)))
            val saved=store().record(receipt(e))
            assertEquals(current,saved.label(e,true))
            assertEquals(old,saved.label(changed,true))
            assertThrows(IllegalStateException::class.java) { receipt(changed) }
        }
        assertThrows(IllegalStateException::class.java) { receipt(entry.copy(fileBytes=99)) }
    }

    @Test fun noVersionOrMissingEvidenceIsNotProofOfEqualityOrAnUpdate() {
        val bare=entry.copy(fileRevision=null,modified=0,fileBytes=null)
        val sizeOnly=bare.copy(fileBytes=data.size.toLong(),fileRevision="0:${data.size}:null:null:null")
        for(e in listOf(bare,sizeOnly,bare.copy(fileRevision="0:null:12:null:null"))) {
            val saved=store().record(receipt(e))
            assertEquals(unknown,saved.label(e,true))
            assertEquals(unknown,saved.label(entry,true))
        }
        val saved=store().record(receipt())
        assertEquals(unknown,saved.label(bare,true))
        assertEquals(unknown,saved.label(sizeOnly,true))
    }

    @Test fun separateFolderChildrenAndAttachmentsIgnoreDownloadFlagsNotPaths() {
        val e=entry.copy(kind="file",id="usp:8:3:old",pdf=null,preview="$base/mod_folder/content/1/a/a.png")
        val db=store()
        val saved=db.record(receipt(e))
        assertEquals(current,saved.label(e.copy(id="usp:8:3:new",preview="${e.preview}?forcedownload=1"),true))
        assertEquals(old,saved.label(e.copy(id="usp:8:3:new",preview=e.preview!!.replace("/1/","/2/")),true))
        assertNull(saved.label(e.copy(preview=e.preview!!.replace("/a/","/b/")),true))
        assertNull(saved.label(e.copy(id="usp:8:9:old"),true))
        val feedback=e.copy(kind="attachment",id="usp:8:3:attachment:abc",preview="$base/mod_forum/attachment/11/a.txt",
            modified=0,fileBytes=null,fileRevision=null)
        db.record(receipt(feedback))
        assertEquals(unknown,store().read().label(feedback,true))
        assertNull(store().read().label(feedback.copy(preview="$base/mod_forum/attachment/12/a.txt"),true))
        assertEquals(current,store().read().label(e,true))
    }

    @Test fun closeFailureReadbackFailureAndCancellationDoNotCreateReceipts() {
        val db=store()
        var reopened=false
        val bad=object:ByteArrayOutputStream() { override fun close():Unit=throw IOException("close") }
        assertThrows(IOException::class.java) {
            db.record(verifiedCopy(entry,source(),{bad},{reopened=true;data.inputStream()}))
        }
        assertFalse(reopened)
        for(bytes in listOf(null,data.drop(1).toByteArray(),data+1.toByte(),data.reversedArray())) {
            assertThrows(IllegalStateException::class.java) {
                db.record(verifiedCopy(entry,source(),{ByteArrayOutputStream()},{bytes?.inputStream()}))
            }
        }
        assertThrows(IOException::class.java) {
            db.record(verifiedCopy(entry,source(),{ByteArrayOutputStream()},{object:ByteArrayInputStream(data) {
                override fun close():Unit=throw IOException("read close")
            }}))
        }
        assertThrows(CancellationException::class.java) {
            db.record(verifiedCopy(entry,source(),{ByteArrayOutputStream()},{data.inputStream()}) { throw CancellationException() })
        }
        assertNull(store().read().label(entry,true))
    }

    @Test fun nativeTextAndImageKeepOriginalBytesAndTimestampOnlyVersions() {
        val db=store()
        val image=ByteArray(132000) { it.toByte() }
        for((suffix,content) in listOf("txt" to "cópia\nsegunda linha".toByteArray(), "png" to image)) {
            val e=entry.copy(id="usp:8:$suffix",pdf=null,preview="$base/mod_resource/content/1/A.$suffix",
                fileRevision=null,fileBytes=null)
            val target=temp.newFile()
            val copy=verifiedCopy(e,temp.newFile().apply { writeBytes(content) },
                {target.outputStream()},{target.inputStream()})
            assertArrayEquals(content,target.readBytes())
            val saved=db.record(copy)
            assertEquals(current,saved.label(e,true))
            assertEquals(old,saved.label(e.copy(modified=20),true))
            assertEquals(unknown,saved.label(e.copy(modified=0),true))
        }
        assertEquals(2,store().read().records.size)
    }

    @Test fun deniedOrFailedReplacementCannotUpgradeAnOlderReceipt() {
        val db=store(); db.record(receipt())
        val replacement=entry.copy(modified=20)
        assertThrows(SecurityException::class.java) {
            db.record(verifiedCopy(replacement,source(),{ByteArrayOutputStream()},{throw SecurityException()}))
        }
        val failing=object:OutputStream() { override fun write(b:Int):Unit=throw IOException("full") }
        assertThrows(IOException::class.java) {
            db.record(verifiedCopy(replacement,source(),{failing},{data.inputStream()}))
        }
        assertEquals(old,store().read().label(replacement,true))
    }

    @Test fun logoutRejectsLateWritersEvenIfAccountReturns() {
        val old=store();val parallel=store();val copy=receipt()
        old.record(copy)
        SavedCopyStore.clear(root)
        assertNull(store().read().label(entry,true))
        assertThrows(IllegalStateException::class.java) { parallel.record(copy) }
        assertNull(store().read().label(entry,true))
        assertEquals(current,store().record(copy).label(entry,true))
    }

    @Test fun damagedHistoryNeverReportsAnExport() {
        store().record(receipt())
        val file=root.listFiles()!!.single()
        val bytes=file.readBytes();bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte();file.writeBytes(bytes)
        assertNull(store().read().label(entry,true))
        assertEquals(current,store().record(receipt()).label(entry,true))
    }
}
