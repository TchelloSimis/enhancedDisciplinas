package com.tchello.edisciplinas.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Local to this app. No cookies, private tokens, names, course content or passwords. */
internal class SessionStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "usp-access-v1"))
    private val alias = "edisciplinas.mobile.1"
    private fun store() = KeyStore.getInstance("AndroidKeyStore").also { it.load(null) }
    private fun key(create:Boolean):SecretKey {
        (store().getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());generateKey()
        }
    }
    @Synchronized fun read():String? {
        if (!file.baseFile.exists()) return null
        require(file.baseFile.length() == 60L)
        val bytes = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,bytes,0,12))
        return cipher.doFinal(bytes,12,bytes.size-12).decodeToString().also { require(it.matches(Regex("[0-9a-f]{32}"))) }
    }
    @Synchronized fun save(token:String) {
        require(token.matches(Regex("[0-9a-f]{32}")))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        val encoded=cipher.iv+cipher.doFinal(token.toByteArray())
        check(encoded.size == 60)
        val stream=file.startWrite()
        try { stream.write(encoded);file.finishWrite(stream) } catch (e:Exception) { file.failWrite(stream);throw e }
        check(read()==token)
    }
    @Synchronized fun clear() {
        file.delete()
        store().deleteEntry(alias)
        check(!file.baseFile.exists())
    }
}
