package com.tchello.edisciplinas

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class CalendarFileTest {
    val file = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:4@usp\r\nSUMMARY:Lista\\, 1 de combina\r\n tória\r\nCATEGORIES:MAC\r\nDTSTART:20261215T020000Z\r\nBEGIN:VALARM\r\nSUMMARY:Alarme\r\nEND:VALARM\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
    @Test fun unfoldsAndConverts() {
        val event = CalendarFile.read(file.byteInputStream()).single()
        assertEquals("Lista, 1 de combinatória", event.title)
        assertEquals(14,event.date!!.atZone(uspZone).dayOfMonth)
        assertEquals("MAC",event.course)
        assertNull(event.link)
        assertEquals("36a7c085b849b836488f06417be64e9f4b49e43971c78255364f161528df1be7",event.id)
        assertEquals(event, CalendarFile.parse(file.replace("DTSTART:20261215T020000Z","DTSTART;TZID=America/Sao_Paulo:20261214T230000")).single())
    }
    @Test fun allDayVisibleUntilLocalMidnight() {
        val list = CalendarFile.parse(file.replace("DTSTART:20261215T020000Z","DTSTART;VALUE=DATE:20261214"))
        val catalog = StudyCatalog(list)
        assertEquals(1,catalog.home(Instant.parse("2026-12-15T02:59:59Z"), emptySet(),true).upcoming.size)
        assertTrue(catalog.home(Instant.parse("2026-12-15T03:00:00Z"), emptySet(),true).upcoming.isEmpty())
    }
    @Test fun rejectsBrokenSnapshots() {
        for (bad in listOf("", file.replace("END:VEVENT", ""),file.replace("020000Z", "250000Z"),file.replace("UID:","RRULE:FREQ=DAILY\nUID:")))
            assertTrue(runCatching { CalendarFile.parse(bad) }.isFailure)
        assertThrows(IllegalArgumentException::class.java) { CalendarFile.read(ByteArray(2_000_001).inputStream()) }
    }
}
