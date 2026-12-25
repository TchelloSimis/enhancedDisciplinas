package com.tchello.edisciplinas.moodle

import org.junit.Assert.*
import org.junit.Test

class SubmissionDraftTest {
    private val target = SubmissionTarget(1, 2, 3, 4)
    private val empty = SubmissionContent(emptyList(), emptyList())
    private val rules = SubmissionRules(true, true, null, 50, emptyList(), 0, 1, "Tarefa")
    private val view = SubmissionView(target, null, empty, null, empty, emptyList(), rules, null)
    private val file = SubmissionUpload("nota.txt", byteArrayOf(1, 2))
    private val draft = SubmissionDraft(target, text = "local", file = file).received(view)

    @Test fun missingRulesAndRemoteDraftPreserveLocalWorkWithoutAuthorizingWrites() {
        val blocked = draft.received(view.copy(rules = null))
        assertTrue(blocked.recoverable)
        assertNull(blocked.reviewInput())
        val remote = blocked.received(view.copy(current = SubmissionRecord(7, 0, WorkState.DRAFT, 1, empty, true, emptySet())))
        assertNull(remote.reviewInput())
        val recovered = remote.received(view).reviewInput()!!
        assertSame(file, recovered.file)
        assertEquals("local", recovered.text)
        assertNull(remote.received(view.copy(rules = rules.copy(bytes = null))).reviewInput())
        assertFalse(remote.discarded().dirty)
    }

    @Test fun lostReceiptRequiresNewReadAndNewConfirmation() {
        val pending = draft.reviewInput()!!
        val checking = draft.copy(review = pending).confirm(pending)!!
        assertNull(checking.confirm(pending))
        val uncertain = checking.completed(SubmissionResult(view, false))
        assertNull(uncertain.reviewInput())
        assertTrue(uncertain.dirty)
        val checked = uncertain.received(view)
        assertNull(checked.confirm(pending))
        assertNotNull(checked.reviewInput())
        assertFalse(checking.completed(SubmissionResult(view, true)).dirty)
    }

    @Test fun pickerAndReviewBelongToOneLiveTarget() {
        val picking = draft.copy(selecting = true)
        assertNull(picking.reviewInput())
        assertSame(file, picking.picked(null).file)
        assertFalse(picking.picked(null).selecting)
        assertThrows(IllegalArgumentException::class.java) { draft.received(view.copy(target = target.copy(user = 9))) }
        assertThrows(IllegalArgumentException::class.java) { draft.received(view.copy(target = target.copy(assignment = 8))) }
        assertFalse(draft.revoked().dirty)
        assertNull(draft.revoked().view)
    }
}
