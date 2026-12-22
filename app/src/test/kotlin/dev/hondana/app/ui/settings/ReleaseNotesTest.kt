package dev.hondana.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseNotesTest {

    @Test fun `las notas se leen sin marcas de Markdown`() {
        val notes = "## Novedades\n\n- **Descargas**: ver `la cola` ([abc123](https://github.com/x/y))\n<details>\nTexto suelto"
        assertEquals(
            listOf("Novedades" to true, "• Descargas: ver la cola (abc123)" to false, "Texto suelto" to false),
            releaseLines(notes),
        )
    }
}
