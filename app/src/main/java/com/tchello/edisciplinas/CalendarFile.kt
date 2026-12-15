package com.tchello.edisciplinas

import java.io.InputStream
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.security.MessageDigest

/** Deliberately limited to a snapshot of single Moodle events. No subscriptions or remote URLs. */
object CalendarFile {
    private const val MAX = 2_000_000
    private val stamp = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss").withResolverStyle(ResolverStyle.STRICT)
    private val escaped = Regex("""\\([,;nN\\])""")
    private fun text(s: String) = escaped.replace(s) { if (it.groupValues[1].equals("n",true)) "\n" else it.groupValues[1] }.trim()
    fun read(input: InputStream): List<Entry> {
        val data = ByteArray(MAX + 1)
        var size = 0
        while (size <= MAX) {
            val count = input.read(data, size, data.size - size)
            if (count < 0) break
            require(count > 0)
            size += count
        }
        require(size <= MAX)
        return parse(data.decodeToString(endIndex = size, throwOnInvalidSequence = true))
    }
    fun parse(raw: String): List<Entry> {
        val lines = raw.removePrefix("\uFEFF").trimEnd().replace(Regex("\\r?\\n[ \\t]"), "").lines()
        require(lines.first() == "BEGIN:VCALENDAR" && lines.last() == "END:VCALENDAR")
        val entries = linkedMapOf<String,Entry>()
        val digest = MessageDigest.getInstance("SHA-256")
        val hex = "0123456789abcdef"
        val stack = mutableListOf<String>()
        val fields = mutableMapOf<String,Pair<String,String>>()
        for (line in lines) {
            if (line.isBlank()) continue
            val head = line.substringBefore(':')
            val key = head.substringBefore(';').uppercase()
            val value = line.substringAfter(':')
            when (key) {
                "BEGIN" -> {
                    require(stack.size < 8)
                    if (value == "VEVENT") { require(stack == listOf("VCALENDAR")); fields.clear() }
                    stack.add(value)
                }
                "END" -> {
                    require(stack.removeLastOrNull() == value)
                    if (value != "VEVENT" || fields["STATUS"]?.second == "CANCELLED") continue
                    val (params, date) = fields.getValue("DTSTART")
                    val zone = params.split(';').firstOrNull { it.startsWith("TZID=") }?.let { ZoneId.of(it.substringAfter('=').trim('"')) } ?: uspZone
                    val allDay = date.length == 8
                    val time = if (allDay) LocalDate.parse(date,DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(uspZone).toInstant()
                        else LocalDateTime.parse(date.removeSuffix("Z"),stamp).atZone(if (date.endsWith('Z')) ZoneOffset.UTC else zone).toInstant()
                    val title = text(fields.getValue("SUMMARY").second)
                    val uid = fields.getValue("UID").second
                    require(uid.isNotBlank() && title.length in 1..500 && entries.size < 2000)
                    val id = buildString(64) {
                        for (byte in digest.digest(uid.toByteArray())) {
                            val n = byte.toInt() and 255
                            append(hex[n ushr 4]); append(hex[n and 15])
                        }
                    }
                    val category = fields["CATEGORIES"]?.second?.let(::text).orEmpty().ifBlank { "Calendário" }
                    require(category.length <= 300 && id !in entries)
                    // Ignore DESCRIPTION, attachments and URLs: exports can contain private links or HTML.
                    entries[id] = Entry(id,category,"Calendário importado",title,"",time,allDay)
                }
                else -> if (stack.lastOrNull() == "VEVENT") {
                    require(key !in setOf("RRULE","RDATE","EXDATE","RECURRENCE-ID")) { "recurrence" }
                    if (key in setOf("UID","SUMMARY","DTSTART","STATUS","CATEGORIES")) fields[key] = head to value
                }
            }
        }
        require(stack.isEmpty() && entries.isNotEmpty())
        return entries.values.sortedBy { it.date }
    }
}
