package com.tchello.edisciplinas

import com.tchello.edisciplinas.WatchKind.*
import org.junit.Assert.*
import com.tchello.edisciplinas.moodle.Enrollment
import com.tchello.edisciplinas.moodle.MoodleException
import kotlinx.coroutines.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SessionChangesTest {
    @get:Rule val folder = TemporaryFolder()
    private fun open(owner: Long = 7, token: String = "fixture") = WatchStore(folder.root, token, owner)

    @Test fun bookmarksReopenBySessionAcrossTermsAndNeverLeakOrResurrect() {
        val db = open()
        val item = "usp:23:45"
        db.toggleFavorite(item)
        open().toggleFavorite("usp:37:45")
        val saved = open().favorites()
        assertEquals(setOf(item, "usp:37:45"), saved)
        val rows = listOf(Entry("usp:22:45", "ABC", "", "Lista", "", courseId = 22),
            Entry(item, "ABC", "", "Lista", "", courseId = 23))
        val partial = StudyCatalog(rows)
        assertEquals(listOf(rows[1]), partial.search("", saved))
        assertEquals(listOf(rows[1]), partial.home(java.time.Instant.EPOCH, saved, true).saved)
        assertEquals(listOf(rows[1].copy(course = "ABC · 23")), relabelEntries(rows, mapOf(23L to "ABC · 23")))
        assertEquals(saved, open().favorites())
        assertTrue(open(owner = 99).favorites().isEmpty())
        assertTrue(open(token = "another").favorites().isEmpty())
        assertFalse(folder.root.listFiles()!!.any { item in it.readBytes().decodeToString() })
        open().toggleFavorite(item)
        assertEquals(setOf("usp:37:45"), open().favorites())
        open().clear()
        db.toggleFavorite(item)
        assertTrue(open().favorites().isEmpty())
    }

    @Test fun firstBookmarkUpgradesV3WithoutLosingRulesPendingOrReadState() {
        val db = open()
        val rule = WatchRule(false, setOf(MATERIAL), setOf(MATERIAL), setOf("23:1"), true, setOf("23:1", "23:2"))
        db.set(23, rule)
        val snapshot = folder.root.listFiles()!!.single()
        val payload = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(payload).use { out ->
            out.writeInt(3)
            out.writeInt(1); out.writeLong(23); out.writeBoolean(false)
            repeat(2) { out.writeInt(1); out.writeUTF("MATERIAL") }
            out.writeInt(1); out.writeUTF("23:1"); out.writeBoolean(true)
            out.writeInt(2); out.writeUTF("23:1"); out.writeUTF("23:2")
            out.writeInt(1); out.writeLong(23); out.writeUTF("MATERIAL"); out.writeInt(0)
            out.writeInt(1); out.writeUTF("pending"); out.writeLong(23); out.writeUTF("MATERIAL")
            out.writeInt(3); out.writeBytes("old"); out.writeBoolean(false); out.writeLong(1000)
            out.writeBoolean(false); out.writeBoolean(true); out.writeBoolean(true)
        }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(sessionKey("fixture", "watch/data/7"), "AES"))
        snapshot.writeBytes(cipher.iv + cipher.doFinal(payload.toByteArray()))
        assertTrue(open().favorites().isEmpty())
        open().toggleFavorite("usp:23:3")
        assertEquals(setOf("usp:23:3"), open().favorites())
        assertEquals(rule, open().rules()[23L])
        val item = open().feed().single()
        assertTrue(item.fileUpdated && !item.read)
        assertEquals(listOf(item), open().pending(23))
        val restored = open().preferences()
        assertEquals(setOf("usp:23:3"), restored.favorites)
        assertEquals(rule, restored.rules[23L])
        assertEquals(listOf(item), restored.feed)
    }

    @Test fun failedWriteCannotOverwriteOtherPreferences() {
        val db = open()
        val rule = WatchRule(follow = setOf(GRADE))
        db.set(3, rule)
        val file = folder.root.listFiles()!!.single()
        val obstruction = java.io.File(file.path + ".tmp")
        assertTrue(obstruction.mkdir())
        assertThrows(java.io.IOException::class.java) { db.visibility(3, true) }
        assertEquals(rule, open().rules()[3L])
        file.appendBytes(byteArrayOf(1))
        val before = file.readBytes()
        assertThrows(java.io.IOException::class.java) { db.toggleFavorite("usp:3:4") }
        assertThrows(java.io.IOException::class.java) { db.visibility(3, false) }
        assertThrows(java.io.IOException::class.java) { db.set(3, WatchRule()) }
        assertThrows(java.io.IOException::class.java) { db.preferences() }
        assertArrayEquals(before, file.readBytes())
    }

    @Test fun logoutBeforeAdoptionRetiresExistingWritersAndClearsStoredReferences() {
        val first = open()
        first.toggleFavorite("usp:3:4")
        first.set(3, WatchRule(follow = setOf(GRADE)))
        WatchStore.clearAll(folder.root)
        first.toggleFavorite("usp:3:5")
        assertTrue(open().favorites().isEmpty())
        assertTrue(open().rules().isEmpty())
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun hiddenCourseKeepsUnreadAndTopicScopeButNeverAlertsForHiddenInterval() {
        val rule = WatchRule(false, setOf(MATERIAL), setOf(MATERIAL), setOf("23:1"), true, setOf("23:1", "23:2"))
        val other = WatchRule(follow = setOf(TASK), notify = setOf(TASK))
        val db = open()
        db.set(23, rule); db.set(37, other)
        db.observe(23, MATERIAL, emptyList())
        val item = Signal(MATERIAL, "1", "Aula", "r1", sectionKey = "23:1")
        val unread = db.observe(23, MATERIAL, listOf(item)).single()
        db.visibility(23, true)
        assertEquals(rule.copy(hidden = true), open().rules()[23L])
        assertTrue(open().feed().isEmpty())
        assertTrue(db.pending(23).isEmpty())
        val newer = item.copy(key = "2", sectionKey = "23:3")
        assertTrue(db.observe(23, MATERIAL, listOf(newer), rule).isEmpty())
        open().visibility(23, false)
        assertEquals(mapOf(23L to rule, 37L to other), open().rules())
        assertTrue(db.observe(23, MATERIAL, listOf(item, newer)).isEmpty())
        assertEquals(listOf(unread), open().feed())
        assertTrue(db.pending(23).isEmpty())
        assertEquals(1, db.observe(23, MATERIAL, listOf(newer.copy(revision = "r2"))).size)
    }

    @Test fun cancelDoesNotForgetButARejectionStillInvalidates() {
        assertEquals(ConnectionDecision.STOP, connectionDecision(cancelled = true, rejected = false, expected = 4, actual = 4))
        assertEquals(ConnectionDecision.REVOKE, connectionDecision(true, true, null, null))
        assertEquals(ConnectionDecision.REVOKE, connectionDecision(true, false, 4, 5))
        assertEquals(ConnectionDecision.ACCEPT, connectionDecision(false, false, 4, 4))
    }

    @Test fun interruptedEnrollmentCannotAdoptLateSuccessAndCannotMaskDenial() = runBlocking {
        for (rejected in listOf(false, true)) {
            val entered = CountDownLatch(1)
            val never = CountDownLatch(1)
            var adopted = false
            var revoked = false
            val attempt = launch(Dispatchers.IO) {
                guardedEnrollment(Dispatchers.Unconfined, {
                    entered.countDown()
                    try { never.await(5, TimeUnit.SECONDS) } catch (_: InterruptedException) { /* response races cancel */ }
                    if (rejected) throw MoodleException(MoodleException.Reason.AUTHENTICATION)
                    Enrollment(7, emptyList())
                }) { result ->
                    val denied = (result.exceptionOrNull() as? Exception)?.deniesAccess() == true
                    when (connectionDecision(!isActive, denied, 7, result.getOrNull()?.owner)) {
                        ConnectionDecision.ACCEPT -> adopted = true
                        ConnectionDecision.REVOKE -> revoked = true
                        ConnectionDecision.STOP -> Unit
                    }
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            attempt.cancelAndJoin()
            assertFalse(adopted)
            assertEquals(rejected, revoked)
        }
    }

    @Test fun failedCleanupStillAttemptsAllOtherAccountStores() {
        val attempted = mutableListOf<Int>()
        assertFalse(cleanAccountData({ attempted += 1; throw java.io.IOException() },
            { attempted += 2 }, { attempted += 3; throw SecurityException() }, { attempted += 4 }))
        assertEquals(listOf(1, 2, 3, 4), attempted)
        assertTrue(cleanAccountData({ attempted += 5 }))
    }

    @Test fun refreshAndEditLocksMatchOperations() {
        val idle = CampusLocks(false, false, false, false, false, false)
        assertTrue(idle.refresh && idle.visibility)
        assertFalse(idle.copy(saving = true).refresh)
        assertFalse(idle.copy(saving = true).visibility)
        assertFalse(idle.copy(writing = true).refresh)
        assertFalse(idle.copy(opening = true).refresh)
        assertFalse(idle.copy(refreshing = true).visibility)
        assertFalse(idle.copy(closing = true).refresh)
        assertFalse(idle.copy(syncing = true).refresh)
    }
}