package com.tchello.edisciplinas

import com.tchello.edisciplinas.WatchKind.MATERIAL
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MaterialWatchTest {
    @get:Rule val folder = TemporaryFolder()
    private fun db() = WatchStore(folder.root, "fixture", 8)
    private val first = Entry("a", "Curso", "Notas", "Lista", "", kind="resource", courseId=42,
        sectionKey="42:8", modified=4, fileRevision="one", fileBytes=123)
    private val auto = WatchRule(false, setOf(MATERIAL), setOf(MATERIAL), setOf("42:8"), true, setOf("42:8", "42:9"))
    private fun scan(vararg rows: Entry): List<News> {
        val rule = db().rules().getValue(42)
        return db().observe(42, MATERIAL, entrySignals(rows.toList(), MATERIAL, rule), rule)
    }

    @Test fun emptyAndDeselectedTopicsStayExcludedById() {
        db().set(42, auto)
        scan(first)
        val excluded = first.copy(id="b", sectionKey="42:9")
        val new = first.copy(id="c", sectionKey="42:10")
        assertEquals("c", scan(new, excluded, first.copy(section="Outra")).single().entryId)
        assertFalse(auto.includes(new.copy(sectionKey="42:pos3")))
        assertFalse(auto.includes(new.copy(sectionKey="43:10")))
        val ids = setOf("42:9", "42:10", "42:8")
        assertEquals(setOf("42:8", "42:10"), auto.selectedSections(ids))
        db().set(42, auto.copy(knownSections=ids))
        scan(first)
        assertTrue(scan(new.copy(id="d", section="Renomeado"), excluded).isEmpty())
        assertEquals("e", scan(new.copy(id="e", sectionKey="42:11")).single().entryId)
    }

    @Test fun futureOnlyNeverMeansAll() {
        db().set(42, auto.copy(sections=emptySet()))
        scan()
        assertTrue(scan(first).isEmpty())
        assertEquals("b", scan(first.copy(id="b",sectionKey="42:10")).single().entryId)
        assertThrows(IllegalArgumentException::class.java) { db().set(42, auto.copy(knownSections=setOf("42:pos0"))) }
    }

    @Test fun revisionsSurviveRestartReadingAndDelayedAcknowledgement() {
        db().set(42,auto)
        scan()
        val added = scan(first).single()
        assertFalse(added.fileUpdated)
        val changed = first.copy(fileRevision="two")
        val update = scan(changed).single()
        assertTrue(update.fileUpdated)
        db().markRead(setOf(added.id))
        assertEquals(listOf(update), db().pending(42))
        db().markRead(setOf(update.id))
        val next = scan(changed.copy(fileBytes=124)).single()
        assertTrue(next.fileUpdated)
        db().acknowledge(setOf(update.id))
        assertEquals(listOf(next),db().pending(42))
        assertTrue(scan(first).isEmpty())
        assertTrue(scan(changed.copy(fileBytes=124)).isEmpty())
        assertEquals(3, db().feed().size)
    }

    @Test fun activationAndReopeningKeepPendingEventsAndFocusInSync() {
        val fixed = auto.copy(includeNewTopics=false, knownSections=emptySet())
        db().set(42, fixed)
        scan(first)
        val added = scan(first.copy(id="b")).single()
        db().set(42, auto)
        val new = first.copy(id="c",sectionKey="42:11")
        val ignored = first.copy(id="d",sectionKey="42:9")
        val event = scan(first, new, ignored).single()
        assertEquals(listOf(event, added), db().pending(42))
        val ids = setOf("42:8", "42:9", "42:11")
        val persisted = db().rules().getValue(42)
        val selected = persisted.selectedSections(ids)
        db().set(42, persisted.copy(sections=selected, knownSections=ids, includeNewTopics=false))
        assertEquals(listOf(event, added), db().pending(42))
        val later = first.copy(id="e",sectionKey="42:12")
        assertTrue(scan(later, new, ignored).isEmpty())
        assertEquals(listOf(new), focusMaterials(listOf(later, new, ignored), emptySet(), db().rules(), null))
        assertTrue(scan(new.copy(fileRevision="two")).single().fileUpdated)
    }

    @Test fun migrationKeepsV2SelectionsAndPendingQueueWithoutReplayingTheCatalog() {
        db().set(42,auto)
        val snapshot = folder.root.listFiles()!!.single()
        val payload = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(payload).use { out ->
            out.writeInt(2)
            out.writeInt(1); out.writeLong(42); out.writeBoolean(false)
            repeat(2) { out.writeInt(1); out.writeUTF("MATERIAL") }
            out.writeInt(1); out.writeUTF("42:8")
            out.writeInt(1); out.writeLong(42); out.writeUTF("MATERIAL")
            out.writeInt(1); out.writeUTF("opaque-v2-digest")
            out.writeInt(1); out.writeUTF("pending"); out.writeLong(42); out.writeUTF("MATERIAL")
            out.writeInt(3); out.writeBytes("old"); out.writeBoolean(false); out.writeLong(1000)
            out.writeBoolean(false); out.writeBoolean(true)
        }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(sessionKey("fixture", "watch/data/8"), "AES"))
        snapshot.writeBytes(cipher.iv + cipher.doFinal(payload.toByteArray()))
        assertEquals(auto.copy(includeNewTopics=false, knownSections=emptySet()), db().rules()[42])
        val pending = db().pending(42).single()
        assertFalse(pending.fileUpdated)
        assertTrue(scan().isEmpty())
        assertTrue(scan(first, first.copy(id="b")).isEmpty())
        assertEquals(listOf(pending), db().pending(42))
        val next = scan(first.copy(fileRevision="two")).single()
        assertTrue(next.fileUpdated)
        assertEquals(listOf(next, pending), db().pending(42))
    }

    @Test fun metadataArrivalDoesNotPublishTheWholeCourse() {
        db().set(42,auto)
        scan(first.copy(fileRevision=null,fileBytes=null))
        assertTrue(scan(first).isEmpty())
        assertTrue(scan(first.copy(fileRevision=null,fileBytes=null)).isEmpty())
        assertTrue(scan(first.copy(modified=7)).single().fileUpdated)
        assertTrue(scan(first.copy(modified=7,section="Outra")).isEmpty())
    }
}