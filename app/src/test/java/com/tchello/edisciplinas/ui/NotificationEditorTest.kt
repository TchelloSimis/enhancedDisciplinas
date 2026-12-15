package com.tchello.edisciplinas.ui

import com.tchello.edisciplinas.*
import com.tchello.edisciplinas.WatchKind.*
import com.tchello.edisciplinas.moodle.Course
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NotificationEditorTest {
    @get:Rule val directory = TemporaryFolder()
    private val original = WatchRule(follow = setOf(MATERIAL, TASK, FORUM), notify = setOf(MATERIAL),
        sections = setOf("42:8"), includeNewTopics = true, knownSections = setOf("42:8", "42:9"))
    private val visible = setOf("42:8", "42:9", "42:10")

    @Test fun onlyEnrolledActiveAlertsAcrossTermsByOfferingId() {
        val current = Period(2026, 2)
        val old = Period(2025, 2)
        fun course(id: Long) = Course(id, "Cálculo", "MAT")
        val terms = mapOf(old to listOf(course(12)), current to listOf(course(42), course(43), course(44)))
        val rules = mapOf(12L to original, 42L to original, 43L to original.copy(hidden = true),
            44L to original.copy(notify = emptySet()), 45L to original)
        val rows = alertCourses(terms, rules, current)
        assertEquals(listOf(42L, 12L), rows.map { it.id })
        assertEquals(listOf(current, old), rows.map { it.period })
        assertNull(WatchEdit(rules.getValue(43)).result(visible, true))
    }

    @Test fun muteAndReopenDoesNotResetFeedFollowOrFutureTopics() {
        fun store() = WatchStore(directory.root, "fixture", 5)
        store().set(42, original)
        store().set(43, WatchRule(hidden = true))
        store().observe(42, MATERIAL, emptyList())
        val news = store().observe(42, MATERIAL, listOf(Signal(MATERIAL,"id","Lista","rev",sectionKey="42:8")))
        assertEquals(1, news.size)
        val muted = WatchEdit(original).alert(MATERIAL, false).result(visible, true)
        assertEquals(original.copy(notify = emptySet()), muted)
        store().set(42, requireNotNull(muted))
        assertEquals(muted, store().rules()[42L])
        assertEquals(WatchRule(hidden = true), store().rules()[43L])
        assertEquals(news, store().feed())
        assertTrue(store().pending(42).isEmpty())
    }

    @Test fun enablingAnotherAlertAddsOnlyItsRequiredFollow() {
        val edit = WatchEdit(original).alert(GRADE, true)
        assertEquals(original.copy(follow = original.follow + GRADE, notify = original.notify + GRADE),
            edit.result(emptySet(), false))
        assertEquals(original, edit.alert(GRADE, false).result(visible, true))
        assertEquals(original.copy(notify = setOf(TASK)),
            edit.alert(GRADE, false).alert(TASK, true).alert(MATERIAL, false).result(visible, false))
    }

    @Test fun missingAndImplicitSelectionsSurvivePickingAndExcludedIdsStayExcluded() {
        val partial = visible - "42:8"
        val edit = WatchEdit(original)
        assertEquals(setOf("42:8", "42:10"), edit.selected(partial))
        val changed = edit.choose(setOf("42:8"), true, partial)
        val saved = requireNotNull(changed.result(partial, true))
        assertEquals(setOf("42:8", "42:11"), saved.selectedSections(visible + "42:11"))
        assertEquals(original.follow, saved.follow)
        assertEquals(original.notify, saved.notify)
    }

    @Test fun selectingNoneIsNotAllAndFutureOnlyRequiresFullSnapshotOnActivation() {
        val initial = original.copy(sections = emptySet(), includeNewTopics = false, knownSections = emptySet())
        val none = WatchEdit(initial).choose(emptySet(), false, visible)
        assertNull(none.result(visible, true))
        val future = none.choose(emptySet(), true, visible)
        assertNull(future.result(visible, false))
        val saved = requireNotNull(future.result(visible + "42:11", true))
        assertEquals(setOf("42:12"), saved.selectedSections(visible + "42:11" + "42:12"))
        assertEquals(initial, WatchEdit(saved).chooseAll().result(visible, false))
    }

    @Test fun powerAndBackgroundWarningsStayIndependentOfJobAndPermission() {
        val normal = NotificationStatus(true, true, false, false, mapOf("background" to 10L, "bgOk" to 10L))
        assertNull(normal.warning)
        assertFalse(normal.failed)
        assertEquals("Economia de bateria ativa", normal.copy(powerSave = true).warning)
        val limited = normal.copy(powerSave = true, restricted = true)
        assertEquals("Segundo plano restrito", limited.warning)
        assertEquals("Bloqueadas pelo Android", limited.copy(allowed = false).warning)
        assertEquals("Verificação automática desativada", limited.copy(scheduled = false).warning)
        assertTrue(limited.copy(stamps = mapOf("background" to 11L, "bgOk" to 10L)).failed)
    }
}
