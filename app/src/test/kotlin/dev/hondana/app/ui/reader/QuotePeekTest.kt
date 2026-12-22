package dev.hondana.app.ui.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotePeekTest {

    @Test fun `echar un vistazo no cuenta como seguir leyendo`() {
        val peek = QuotePeek(active = true)
        peek.onMove("c1", 0.0)
        repeat(QuotePeek.PAGES) { peek.onMove("c1", 0.1 * (it + 1)) }
        assertTrue(peek.active)
    }

    @Test fun `al pasar mas paginas se da por hecho que se sigue leyendo`() {
        val peek = QuotePeek(active = true)
        peek.onMove("c1", 0.0)
        repeat(QuotePeek.PAGES + 1) { peek.onMove("c1", 0.1 * (it + 1)) }
        assertFalse(peek.active)
    }

    @Test fun `avisos repetidos de la misma posicion no cuentan`() {
        val peek = QuotePeek(active = true)
        repeat(50) { peek.onMove("c1", 0.5) }
        assertTrue(peek.active)
        peek.onMove("c2", 0.5)
        assertTrue(peek.active)
    }

    @Test fun `sin cita se guarda el progreso desde el principio`() {
        assertFalse(QuotePeek(active = false).active)
    }
}
