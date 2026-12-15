package com.tchello.edisciplinas
import com.tchello.edisciplinas.WatchKind.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FocusTest {
    @get:Rule val folder=TemporaryFolder()
    private fun store()=WatchStore(folder.root,"test-only",8)
    private val list=Entry("1","Álgebra Linear","Listas de Exercícios","Folha 1","",courseId=42,sectionKey="42:7",kind="resource",modified=1)
    private val notes=list.copy(id="2",section="Notas de Aula",sectionKey="42:8",modified=500)
    private val mark=list.copy(id="3",section="Notas",sectionKey="42:9",modified=2)
    private val rows=listOf(notes,mark,list)
    private val rule=WatchRule(false,setOf(MATERIAL,GRADE),setOf(MATERIAL,GRADE),setOf("42:7","42:9"))
    @Test fun upgradesAlpha8WithNoBacklog() {
        val db=store();db.set(42,WatchRule(hidden=true))
        val old=folder.root.listFiles()!!.single()
        val payload=java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(payload).use {
            it.writeInt(1);it.writeInt(1);it.writeLong(42);it.writeBoolean(false)
            repeat(2){_-> it.writeInt(1);it.writeUTF("MATERIAL") }
            it.writeInt(1);it.writeLong(42);it.writeUTF("MATERIAL");it.writeInt(0)
            it.writeInt(1);it.writeUTF("previous");it.writeLong(42);it.writeUTF("MATERIAL")
            it.writeInt(3);it.writeBytes("old");it.writeBoolean(false);it.writeLong(1000L);it.writeBoolean(false)
        }
        val cipher=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,javax.crypto.spec.SecretKeySpec(sessionKey("test-only","watch/data/8"),"AES"))
        old.writeBytes(cipher.iv+cipher.doFinal(payload.toByteArray()))
        assertEquals(setOf(MATERIAL),store().rules().getValue(42).notify)
        assertEquals("old",db.feed().single().title);assertTrue(db.pending(42).isEmpty())
        db.observe(42,MATERIAL,entrySignals(listOf(list),MATERIAL));assertEquals(1,store().pending(42).size)
        assertEquals(2,store().feed().size)
    }
    @Test fun exactScopeNotTitleOrPrefix() {
        assertEquals(listOf("3","1"),entrySignals(rows,MATERIAL,rule).map {it.key})
        assertEquals(listOf("3","1"),focusMaterials(rows,emptySet(),mapOf(42L to rule),null).map {it.id})
        assertEquals(listOf("1"),focusMaterials(rows,setOf("3"),mapOf(42L to rule),null).map {it.id})
        assertTrue(entrySignals(listOf(notes.copy(section="Notas")),MATERIAL,rule).isEmpty())
        assertEquals("1",entrySignals(listOf(list.copy(section="Mudou")),MATERIAL,rule).single().key)
        assertTrue(focusMaterials(listOf(notes),emptySet(),mapOf(42L to rule),null).isEmpty())
    }
    @Test fun pendingUntilAcknowledgedAndNoReplayAfterSwitch() {
        val db=store();db.set(42,rule);assertEquals(rule,store().rules()[42])
        fun scan(items:List<Entry>,r:WatchRule=rule)=db.observe(42,MATERIAL,entrySignals(items,MATERIAL,r),r)
        assertTrue(scan(rows).isEmpty());assertTrue(scan(rows+notes.copy(id="4")).isEmpty())
        val n=scan(rows+list.copy(id="5")).single();assertEquals(n,store().pending(42).single())
        assertTrue(scan(rows+list.copy(id="5")).isEmpty());store().acknowledge(setOf(n.id));assertTrue(db.pending(42).isEmpty());assertFalse(db.feed().single().read)
        db.observe(42,GRADE,emptyList());db.observe(42,GRADE,listOf(Signal(GRADE,"m","P1","revision")))
        val next=rule.copy(sections=setOf("42:8"));db.set(42,next)
        assertEquals(GRADE,db.feed().single().kind);assertTrue(scan(rows+list.copy(id="6")).isEmpty());assertTrue(scan(rows,next).isEmpty())
        assertEquals(GRADE,db.pending(42).single().kind);db.markRead(db.feed().mapTo(hashSetOf()){it.id});assertTrue(db.pending(42).isEmpty())
    }
    @Test fun noSilentWideningOrBrokenCourse() {
        val db=store();assertThrows(IllegalArgumentException::class.java){db.set(42,rule.copy(sections=setOf("43:7")))}
        assertThrows(IllegalArgumentException::class.java){db.set(42,rule.copy(sections=setOf("42:pos0")))}
        db.set(42,rule);db.observe(42,MATERIAL,emptyList());db.observe(42,MATERIAL,entrySignals(rows,MATERIAL,rule))
        db.set(42,rule.copy(notify=emptySet()));assertTrue(db.pending(42).isEmpty());assertEquals(2,db.feed().size)
    }
    @Test fun balanceSubjectsAndAvoidFolderDuplication() {
        val other=list.copy(id="9",courseId=55,sectionKey="55:9",course="Outra")
        val choices=rows+other+list.copy(id="f",kind="folder",modified=900)+list.copy(id="f:7",kind="file",modified=900)
        assertEquals(listOf("f:7","9"),focusMaterials(choices,emptySet(),emptyMap(),null).take(2).map {it.id})
        assertEquals(listOf("9"),focusMaterials(choices,emptySet(),emptyMap(),55).map {it.id})
    }
}