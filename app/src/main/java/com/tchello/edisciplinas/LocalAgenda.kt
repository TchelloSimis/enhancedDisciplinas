package com.tchello.edisciplinas

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import java.io.File
import java.time.Instant

/** Never retain the original export, subscription URI or description. */
class LocalAgenda(private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir,"agenda-v1.json"))
    fun load(): List<Entry>? {
        if (!file.baseFile.exists()) return null
        val array = JSONArray(file.readFully().decodeToString())
        require(array.length() in 1..2000)
        return List(array.length()) { i ->
            val fields = array.getJSONArray(i)
            Entry(fields.getString(0), fields.getString(1), "Calendário importado", fields.getString(2), "",
                Instant.ofEpochSecond(fields.getLong(3)), fields.getBoolean(4))
        }
    }
    fun replace(uri: Uri): List<Entry> {
        require(uri.scheme == "content")
        val entries = requireNotNull(context.contentResolver.openInputStream(uri)).use(CalendarFile::read)
        val array = JSONArray()
        entries.forEach { e -> array.put(JSONArray().put(e.id).put(e.course).put(e.title).put(e.date!!.epochSecond).put(e.allDay)) }
        val stream = file.startWrite()
        try {
            stream.write(array.toString().toByteArray())
            file.finishWrite(stream)
        } catch (ex: Exception) {
            file.failWrite(stream)
            throw ex
        }
        return checkNotNull(load()).also { check(it == entries) }
    }
    fun clear() { file.delete(); check(!file.baseFile.exists()) }
}
