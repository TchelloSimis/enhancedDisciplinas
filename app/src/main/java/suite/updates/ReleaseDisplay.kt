package suite.updates

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class ReleaseDisplay(val summary: String, val status: String, val url: String?,
                                   val canCheck: Boolean, val deadline: Long)

internal fun releaseDisplay(installed: String, tag: String, state: String?, found: Long,
                            until: Long, now: Long, busy: Boolean): ReleaseDisplay {
    val limited = !Release.allow(true, true, false, until, now)
    val valid = state in listOf("FOUND", "ERROR", "LIMIT") && Release.comparable(tag, installed)
    val url = if (valid && Release.newer(tag, installed)) Release.link(tag) else null
    val latest = state == "FOUND" && valid && !busy
    val format = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault())
    fun date(time: Long) = format.format(Instant.ofEpochSecond(time))
    val known = if (found in 1..253402300799L) " em ${date(found)}" else " em consulta anterior"
    val status = when {
        busy -> "Consultando…"
        latest -> if (url != null) "$tag disponível" else "Versão instalada em dia"
        state == "EMPTY" -> "Sem versão estável publicada"
        state == "MISSING" -> "Versão estável indisponível"
        state == "LIMIT" && limited -> ""
        state == "LIMIT" -> "Consulta anterior limitada. Tente novamente."
        state == "ERROR" || state == "FOUND" -> "Não foi possível confirmar a versão pelo GitHub."
        else -> "Nenhuma consulta concluída"
    }
    val messages = listOfNotNull(status.takeIf { it.isNotEmpty() },
        if (latest && found in 1..253402300799L) "Última consulta: ${date(found)}." else null,
        if (limited) "Limite de consultas. Tente novamente a partir de ${date(until)}." else null,
        if (!latest && valid) "Última versão encontrada$known: $tag." else null)
    val summary = when {
        latest && url != null -> "$tag disponível"
        url != null -> "$tag · consulta anterior"
        else -> installed.ifBlank { "Versão indisponível" }
    }
    return ReleaseDisplay(summary, messages.joinToString("\n"), url,
        Release.allow(true, true, busy, until, now), if (limited) until else 0L)
}