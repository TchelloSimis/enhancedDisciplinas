package com.tchello.edisciplinas.moodle

/** Only held by the live Campus. Reading remote status never acknowledges a local edit. */
internal data class SubmissionDraft(
    val target: SubmissionTarget,
    val view: SubmissionView? = null,
    val text: String = "",
    val file: SubmissionUpload? = null,
    val review: SubmissionInput? = null,
    val selecting: Boolean = false,
    val sending: Boolean = false,
    val busy: Boolean = false,
    val checkAgain: Boolean = true,
    val notice: String = ""
) {
    val dirty get() = text.isNotEmpty() || file != null
    val idle get() = !busy && !selecting && !sending && review == null
    val recoverable get() = dirty && (view?.action == null || view.action == SubmissionAction.FINAL ||
        (text.isNotEmpty() && view.rules?.online != true) || (file != null && view.rules?.bytes == null))

    fun received(fresh: SubmissionView): SubmissionDraft {
        require(fresh.target == target)
        return copy(view = fresh, busy = false, checkAgain = false, review = null, notice = "")
    }
    fun picked(upload: SubmissionUpload?): SubmissionDraft {
        if (!selecting) return this
        val problem = upload?.let { SubmissionInput(file = it).problem(requireNotNull(view)) }
        return copy(file = if (problem == null && upload != null) upload else file,
            selecting = false, busy = false, notice = problem.orEmpty())
    }
    fun reviewInput(): SubmissionInput? {
        if (!idle || checkAgain || view == null) return null
        return SubmissionInput(text, file).takeIf { it.problem(view) == null }
    }
    fun confirm(pending: SubmissionInput): SubmissionDraft? {
        if (busy || selecting || sending || checkAgain || review !== pending || pending.text != text ||
            pending.file !== file || view == null || pending.problem(view) != null) return null
        return copy(review = null, sending = true, busy = true, checkAgain = true, notice = "Conferindo envio…")
    }
    fun completed(receipt: SubmissionResult?): SubmissionDraft {
        check(sending)
        val result = if (receipt != null) received(receipt.view) else this
        return if (receipt?.verified == true) result.discarded().copy(sending = false)
        else result.copy(busy = false, sending = false, checkAgain = true,
            notice = "Sem confirmação. Atualize a situação antes de reenviar.")
    }
    fun discarded() = copy(text = "", file = null, review = null)
    fun revoked() = SubmissionDraft(target, notice = "Acesso não confirmado. Atualize a situação.")
}
