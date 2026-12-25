package com.tchello.edisciplinas

import androidx.compose.runtime.*
import com.tchello.edisciplinas.moodle.*
import kotlinx.coroutines.*

/** Activity recreation only reattaches the controls, including the Android picker. */
internal class SubmissionSession(private val campus: Campus, val target: SubmissionTarget, scope: CoroutineScope) {
    private val lifetime = SupervisorJob(scope.coroutineContext[Job])
    private val work = CoroutineScope(scope.coroutineContext + lifetime)
    var state by mutableStateOf(SubmissionDraft(target))
        private set
    private var started = false

    fun open() { if (!started) refresh() }
    fun retire() { lifetime.cancel(); state = state.revoked() }
    fun edit(text: String) { if (state.idle) state = state.copy(text = text) }
    fun removeFile() { if (state.idle) state = state.copy(file = null) }
    fun discard() { if (state.idle) state = state.discarded() }
    fun review() { state.reviewInput()?.let { state = state.copy(review = it) } }
    fun cancelReview() { state = state.copy(review = null) }
    fun select(): Boolean {
        if (!lifetime.isActive || !state.idle || state.view?.rules?.bytes == null) return false
        state = state.copy(selecting = true)
        return true
    }
    fun selectionFailed() { state = state.copy(selecting = false, notice = "Seletor de arquivos indisponível.") }
    fun picked(read: ((Int) -> SubmissionUpload)?) {
        if (!state.selecting || state.busy || !lifetime.isActive) return
        val limit = state.view?.rules?.bytes
        if (read == null || limit == null) { state = state.picked(null); return }
        state = state.copy(busy = true)
        work.launch {
            try { state = state.picked(runInterruptible(Dispatchers.IO) { read(limit) }) }
            catch (x: CancellationException) { throw x }
            catch (_: Exception) {
                state = state.picked(null).copy(notice = "Não foi possível ler o arquivo. Confira o tamanho e a permissão.")
            }
        }
    }
    fun refresh() {
        if (!lifetime.isActive || !state.idle) return
        started = true
        state = state.copy(busy = true, notice = "")
        work.launch {
            try {
                val current = campus.scoped(target.course) { token, user ->
                    check(user == target.user)
                    campus.api.submission(token, target)
                }
                state = state.received(current)
            } catch (ex: Exception) {
                if (lifetime.isActive) state = if (ex.deniesAccess()) state.revoked()
                else state.copy(busy = false, checkAgain = true,
                    notice = "Não foi possível atualizar. Confira a situação antes de enviar.")
                if (ex is CancellationException) throw ex
            }
        }
    }
    fun send(input: SubmissionInput) {
        if (!lifetime.isActive) return
        val before = state.view ?: return
        state = state.confirm(input) ?: return
        work.launch {
            try {
                val result = campus.scoped(target.course) { token, user ->
                    check(user == target.user)
                    campus.api.commitSubmission(token, target, before, input)
                }
                state = state.completed(result)
            } catch (ex: Exception) {
                if (lifetime.isActive) state = if (ex.deniesAccess()) state.revoked() else state.completed(null)
                if (ex is CancellationException) throw ex
            }
        }
    }
}
