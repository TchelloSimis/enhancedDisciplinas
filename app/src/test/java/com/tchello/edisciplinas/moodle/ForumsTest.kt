package com.tchello.edisciplinas.moodle

import com.tchello.edisciplinas.auth.attachmentAllowed
import com.tchello.edisciplinas.discussionSignals
import com.tchello.edisciplinas.Entry
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URL
import java.net.URLDecoder
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

class ForumsTest {
    @Test fun oneCourseDirectoryForManyForums() {
        val rows=(42L..43L).map { Entry("f:$it","A","Geral","Avisos","",courseId=7,moduleId=it,kind="forum") }
        val signals=client(forums,page(1..1),page(2..2)).discussionSignals("test",7,rows)
        assertEquals(listOf("42:1","43:2"),signals.map {it.key})
        assertEquals(listOf(null,"8","42"),calls.map {it["forumid"]})
    }
    private val calls = mutableListOf<Map<String, String>>()
    private val forums = """[{"course":7,"cmid":43,"id":42},{"course":7,"cmid":42,"id":8}]"""
    private val root = "https://edisciplinas.usp.br/pluginfile.php/70/mod_forum"
    private fun client(vararg responses: String): MoodleClient {
        val queue = responses.iterator()
        return MoodleClient { url: URL ->
            object : HttpsURLConnection(url) {
                val form = ByteArrayOutputStream()
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getOutputStream() = form
                override fun getResponseCode() = 200
                override fun getInputStream() = queue.next().byteInputStream().also {
                    calls += form.toString("UTF-8").split('&').associate {
                        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
                    }
                }
                override fun getCipherSuite() = "test"
                override fun getLocalCertificates(): Array<Certificate>? = null
                override fun getServerCertificates() = emptyArray<Certificate>()
            }
        }
    }

    private fun page(ids: IntRange) = ids.joinToString(prefix = """{"warnings":[],"discussions":[""", postfix = "]}") {
        """{"id":${it + 700},"discussion":$it,"name":"Física &amp; Química","pinned":true,
            "userfullname":"João","usermodifiedfullname":"Ana","timemodified":${1700000000L + it},
            "modified":11,"numreplies":3,"message":"<p>Relatório</p>"}"""
    }

    @Test fun resolvesModulePagesAndSortsDiscussionMomentsNotFirstPosts() {
        val result = client(forums, page(1..20), page(21..21)).forumChanges("test", 7, 42)
        assertEquals((21L downTo 1L).toList(), result.map { it.id })
        assertEquals(ForumMoment(21, "Física & Química", 1700000021, 3), result.first())
        assertEquals(listOf("mod_forum_get_forums_by_courses", "mod_forum_get_forum_discussions",
            "mod_forum_get_forum_discussions"), calls.map { it["wsfunction"] })
        assertEquals("7", calls.first()["courseids[0]"])
        assertEquals(listOf("0", "1"), calls.drop(1).map { it["page"] })
        assertTrue(calls.drop(1).all { it["forumid"] == "8" && it["perpage"] == "20" && it["sortorder"] == "1" })
    }

    @Test fun searchMatchesLoadedTopicsIgnoringAccentsAndCase() {
        val batch = client(page(1..1)).forumPage("test", 8, 0)
        assertFalse(batch.more)
        for (term in listOf("fisica", "  JOAO ", "ana", "relatorio", ""))
            assertEquals(1L, batch.topics.matchingTopics(term).single().moment.id)
        assertTrue(batch.topics.matchingTopics("inexistente").isEmpty())
    }

    @Test fun refusesMissingAmbiguousAndWrongCourseWithoutGuessingForum() {
        for (payload in listOf("[]", forums.replace("\"course\":7", "\"course\":9"), forums.replace("43", "42"))) {
            assertThrows(MoodleException::class.java) { client(payload).forumChanges("test", 7, 42) }
        }
        assertTrue(calls.all { it["wsfunction"] == "mod_forum_get_forums_by_courses" })
    }

    @Test fun failuresDoNotLookLikeAnEmptyOrPartialAlertSnapshot() {
        assertTrue(client(forums, page(1..0)).forumChanges("test", 7, 42).isEmpty())
        for (payload in listOf("{}", page(1..20), page(1..1).replace("discussion\"", "other\""),
            page(1..1).replace("1700000001", "1700000001000"),
            page(1..1).replace("\"numreplies\":3", "\"numreplies\":-1"),
            """{"discussions":[],"warnings":[{"warningcode":"1"}]}""")) {
            assertThrows(MoodleException::class.java) { client(forums, page(1..20), payload).forumChanges("test", 7, 42) }
        }
        val ex = assertThrows(MoodleException::class.java) {
            client(forums, """{"errorcode":"invalidtoken"}""").forumChanges("test", 7, 42)
        }
        assertEquals(MoodleException.Reason.AUTHENTICATION, ex.reason)
    }

    private val conversation = """{"courseid":7,"forumid":8,"warnings":[],"posts":[
        {"id":701,"discussionid":1,"parentid":null,"timecreated":1700000000,"author":{"fullname":"Ana"},
         "subject":"Aula","message":"<p>Olá</p><p>Turma</p><script>não</script>",
         "attachments":[{"filename":"a.pdf","url":"$root/attachment/701/a.pdf?forcedownload=1"},
            {"url":"$root/attachment/702/outro.pdf"},{"url":"$root/attachment/701/%2e%2e/b.pdf"},
            {"url":"$root/attachment/701/a.pdf?token=falso"},{"url":"https://example.org/file.pdf"}],
         "messageinlinefiles":[{"url":"$root/post/701/g.png"}]},
        {"id":702,"discussionid":1,"parentid":701,"timecreated":1700000001,"author":{"fullname":"João"},
         "isprivatereply":true,"message":"Recebi"},
        {"id":703,"discussionid":1,"parentid":702,"timecreated":null,"isdeleted":true,"message":"oculto"}]}"""

    @Test fun conversationUsesOnlyGetAndKeepsParentAndScopedFiles() {
        val posts = client(conversation).forumPosts("test", 7, 8, 1)
        val form = calls.single()
        assertEquals("mod_forum_get_discussion_posts", form["wsfunction"])
        assertEquals("1", form["discussionid"])
        assertEquals("ASC", form["sortdirection"])
        assertEquals("1", form["includeinlineattachments"])
        assertNull(posts.first().parent)
        assertEquals("Olá\nTurma", posts.first().message)
        assertEquals(listOf("a.pdf", "g.png"), posts.first().files.map { it.title })
        assertTrue(posts.first().files.all { attachmentAllowed("forum", it.address) })
        assertEquals("João", posts[1].author)
        assertTrue(posts[1].privateReply)
        assertEquals(701L, posts[1].parent)
        assertEquals("", posts.last().message)
    }

    @Test fun rejectsMismatchedPostScopeOrDuplicateIds() {
        for (data in listOf(conversation.replace("courseid\":7", "courseid\":8"),
            conversation.replace("forumid\":8", "forumid\":7"), conversation.replace("discussionid\":1", "discussionid\":2"),
            conversation.replace("703", "702"))) {
            assertThrows(MoodleException::class.java) { client(data).forumPosts("test", 7, 8, 1) }
        }
    }
}