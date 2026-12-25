package com.tchello.edisciplinas

import androidx.compose.runtime.*
import com.tchello.edisciplinas.moodle.*
import kotlinx.coroutines.*

/** Activity recreation only reattaches the controls, including the Android picker. */
internal class SubmissionSession(private val campus: Campus, val target: SubmissionTarget, scope: CoroutineScope,
                                 private val authorized: () -> Boolean) {
    private val lifetime = SupervisorJob(scope.coroutineContext[Job])
    private val work = CoroutineScope(scope.coroutineContext + lifetime)
    var state by mutableStateOf(SubmissionDraft(target))
        private set
    private var started = false

    private var remote: Job? = null
    private var reopen = false
    fun open() {
        if (!started && available) {
            if (state.busy) reopen = true else refresh()
        }
    }
    private val available get() = lifetime.isActive && authorized() && campus.listed(target)
    fun suspendListing() {
        remote?.cancel()
        started = false; reopen = false
        val reading = state.busy && state.selecting
        // Only the user's work crosses a missing listing. No old selection, status,
        // confirmation or remote action is valid on the next appearance.
        state = SubmissionDraft(target, text = state.text, file = state.file, busy = reading, selecting = reading)
    }
    fun retire() { lifetime.cancel(); state = state.revoked() }
    fun edit(text: String) { if (available && state.idle) state = state.copy(text = text) }
    fun removeFile() { if (available && state.idle) state = state.copy(file = null) }
    fun discard() { if (available && state.idle) state = state.discarded() }
    fun review() { if (available) state.reviewInput()?.let { state = state.copy(review = it) } }
    fun cancelReview() { if (available) state = state.copy(review = null) }
    fun select(): Boolean {
        if (!available || !state.idle || state.view?.rules?.bytes == null) return false
        state = state.copy(selecting = true)
        return true
    }
    fun selectionFailed() { if (available && state.selecting) state = state.copy(selecting = false, notice = "Seletor de arquivos indisponível.") }
    fun picked(read: ((Int) -> SubmissionUpload)?) {
        if (!state.selecting || state.busy || !available) return
        val limit = state.view?.rules?.bytes
        if (read == null || limit == null) { state = state.picked(null); return }
        // Once accepted, a local provider read may finish even if the module is
        // temporarily omitted. Validate against the rules at selection, never restore
        // that old view or admit a late picker result. Revocation cancels the lifetime.
        val selection = state
        state = state.copy(busy = true)
        work.launch {
            val result = try { selection.picked(runInterruptible(Dispatchers.IO) { read(limit) }) }
            catch (x: CancellationException) { throw x }
            catch (_: Exception) {
                selection.picked(null).copy(notice = "Não foi possível ler o arquivo. Confira o tamanho e a permissão.")
            }
            if (isActive && lifetime.isActive) {
                state = state.copy(file = result.file, notice = result.notice, busy = false, selecting = false)
                if (reopen) { reopen = false; open() }
            }
        }
    }
    fun refresh() {
        if (!available || !state.idle) return
        started = true
        state = state.copy(busy = true, notice = "")
        remote = work.launch {
            try {
                val current = campus.scoped(target.course) { token, user ->
                    check(user == target.user)
                    campus.api.submission(token, target)
                }
                if (isActive && available) state = state.received(current)
            } catch (ex: Exception) {
                if (lifetime.isActive && ex.deniesAccess()) state = state.revoked()
                else if (isActive && available) state = state.copy(busy = false, checkAgain = true,
                    notice = "Não foi possível atualizar. Confira a situação antes de enviar.")
                if (ex is CancellationException) throw ex
            }
        }
    }
    fun send(input: SubmissionInput) {
        if (!available) return
        val before = state.view ?: return
        state = state.confirm(input) ?: return
        remote = work.launch {
            try {
                val sending = coroutineContext.job
                val result = campus.scoped(target.course) { token, user ->
                    check(user == target.user)
                    campus.api.commitSubmission(token, target, before, input) { sending.isActive && authorized() }
                }
                if (isActive && available) state = state.completed(result)
            } catch (ex: Exception) {
                if (lifetime.isActive && ex.deniesAccess()) state = state.revoked() else if (isActive && available) state = state.completed(null)
                if (ex is CancellationException) throw ex
            }
        }
    }
}
