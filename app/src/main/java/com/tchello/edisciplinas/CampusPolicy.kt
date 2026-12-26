package com.tchello.edisciplinas

import com.tchello.edisciplinas.moodle.MoodleException
import kotlinx.coroutines.*

internal fun Exception.deniesAccess() = this is MoodleException &&
    (reason == MoodleException.Reason.AUTHENTICATION || reason == MoodleException.Reason.PERMISSION ||
        httpStatus == 401 || httpStatus == 403)

// A blocking call may finish while cancellation is already in flight. Preserve an explicit
// rejection for the account fence, without ever publishing late success as a new session.
internal suspend fun <T> guardedEnrollment(dispatcher: CoroutineDispatcher, read: () -> T,
                                       onDenied: () -> Unit = {},
                                       inspect: (Result<T>) -> Unit): Result<T> {
    val result = runCatching { runInterruptible { read() } }
    if ((result.exceptionOrNull() as? Exception)?.deniesAccess() == true) onDenied()
    withContext(NonCancellable + dispatcher) { inspect(result) }
    return result
}

internal enum class ConnectionDecision { ACCEPT, STOP, REVOKE }
internal fun connectionDecision(cancelled: Boolean, rejected: Boolean, expected: Long?, actual: Long?) = when {
    rejected || (expected != null && actual != null && expected != actual) -> ConnectionDecision.REVOKE
    cancelled -> ConnectionDecision.STOP
    else -> ConnectionDecision.ACCEPT
}

internal data class CampusLocks(val closing: Boolean, val syncing: Boolean, val opening: Boolean,
    val saving: Boolean, val writing: Boolean, val refreshing: Boolean) {
    val refresh get() = !syncing && !closing && !saving && !writing && !opening && !refreshing
    val visibility get() = !closing && !saving && !writing && !refreshing
}

internal fun relabelEntries(entries: List<Entry>, labels: Map<Long, String>) = entries.mapNotNull { entry ->
    val label = labels[entry.courseId] ?: return@mapNotNull null
    if (label == entry.course) entry else entry.copy(course = label)
}

// Logout is best effort across independent stores. One failure must never skip the next store.
internal fun cleanAccountData(vararg tasks: () -> Unit): Boolean {
    var complete = true
    for (task in tasks) try { task() } catch (_: Exception) { complete = false }
    return complete
}
