package com.tchello.edisciplinas

import com.tchello.edisciplinas.moodle.*
import org.junit.Assert.*
import org.junit.Test

class AcademicRefreshTest {
    private fun topic(id: Long) = ForumTopic(ForumMoment(id, "Texto", 1, 0), "", "", false, "")

    @Test fun keepDateAndZeroGradesOnTimeoutNotOnPermissionOrInvalidIdentity() {
        val live = LastRead(GradeReport(listOf(GradeItem("Prova", "0", false))), 123L)
        assertSame(live, live.afterFailure(MoodleException(MoodleException.Reason.TIMEOUT)))
        for (reason in listOf(MoodleException.Reason.AUTHENTICATION, MoodleException.Reason.PERMISSION,
            MoodleException.Reason.INVALID_RESPONSE)) assertNull(live.afterFailure(MoodleException(reason)))
        assertNull(live.afterFailure(MoodleException(MoodleException.Reason.HTTP, 403)))
    }

    @Test fun reloadForumAtomicallyOverLoadedPagesAndPreserveDisplacedAnchor() {
        val old = ForumWindow(10, listOf(topic(1), topic(2)), 1, true)
        val cached = LastRead(old, 456L)
        assertThrows(MoodleException::class.java) {
            forumWindow(old, 10, false, 2L) { page ->
                if (page == 1) throw MoodleException(MoodleException.Reason.NETWORK)
                ForumPage(10, listOf(topic(3)), true)
            }
        }
        assertSame(cached, cached.afterFailure(MoodleException(MoodleException.Reason.NETWORK)))
        val fresh = forumWindow(old, 10, false, 2L) { page ->
            ForumPage(10, listOf(topic(listOf(3L, 1L, 2L)[page])), page < 2)
        }
        assertEquals(listOf(3L, 1L, 2L), fresh.topics.map { it.moment.id })
        assertFalse(fresh.more)
        val empty = forumWindow(fresh, 10, false, 2L) { ForumPage(10, emptyList(), false) }
        assertTrue(empty.topics.isEmpty())
        assertNull(cached.afterFailure(MoodleException(MoodleException.Reason.PERMISSION)))
    }

    @Test fun gradeAnchorsIgnoreChangesToValueAndInsertionsAbove() {
        val first = GradeItem("Avaliação", "0", false)
        val second = GradeItem("Avaliação", null, false)
        val total = GradeItem("Avaliação", "0", true)
        val anchors = GradeAnchors()
        val keys = anchors.keys(listOf(first, second, total))
        assertEquals(3, keys.toSet().size)
        assertEquals(keys, anchors.keys(listOf(GradeItem("Nova", null, false),
            first, second.copy(grade = "9"), total)).drop(1))
    }

    @Test fun appendingIsDeduplicatedAndCannotMergeAnotherForum() {
        val prior = ForumWindow(1, listOf(topic(5)), 0, true)
        val next = forumWindow(prior, 1, true, null) { ForumPage(1, listOf(topic(5), topic(6)), false) }
        assertEquals(listOf(5L, 6L), next.topics.map { it.moment.id })
        assertThrows(MoodleException::class.java) { forumWindow(prior, 2, true, null) { error("unexpected read") } }
    }
}