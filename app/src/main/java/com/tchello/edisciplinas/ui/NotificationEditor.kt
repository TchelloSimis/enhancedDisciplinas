package com.tchello.edisciplinas.ui

import com.tchello.edisciplinas.*
import com.tchello.edisciplinas.moodle.Course

internal data class AlertCourse(val id: Long, val title: String, val period: Period)

internal fun alertCourses(terms: Map<Period, List<Course>>, rules: Map<Long, WatchRule>,
                          selected: Period?): List<AlertCourse> = buildList {
    for ((period, courses) in terms.entries.sortedByDescending { it.key == selected }) {
        val visible = visibleCourses(courses, rules)
        val active = visible.filter { !rules[it.id]?.notify.isNullOrEmpty() }
        if (active.isEmpty()) continue
        val titles = courseTitles(visible)
        for (course in active) add(AlertCourse(course.id, titles.getValue(course.id), period))
    }
}

// A bell implies following, never the reverse. A bell-only edit must not renew the
// topic baseline, even if more sections have appeared since the last save.
internal data class WatchEdit(
    val original: WatchRule,
    val follow: Set<WatchKind> = original.follow,
    val alerts: Set<WatchKind> = original.notify,
    private val topics: WatchRule? = null,
    val all: Boolean = original.sections.isEmpty() && !original.includeNewTopics
) {
    val auto get() = !all && (topics ?: original).includeNewTopics

    fun alert(kind: WatchKind, on: Boolean) = copy(alerts = if (on) alerts + kind else alerts - kind)

    fun selected(visible: Set<String>): Set<String> = when {
        all -> emptySet()
        // Until first activation a refresh still belongs to the baseline.
        original.includeNewTopics -> (topics ?: original).selectedSections(visible)
        else -> (topics ?: original).sections
    }

    fun chooseAll() = copy(topics = null, all = true)

    fun choose(ids: Set<String>, includeNew: Boolean, visible: Set<String>): WatchEdit {
        val known = (topics ?: original).knownSections + visible + selected(visible) + ids
        return copy(all = false, topics = original.copy(sections = ids,
            includeNewTopics = includeNew, knownSections = known))
    }

    // null is an incomplete selection, not permission to widen it to "all".
    fun result(visible: Set<String>, complete: Boolean): WatchRule? {
        if (original.hidden) return null
        val next = original.copy(follow = follow + alerts, notify = alerts)
        if (WatchKind.MATERIAL !in next.follow || all) {
            return next.copy(sections = emptySet(), includeNewTopics = false, knownSections = emptySet())
        }
        if (topics == null) return next
        val ids = selected(visible)
        if (ids.isEmpty() && !auto || auto && !original.includeNewTopics && !complete) return null
        return next.copy(sections = ids, includeNewTopics = auto,
            knownSections = topics.knownSections + visible + ids)
    }
}
// Retained only in the current Campus; no course, section or draft goes into SavedState.
internal data class RuleDrafts(
    val edits: Map<Long, WatchEdit> = emptyMap(),
    val pending: Pair<Long, WatchRule>? = null,
    val receipt: Pair<Long, Boolean>? = null
) {
    val canClose get() = pending == null
    fun edit(id: Long, value: WatchEdit?): RuleDrafts {
        if (pending?.first == id) return this
        return copy(edits = if (value == null) edits - id else edits + (id to value), receipt = null)
    }
    fun start(id: Long, expected: WatchRule): RuleDrafts {
        check(canClose)
        return copy(pending = id to expected, receipt = null)
    }
    fun finished(id: Long, actual: WatchRule?): RuleDrafts {
        if (pending?.first != id) return this
        val ok = actual != null && actual == pending.second
        return copy(edits = if (ok) edits - id else edits, pending = null, receipt = id to ok)
    }
    fun enrolled(ids: Set<Long>) = RuleDrafts(edits.filterKeys { it in ids },
        pending?.takeIf { it.first in ids }, receipt?.takeIf { it.first in ids })
}
