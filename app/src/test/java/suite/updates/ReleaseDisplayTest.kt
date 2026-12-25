package suite.updates

import org.junit.Assert.*
import org.junit.Test

class ReleaseDisplayTest {
    private fun show(state: String?, tag: String = "v2.0.0", until: Long = 0, now: Long = 900,
                     busy: Boolean = false, installed: String = "1.0.0") =
        releaseDisplay(installed, tag, state, 600, until, now, busy)

    @Test fun noManualAdmissionUntilExactDeadlineEvenAfterSuccess() {
        val before = show("FOUND", until = 901)
        assertFalse(before.canCheck)
        assertTrue(before.status.contains("Limite"))
        assertNotNull(before.url)
        assertTrue(show("LIMIT", until = 901, now = 901).canCheck)
        assertFalse(show(null, busy = true).canCheck)
    }
    @Test fun errorCanKeepDatedPriorOfferButNeverCertifiesInstalledVersion() {
        val stale = show("ERROR")
        assertNotNull(stale.url)
        assertTrue(stale.status.contains("Última versão encontrada"))
        val time = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
            .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochSecond(600))
        assertTrue(stale.status.contains("$time: v2.0.0"))
        assertFalse(stale.summary.contains("disponível"))
        assertTrue(show("FOUND").summary.contains("disponível"))
        assertTrue(show("FOUND", "1.0.0").status.contains("em dia"))
        assertFalse(show("FOUND", "inválida").status.contains("em dia"))
        assertFalse(show("FOUND", installed = "").status.contains("em dia"))
        for (state in listOf("EMPTY", "MISSING", "ERROR", "LIMIT", null)) {
            val result = show(state, "v2.0.0-beta.1")
            assertNull(result.url)
            assertFalse(result.status.contains("em dia"))
        }
        assertNull(show("MISSING").url)
        assertNull(show("EMPTY").url)
    }
}