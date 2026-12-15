package com.tchello.edisciplinas

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Blocking operations in the app's single session. The caller supplies a key
 * derived from both token and user. Logout retires outstanding writers too. */
internal class SavedCopyStore(private val root:File, secret:ByteArray) {
    companion object {
        private const val LIMIT=30000
        private val lock=Any()
        private val sessions=mutableMapOf<File,Any>()
        fun clear(root:File)=synchronized(lock) {
            sessions.remove(root)
            root.listFiles()?.forEach { Files.deleteIfExists(it.toPath()) }
        }
    }
    private val session=synchronized(lock) { sessions.getOrPut(root) { Any() } }
    private val key=SecretKeySpec(secret,"AES")
    private val file=File(root,copyDigest(secret))

    fun read():SavedCopies=synchronized(lock) {
        if(sessions[root]!==session || !file.exists()) return@synchronized SavedCopies()
        try {
            require(file.length() in 36L..(LIMIT*320L+36))
            val data=file.readBytes()
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,data,0,12))
            val input=DataInputStream(cipher.doFinal(data,12,data.size-12).inputStream())
            require(input.readInt()==1)
            val rows=mutableMapOf<String,SavedCopy>()
            repeat(input.readInt().also { require(it in 0..LIMIT) }) {
                val id=input.readUTF()
                rows[id]=SavedCopy(id,input.readUTF(),input.readLong(),input.readUTF().ifEmpty { null },input.readLong())
            }
            require(input.available()==0)
            SavedCopies(rows)
        } catch(_:Exception) { SavedCopies() }
    }

    fun record(copy:SavedCopy):SavedCopies=synchronized(lock) {
        check(sessions[root]===session)
        val rows=read().records+(copy.id to copy)
        check(rows.size<=LIMIT)
        val data=ByteArrayOutputStream()
        DataOutputStream(data).use { out ->
            out.writeInt(1);out.writeInt(rows.size)
            for(row in rows.values) {
                out.writeUTF(row.id);out.writeUTF(row.path);out.writeLong(row.modified)
                out.writeUTF(row.revision.orEmpty());out.writeLong(row.bytes)
            }
        }
        check(data.size()<=LIMIT*320+8)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        check(cipher.iv.size==12)
        root.mkdirs()
        val temp=File.createTempFile("copies-",".tmp",root)
        try {
            temp.outputStream().use { it.write(cipher.iv);it.write(cipher.doFinal(data.toByteArray()));it.fd.sync() }
            Files.move(temp.toPath(),file.toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
        } finally { temp.delete() }
        SavedCopies(rows)
    }
}
