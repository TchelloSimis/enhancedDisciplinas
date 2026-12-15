package com.tchello.edisciplinas.moodle
import org.junit.Assert.*
import org.junit.Test
class PageTest {
    @Test fun scopesAndSanitizes() {
        val data="""{"pages":[{"course":43,"coursemodule":13,"content":"outra"},{"course":42,"coursemodule":13,"content":"<p>Texto</p><script>privado</script>"}]}"""
        assertEquals("Texto",pageBody(data,42,13));assertThrows(Exception::class.java) {pageBody(data,42,12)}
    }
    @Test fun fileRevisionWithoutSummary() {
        val section=parseSections("""[{"name":"S","modules":[{"id":13,"name":"F","modname":"folder","contents":[{"timemodified":456},{"timemodified":20}]}]}]""").single()
        assertEquals(456L,section.items.single().modified)
    }
}
