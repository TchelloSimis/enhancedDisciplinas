package com.tchello.edisciplinas

import com.tchello.edisciplinas.WatchKind.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class WatchStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private fun open(token: String = "synthetic-session", owner: Long = 11) =
        WatchStore(folder.root, token, owner)
    private val active = WatchRule(follow = setOf(TASK, GRADE), notify = setOf(TASK))
    private val task = Signal(TASK, "private-key", "Exercício privado", "private-revision", "private-entry")

    @Test fun restartAndNamespaceIsolation() {
        val db = open()
        db.set(42, active)
        db.observe(42, TASK, emptyList())
        val before = System.currentTimeMillis()
        val news = open().observe(42, TASK, listOf(task)).single()
        assertTrue(news.time in before..System.currentTimeMillis())
        assertEquals(task.entryId, news.entryId)
        assertEquals(task.title, news.title)
        assertFalse(news.read)
        assertEquals(listOf(news), db.feed())
        open().markRead(setOf(news.id, "unknown"))
        assertEquals(listOf(news.copy(read = true)), open().feed())
        assertTrue(open().observe(42, TASK, listOf(task)).isEmpty())
        val file = folder.root.listFiles()!!.single()
        val disk = file.name + file.readBytes().decodeToString()
        for (text in listOf(task.key, task.title, task.revision, task.entryId!!, "synthetic-session")) {
            assertFalse(disk.contains(text))
        }
        for (other in listOf(open(owner = 12), open("other"))) {
            assertTrue(other.rules().isEmpty() && other.feed().isEmpty())
            other.set(42, WatchRule(hidden = true))
            other.clear()
            assertEquals(active, open().rules()[42L])
        }
    }

    @Test fun independentBaselinesAndFeedOnlyChanges() {
        val db = open()
        val grade = task.copy(kind = GRADE, entryId = null)
        for (id in listOf(42L, 43L)) {
            db.set(id, active.copy(notify = setOf(TASK, FORUM)))
            assertEquals(active, db.rules()[id])
            assertTrue(db.observe(id, TASK, listOf(task)).isEmpty())
            assertTrue(db.observe(id, GRADE, listOf(grade)).isEmpty())
            assertTrue(db.observe(id, FORUM, listOf(task.copy(kind = FORUM))).isEmpty())
        }
        assertTrue(db.feed().isEmpty())
        assertTrue(db.observe(42, GRADE, listOf(grade.copy(revision = "edited"))).isEmpty())
        assertEquals(GRADE, db.feed().single().kind)
        db.set(42, active.copy(notify = active.follow))
        val next = db.observe(42, GRADE, listOf(grade.copy(revision = "again"))).single()
        assertEquals(next, db.feed().first())
        assertNull(next.entryId)
        assertEquals(2, db.feed().map { it.id }.distinct().size)
    }

    @Test fun foreignSignalsCannotInitializeOrPolluteAnotherKind() {
        val db = open()
        db.set(42, active)
        val grade = task.copy(kind = GRADE)
        assertTrue(db.observe(42, TASK, listOf(grade)).isEmpty())
        assertTrue(db.observe(42, TASK, listOf(task.copy(key = "first"))).isEmpty())
        assertTrue(db.observe(42, TASK, listOf(grade)).isEmpty())
        assertTrue(db.feed().isEmpty())
        assertEquals(TASK, db.observe(42, TASK, listOf(task, grade)).single().kind)
    }

    @Test fun partialPagesAndDelayedReplaysDoNotDuplicate() {
        val db = open()
        db.set(42, active)
        val second = task.copy(key = "other")
        db.observe(42, TASK, listOf(task, second))
        db.observe(42, TASK, emptyList())
        db.observe(42, TASK, listOf(second))
        assertTrue(open().observe(42, TASK, listOf(task)).isEmpty())
        val edit = task.copy(revision = "2")
        val change = db.observe(42, TASK, listOf(edit, edit)).single()
        assertTrue(open().observe(42, TASK, listOf(task, second)).isEmpty())
        assertTrue(db.observe(42, TASK, listOf(edit)).isEmpty())
        assertEquals(listOf(change), db.feed())
    }

    @Test fun disableAndHidePurgeAffectedFeedAndRestartSilently() {
        val db = open()
        db.set(42, active)
        db.observe(42, TASK, emptyList())
        db.observe(42, GRADE, emptyList())
        db.observe(42, TASK, listOf(task))
        db.observe(42, GRADE, listOf(task.copy(kind = GRADE)))
        db.set(42, active.copy(follow = setOf(GRADE)))
        assertEquals(GRADE, db.feed().single().kind)
        assertTrue(db.rules().getValue(42).notify.isEmpty())
        db.set(42, active)
        assertTrue(db.observe(42, TASK, listOf(task.copy(revision = "2"))).isEmpty())
        db.set(42, active.copy(hidden = true))
        assertTrue(open().feed().isEmpty())
        assertTrue(db.observe(42, TASK, listOf(task)).isEmpty())
        db.set(42, active)
        assertTrue(db.observe(42, TASK, listOf(task.copy(revision = "3"))).isEmpty())
        assertTrue(db.feed().isEmpty())
        assertEquals(1, db.observe(42, TASK, listOf(task.copy(revision = "4"))).size)
    }

    @Test fun concurrentReadersAndWritersMergeAndNotifyOnce() {
        val db = open()
        db.set(42, active)
        db.observe(42, TASK, emptyList())
        val first = db.observe(42, TASK, listOf(task)).single()
        val pool = Executors.newFixedThreadPool(8)
        val gate = CyclicBarrier(8)
        try {
            val futures = (1L..8L).map { id -> pool.submit<List<News>> {
                val worker = open()
                gate.await(10, TimeUnit.SECONDS)
                worker.set(id, active)
                worker.markRead(setOf(first.id))
                worker.observe(42, TASK, listOf(task.copy(key = "same"), task.copy(key = "$id")))
            } }
            val alerts = futures.flatMap { it.get(20, TimeUnit.SECONDS) }
            assertEquals(9, alerts.size)
            assertEquals(9, db.rules().size)
            assertEquals((alerts + first.copy(read = true)).toSet(), db.feed().toSet())
            assertEquals(10, db.feed().size)
        } finally { pool.shutdownNow() }
    }

    @Test fun logoutFencesOldInstancesEvenAfterNewLogin() {
        val old = open()
        old.set(42, active)
        old.observe(42, TASK, emptyList())
        open().clear()
        old.set(43, active)
        assertTrue(folder.root.listFiles()!!.isEmpty())
        val fresh = open()
        fresh.set(42, active)
        fresh.observe(42, TASK, emptyList())
        assertTrue(old.observe(42, TASK, listOf(task)).isEmpty())
        old.clear()
        assertTrue(old.rules().isEmpty())
        assertEquals(1, fresh.observe(42, TASK, listOf(task)).size)
    }

    @Test fun tamperingCannotDeliverOrExposeNews() {
        val db = open()
        db.set(42, active)
        db.observe(42, TASK, emptyList())
        db.observe(42, TASK, listOf(task))
        folder.root.listFiles()!!.single().appendBytes(byteArrayOf(1))
        assertTrue(open().feed().isEmpty())
        assertTrue(db.rules().isEmpty())
        assertTrue(db.observe(42, TASK, listOf(task.copy(key = "new"))).isEmpty())
        db.clear()
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun failedPublishLeavesPriorSnapshotUsable() {
        val db = open()
        db.set(42, active)
        db.observe(42, TASK, emptyList())
        val file = folder.root.listFiles()!!.single()
        val obstacle = File(folder.root, file.name + ".tmp")
        assertTrue(obstacle.mkdir())
        assertThrows(IOException::class.java) { db.observe(42, TASK, listOf(task)) }
        obstacle.delete()
        assertTrue(open().feed().isEmpty())
        assertEquals(1, open().observe(42, TASK, listOf(task)).size)
    }
}
